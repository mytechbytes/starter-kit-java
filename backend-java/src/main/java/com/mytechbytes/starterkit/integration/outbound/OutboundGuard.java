package com.mytechbytes.starterkit.integration.outbound;

import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;

import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * Posts to addresses that people using the application choose, such as a browser's push service. Only https is spoken,
 * redirects are not followed, and an address that leads into a private network is refused: the name is looked up once,
 * and the very address that was judged is the one connected to, so that nobody can have the server call into its own
 * surroundings. No proxy is used, as it would connect where this check cannot see.
 */
public class OutboundGuard {

    /** An address that may not be called. */
    public static final class Refused extends Exception {
        public Refused(String why) {
            super(why);
        }
    }

    /** Longer than any address worth calling. */
    private static final int MAX_ADDRESS = 1000;
    private static final Duration CONNECT = Duration.ofSeconds(5);
    private static final Duration ANSWER = Duration.ofSeconds(10);

    private final boolean insecure;

    /** {@code insecure} allows plain http and private addresses, for a stand-in on a developer's machine. */
    public OutboundGuard(boolean insecure) {
        this.insecure = insecure;
    }

    /** Whether an address belongs to the public internet. */
    static boolean isPublic(InetAddress address) {
        if (address.isAnyLocalAddress() || address.isLoopbackAddress() || address.isLinkLocalAddress()
                || address.isSiteLocalAddress() || address.isMulticastAddress()) {
            return false;
        }
        var b = address.getAddress();
        if (address instanceof Inet4Address) {
            var first = b[0] & 0xff;
            var second = b[1] & 0xff;
            // "This" network, addresses between a provider and its customers, protocol assignments, tests, reserved.
            return !(first == 0 || (first == 100 && second >= 64 && second < 128)
                    || (first == 192 && second == 0 && (b[2] & 0xff) == 0) || (first == 198 && (second & 0xfe) == 18)
                    || first >= 240);
        }
        // Of IPv6, only what is given out for the public internet: 2000::/3. Unique local and the like are outside.
        return (b[0] & 0xe0) == 0x20;
    }

    /** What can be told of an address without looking up its name, which is judged when it is connected to. */
    public URI check(String address) throws Refused {
        if (address == null || address.length() > MAX_ADDRESS || !address.strip().equals(address)) {
            throw new Refused("this address may not be called");
        }
        URI uri;
        try {
            uri = new URI(address);
        } catch (URISyntaxException e) {
            throw new Refused("this is not an address");
        }
        var scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (uri.getHost() == null || uri.getRawUserInfo() != null || uri.getRawFragment() != null
                || !(scheme.equals("https") || (insecure && scheme.equals("http")))) {
            throw new Refused("this address may not be called");
        }
        var host = uri.getHost().toLowerCase(Locale.ROOT).replaceAll("\\.$", "");
        if (!insecure) {
            if (host.equals("localhost") || host.endsWith(".localhost")) {
                throw new Refused("this address leads into a private network");
            }
            // A host written in numbers is judged now.
            if (host.startsWith("[") || host.matches("[0-9.]+")) {
                try {
                    if (!isPublic(InetAddress.getByName(host.replaceAll("^\\[|]$", "")))) {
                        throw new Refused("this address leads into a private network");
                    }
                } catch (java.net.UnknownHostException e) {
                    throw new Refused("this is not an address");
                }
            }
        }
        return uri;
    }

    /** Posts a body and returns the status of the answer; the answer's text is not read. */
    public int post(URI uri, Map<String, String> headers, byte[] body) throws IOException, Refused {
        var secure = uri.getScheme().equalsIgnoreCase("https");
        var host = uri.getHost().replaceAll("^\\[|]$", "");
        var port = uri.getPort() >= 0 ? uri.getPort() : secure ? 443 : 80;
        var found = InetAddress.getAllByName(host);
        if (!insecure) {
            for (var address : found) {
                if (!isPublic(address)) {
                    throw new Refused("this address leads into a private network");
                }
            }
        }
        var plain = new Socket();
        Socket socket = plain;
        try {
            plain.connect(new InetSocketAddress(found[0], port), (int) CONNECT.toMillis());
            plain.setSoTimeout((int) ANSWER.toMillis());
            if (secure) {
                var layered = (SSLSocket) ((SSLSocketFactory) SSLSocketFactory.getDefault())
                        .createSocket(plain, host, port, true);
                var parameters = layered.getSSLParameters();
                parameters.setEndpointIdentificationAlgorithm("HTTPS");
                parameters.setProtocols(new String[] {"TLSv1.3", "TLSv1.2"});
                layered.setSSLParameters(parameters);
                layered.startHandshake();
                socket = layered;
            }
            var path = uri.getRawPath() == null || uri.getRawPath().isEmpty() ? "/" : uri.getRawPath();
            var query = uri.getRawQuery() == null ? "" : "?" + uri.getRawQuery();
            var head = new StringBuilder("POST ").append(path).append(query).append(" HTTP/1.1\r\n")
                    .append("Host: ").append(uri.getRawAuthority()).append("\r\n");
            for (var header : headers.entrySet()) {
                if ((header.getKey() + header.getValue()).chars().anyMatch(c -> c == '\r' || c == '\n')) {
                    throw new Refused("a header holds a line break");
                }
                head.append(header.getKey()).append(": ").append(header.getValue()).append("\r\n");
            }
            head.append("Content-Length: ").append(body.length).append("\r\nConnection: close\r\n\r\n");
            var out = socket.getOutputStream();
            // Non-ASCII in an address was escaped when it was parsed; anything left is refused by the other end.
            out.write(head.toString().getBytes(StandardCharsets.US_ASCII));
            out.write(body);
            out.flush();
            return status(socket);
        } finally {
            socket.close();
        }
    }

    private static int status(Socket socket) throws IOException {
        var in = socket.getInputStream();
        var line = new StringBuilder();
        for (var b = in.read(); b >= 0 && b != '\n' && line.length() < 200; b = in.read()) {
            line.append((char) b);
        }
        var parts = line.toString().split(" ", 3);
        if (parts.length < 2 || !parts[0].startsWith("HTTP/") || !parts[1].strip().matches("[0-9]{3}")) {
            throw new IOException("the other end did not answer as a web server does");
        }
        return Integer.parseInt(parts[1].strip());
    }
}
