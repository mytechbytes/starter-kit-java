package com.mytechbytes.starterkit.notifications.controller;

import java.io.IOException;
import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import com.mytechbytes.starterkit.common.access.Principal;
import com.mytechbytes.starterkit.common.access.RequiresPermission;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.notifications.service.NotificationHub;
import com.mytechbytes.starterkit.security.service.SessionService;
import jakarta.annotation.PreDestroy;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * Says "changed" over Server-Sent Events whenever the caller's notifications do. A stream is closed now and then, so
 * that the browser comes back with a fresh sign-in, and ends with the sign-in it was opened with.
 */
@RestController
class NotificationStreamController {

    private static final Duration LIFETIME = Duration.ofMinutes(5);

    private final NotificationHub hub;
    private final SessionService sessions;
    private final long heartbeat;
    private final ScheduledExecutorService beats = Executors.newSingleThreadScheduledExecutor(
            Thread.ofPlatform().name("stream-heartbeat").daemon().factory());

    NotificationStreamController(NotificationHub hub, SessionService sessions,
            @Value("${starterkit.stream.heartbeat-ms:20000}") long heartbeat) {
        this.hub = hub;
        this.sessions = sessions;
        this.heartbeat = heartbeat;
    }

    @PreDestroy
    void stop() {
        beats.shutdownNow();
    }

    /**
     * Writes to one screen. A screen that has gone is no fault, and nothing is to be done about it here: the container
     * notices the broken connection itself and ends the stream, and refuses a thread of ours that tries to as well.
     */
    private static void write(SseEmitter stream, SseEmitter.SseEventBuilder event) {
        try {
            stream.send(event);
        } catch (IOException | IllegalStateException e) {
            // gone, or ended already
        }
    }

    @RequiresPermission("own:notifications.notification.read")
    @GetMapping("/api/v1/notifications/stream")
    SseEmitter stream(HttpServletResponse response) {
        var who = Principal.current().orElseThrow(ApiException::unauthorized);
        var stream = new SseEmitter(LIFETIME.toMillis());
        var pending = new AtomicBoolean();
        var stop = hub.listen(who.userId(), new NotificationHub.Listener() {
            @Override
            public void changed() {
                // Several changes before the screen is written to are one message.
                if (pending.compareAndSet(false, true)) {
                    Thread.ofVirtual().start(() -> {
                        pending.set(false);
                        write(stream, SseEmitter.event().name("changed").data("{}", MediaType.TEXT_PLAIN));
                    });
                }
            }

            @Override
            public void close() {
                stream.complete();
            }
        });
        if (stop == null) {
            throw ApiException.tooMany(Duration.ofMinutes(1));
        }
        var beat = beats.scheduleWithFixedDelay(() -> Thread.ofVirtual().start(() -> {
            boolean runs;
            try {
                runs = sessions.running(who.sessionId());
            } catch (RuntimeException e) {
                runs = false;
            }
            if (runs) {
                write(stream, SseEmitter.event().comment("still here"));
            } else {
                stream.complete();
            }
        }), heartbeat, heartbeat, TimeUnit.MILLISECONDS);
        Runnable done = () -> {
            beat.cancel(false);
            stop.run();
        };
        stream.onCompletion(done);
        stream.onError(error -> done.run());
        stream.onTimeout(stream::complete);
        // A proxy would otherwise hold the events back until it had many.
        response.setHeader("X-Accel-Buffering", "no");
        write(stream, SseEmitter.event().reconnectTime(5000).name("ready").data("{}", MediaType.TEXT_PLAIN));
        return stream;
    }
}
