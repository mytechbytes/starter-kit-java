package com.mytechbytes.starterkit.common.web;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Optional;

/** A range of network addresses, such as 10.0.0.0/8. */
public record AddressRange(InetAddress network, int bits) {

    public static Optional<AddressRange> parse(String value) {
        var slash = value.indexOf('/');
        if (slash < 0) {
            return Optional.empty();
        }
        var address = literal(value.substring(0, slash));
        if (address.isEmpty()) {
            return Optional.empty();
        }
        try {
            var bits = Integer.parseInt(value.substring(slash + 1));
            if (bits < 0 || bits > address.get().getAddress().length * 8) {
                return Optional.empty();
            }
            return Optional.of(new AddressRange(address.get(), bits));
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }

    /** An address written as numbers. A name is refused, and never looked up. */
    public static Optional<InetAddress> literal(String value) {
        try {
            return Optional.of(InetAddress.ofLiteral(value));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    public boolean contains(InetAddress address) {
        var own = network.getAddress();
        var other = address.getAddress();
        if (own.length != other.length) {
            return false;
        }
        for (var bit = 0; bit < bits; bit++) {
            var mask = 0x80 >>> (bit % 8);
            if ((own[bit / 8] & mask) != (other[bit / 8] & mask)) {
                return false;
            }
        }
        return true;
    }
}
