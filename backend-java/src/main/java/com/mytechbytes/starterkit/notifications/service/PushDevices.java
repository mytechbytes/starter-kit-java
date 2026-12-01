package com.mytechbytes.starterkit.notifications.service;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.mytechbytes.starterkit.common.crypto.Keys;
import com.mytechbytes.starterkit.common.crypto.SecretBox;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.error.ErrorCode;
import com.mytechbytes.starterkit.common.id.Ids;
import com.mytechbytes.starterkit.common.text.Message;
import com.mytechbytes.starterkit.integration.push.PushSender;
import com.mytechbytes.starterkit.integration.push.Subscription;
import com.mytechbytes.starterkit.notifications.dto.PushState;
import com.mytechbytes.starterkit.notifications.entity.PushDevice;
import com.mytechbytes.starterkit.notifications.repository.PushDeviceRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Browsers that asked to be sent notifications. A browser is tied to the sign-in that asked: once that sign-in is ended
 * or past, nothing more goes to it, so that signing out on a shared computer stops what appears on it.
 */
@Service
@Transactional
public class PushDevices {

    /** How many browsers one person can have notifications sent to. */
    private static final int MOST = 10;

    /** A browser to send to. */
    record Target(String name, Subscription subscription) {
    }

    private final PushDeviceRepository devices;
    private final PushSender sender;
    private final SecretBox box;
    private final Keys keys;
    private final JsonMapper json;

    PushDevices(PushDeviceRepository devices, PushSender sender, SecretBox box, Keys keys, JsonMapper json) {
        this.devices = devices;
        this.sender = sender;
        this.box = box;
        this.keys = keys;
        this.json = json;
    }

    public boolean available() {
        return sender.publicKey().isPresent();
    }

    private byte[] hash(String endpoint) {
        return keys.mac("push_endpoint", endpoint);
    }

    @Transactional(readOnly = true)
    public PushState state(UUID userId, UUID sessionId) {
        var mine = available() ? devices.live(userId) : List.<PushDevice>of();
        return new PushState(available(), sender.publicKey().orElse(""),
                mine.stream().map(d -> new PushState.Device(d.id(), d.device(), d.createdAt(),
                        d.sessionId() != null && d.sessionId().equals(sessionId))).toList());
    }

    /**
     * Has notifications pushed to a browser for as long as the sign-in lasts. With {@code onlyKnown} it ties a browser
     * that was already being sent to, for this person, to the sign-in it is used with now, and says false, changing
     * nothing, for any other: a browser someone else left registered is not taken over.
     */
    public boolean save(UUID userId, UUID sessionId, Subscription to, String name, boolean onlyKnown) {
        if (!available()) {
            throw ApiException.of(ErrorCode.CONFLICT, Message.PUSH_OFF);
        }
        try {
            sender.check(to);
        } catch (PushSender.Unusable e) {
            throw ApiException.invalid(java.util.Map.of("endpoint", Message.SUBSCRIPTION_UNUSABLE),
                    Message.SUBSCRIPTION_UNUSABLE);
        }
        var short_ = name.codePointCount(0, name.length()) <= 200 ? name
                : name.substring(0, name.offsetByCodePoints(0, 200));
        var hash = hash(to.endpoint());
        devices.lock(userId.toString());
        var have = devices.of(userId);
        if (onlyKnown && have.stream().noneMatch(d -> java.util.Arrays.equals(d.endpointHash(), hash))) {
            return false;
        }
        // Room is made by dropping the oldest: browsers come and go without saying so.
        var others = new ArrayList<>(have.stream()
                .filter(d -> !java.util.Arrays.equals(d.endpointHash(), hash)).toList());
        while (others.size() >= MOST) {
            devices.remove(userId, others.removeLast().id());
        }
        devices.save(Ids.next(), userId, sessionId, hash, box.seal(json.writeValueAsBytes(to), hash), short_);
        return true;
    }

    /** Stops sending to one of the person's browsers. */
    public void remove(UUID userId, UUID id) {
        if (devices.remove(userId, id) == 0) {
            throw ApiException.notFound();
        }
    }

    /** The browsers to send a person's news to. */
    @Transactional(readOnly = true)
    List<Target> targets(UUID userId) {
        if (!available()) {
            return List.of();
        }
        return devices.live(userId).stream().map(d -> new Target(d.device(), json.readValue(
                new String(box.open(d.subscription(), d.endpointHash()), StandardCharsets.UTF_8),
                Subscription.class))).toList();
    }

    /** Forgets a browser its push service no longer knows. */
    void gone(String endpoint) {
        devices.forget(hash(endpoint));
    }

    void removeAll(UUID userId) {
        devices.removeAll(userId);
    }
}
