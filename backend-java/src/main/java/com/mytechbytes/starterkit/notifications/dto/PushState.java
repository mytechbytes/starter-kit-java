package com.mytechbytes.starterkit.notifications.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Whether browsers can be pushed to, and which of one's own are. current marks the one this sign-in registered. */
public record PushState(boolean available, String publicKey, List<Device> devices) {

    public record Device(UUID id, String name, Instant createdAt, boolean current) {
    }
}
