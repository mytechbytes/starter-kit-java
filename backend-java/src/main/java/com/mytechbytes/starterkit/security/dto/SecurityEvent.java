package com.mytechbytes.starterkit.security.dto;

import java.time.Instant;
import java.util.UUID;

/** Something done to the account, in words. */
public record SecurityEvent(UUID id, String action, String browser, String os, String ip, Instant at) {
}
