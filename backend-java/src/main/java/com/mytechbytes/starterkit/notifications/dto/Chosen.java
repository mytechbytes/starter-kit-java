package com.mytechbytes.starterkit.notifications.dto;

/** One choice a person makes. */
public record Chosen(String category, String channel, boolean enabled) {
}
