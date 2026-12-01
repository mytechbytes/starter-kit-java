package com.mytechbytes.starterkit.integration.push;

/**
 * Where one browser is reached, as the browser gave it: an address, its public key and a secret it made, both in
 * unpadded base64url. The address works like a password.
 */
public record Subscription(String endpoint, String p256dh, String auth) {

    @Override
    public String toString() {
        return "Subscription[hidden]";
    }
}
