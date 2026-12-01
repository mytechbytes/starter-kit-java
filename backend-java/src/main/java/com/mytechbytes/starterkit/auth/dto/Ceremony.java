package com.mytechbytes.starterkit.auth.dto;

import java.util.Map;

/** A question for the browser about a passkey, and the token its answer comes back with. */
public record Ceremony(String ceremony, Map<String, Object> options) {
}
