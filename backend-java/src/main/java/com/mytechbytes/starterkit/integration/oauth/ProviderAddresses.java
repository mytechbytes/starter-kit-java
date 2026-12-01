package com.mytechbytes.starterkit.integration.oauth;

/** Where the providers are. Tests point them at a stand-in. */
public record ProviderAddresses(String google, String microsoft, String apple) {

    public static final ProviderAddresses REAL = new ProviderAddresses("https://accounts.google.com",
            "https://login.microsoftonline.com", "https://appleid.apple.com");
}
