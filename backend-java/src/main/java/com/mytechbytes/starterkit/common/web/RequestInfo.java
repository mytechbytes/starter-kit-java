package com.mytechbytes.starterkit.common.web;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.util.Arrays;
import java.util.Optional;

/** Where the request being answered came from. Held for the thread that answers it. */
public record RequestInfo(String requestId, InetAddress address, String userAgent, String accepts) {

    private static final ThreadLocal<RequestInfo> CURRENT = new ThreadLocal<>();

    /** Empty outside a request, such as for work the system does by itself. */
    public static Optional<RequestInfo> current() {
        return Optional.ofNullable(CURRENT.get());
    }

    static void set(RequestInfo info) {
        CURRENT.set(info);
    }

    static void clear() {
        CURRENT.remove();
    }

    /**
     * Whom limits count as one caller: an IPv4 address, or the first 64 bits of an IPv6 one, within which a caller can
     * change address at will.
     */
    public String network() {
        if (address instanceof Inet6Address v6) {
            var bytes = v6.getAddress();
            var prefix = Arrays.copyOf(Arrays.copyOf(bytes, 8), 16);
            try {
                return InetAddress.getByAddress(prefix).getHostAddress() + "/64";
            } catch (java.net.UnknownHostException e) {
                throw new IllegalStateException(e); // 16 bytes are always an address
            }
        }
        return address == null ? "unknown" : address.getHostAddress();
    }
}
