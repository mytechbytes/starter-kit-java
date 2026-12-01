package com.mytechbytes.starterkit.notifications.service;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.IntSupplier;

import com.mytechbytes.starterkit.common.crypto.Reencryption;
import com.mytechbytes.starterkit.common.crypto.Rekeying;
import com.mytechbytes.starterkit.common.retention.Prunable;
import com.mytechbytes.starterkit.notifications.repository.DeliveryRepository;
import com.mytechbytes.starterkit.notifications.repository.NotificationRepository;
import com.mytechbytes.starterkit.notifications.repository.PushDeviceRepository;
import org.springframework.stereotype.Component;

/** How long notifications and messages are kept, and what of them is encrypted when the key changes. */
@Component
class NotificationRecords implements Prunable, Reencryption {

    private static final Duration DELIVERIES = Duration.ofDays(90);
    private static final Duration NOTIFICATIONS = Duration.ofDays(365);
    private static final Duration DELETED = Duration.ofDays(30);

    private final DeliveryRepository deliveries;
    private final NotificationRepository notifications;
    private final PushDeviceRepository devices;
    private final Rekeying rekeying;

    NotificationRecords(DeliveryRepository deliveries, NotificationRepository notifications,
            PushDeviceRepository devices, Rekeying rekeying) {
        this.deliveries = deliveries;
        this.notifications = notifications;
        this.devices = devices;
        this.rekeying = rekeying;
    }

    @Override
    public Map<String, IntSupplier> expired(Instant now) {
        var out = new LinkedHashMap<String, IntSupplier>();
        // Only what is finished with: a message still waiting stays.
        out.put("messages", () -> deliveries.removeFinished(now.minus(DELIVERIES)));
        out.put("notifications", () -> notifications.removeOld(now.minus(NOTIFICATIONS), now.minus(DELETED)));
        return out;
    }

    @Override
    public List<Moved> reencrypt() {
        var messages = rekeying.move("messages waiting to be sent",
                after -> deliveries.contentsAfter(after).stream().map(row -> new Rekeying.Stored((UUID) row[0],
                        (byte[]) row[1], Notifier.context((UUID) row[0]))).toList(),
                (stored, next) -> deliveries.replaceContent(stored.id(), stored.value(), next));
        var browsers = rekeying.move("browser registrations",
                after -> devices.subscriptionsAfter(after).stream().map(row -> new Rekeying.Stored((UUID) row[0],
                        (byte[]) row[1], (byte[]) row[2])).toList(),
                (stored, next) -> devices.replaceSubscription(stored.id(), stored.value(), next));
        return List.of(messages, browsers);
    }
}
