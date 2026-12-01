package com.mytechbytes.starterkit.integration.oauth;

import static java.util.function.Function.identity;
import static java.util.stream.Collectors.toMap;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** The providers that have credentials, picked by key while running. Two with one key stop the start. */
public class IdentityProviders {

    private final Map<String, IdentityProvider> byKey;

    public IdentityProviders(List<IdentityProvider> providers) {
        byKey = providers.stream().collect(toMap(IdentityProvider::key, identity(), (a, b) -> {
            throw new IllegalStateException("two providers are called " + a.key());
        }, LinkedHashMap::new));
    }

    public Optional<IdentityProvider> find(String key) {
        return Optional.ofNullable(byKey.get(key));
    }

    public List<String> keys() {
        return List.copyOf(byKey.keySet());
    }
}
