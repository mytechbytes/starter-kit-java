package com.mytechbytes.starterkit.notifications.service;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArraySet;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.core.env.Environment;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.PatternTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.springframework.stereotype.Component;

/**
 * Tells the screens connected to this instance that their notifications changed. Redis carries "something changed"
 * between the instances; nothing about a notification travels that way: a screen that hears it asks for the list, as
 * itself.
 */
@Component
public class NotificationHub implements SmartLifecycle {

    private static final Logger LOG = LoggerFactory.getLogger(NotificationHub.class);
    private static final String CHANNEL = "notify:";
    /** How many screens one person may keep listening on one instance. */
    private static final int EACH = 8;

    /** A screen that is listening. */
    public interface Listener {

        void changed();

        /** The hub is stopping. */
        void close();
    }

    private final StringRedisTemplate redis;
    private final RedisConnectionFactory connections;
    private final Map<UUID, Set<Listener>> listeners = new ConcurrentHashMap<>();
    private final boolean serving;
    private RedisMessageListenerContainer container;
    private volatile boolean running;
    /** Counts the starts, so that a subscription begun before a stop is given up. */
    private int started;

    NotificationHub(StringRedisTemplate redis, RedisConnectionFactory connections, Environment environment) {
        this.redis = redis;
        this.connections = connections;
        this.serving = !environment.getProperty("starterkit.worker", Boolean.class, false);
    }

    /** Says that a person's notifications changed. A screen that misses it catches up when it next asks. */
    public void publish(UUID userId) {
        try {
            redis.convertAndSend(CHANNEL + userId, "");
        } catch (RuntimeException e) {
            LOG.warn("open screens not told of a notification: {}", e.getClass().getSimpleName());
        }
    }

    /** Returns what ends the listening, or null where the person has as many screens listening as one may. */
    public synchronized Runnable listen(UUID userId, Listener listener) {
        if (!running) {
            listener.close();
            return () -> { };
        }
        var theirs = listeners.computeIfAbsent(userId, id -> new CopyOnWriteArraySet<>());
        if (theirs.size() >= EACH) {
            return null;
        }
        theirs.add(listener);
        return () -> forget(userId, listener);
    }

    private synchronized void forget(UUID userId, Listener listener) {
        var theirs = listeners.get(userId);
        if (theirs != null && theirs.remove(listener) && theirs.isEmpty()) {
            listeners.remove(userId);
        }
    }

    /** Starts listening to what any instance publishes, trying again until Redis answers. */
    @Override
    public synchronized void start() {
        running = true;
        // Only a server has screens to tell.
        if (!serving) {
            return;
        }
        MessageListener heard = (message, pattern) -> {
            var name = new String(message.getChannel(), StandardCharsets.UTF_8);
            try {
                var theirs = listeners.get(UUID.fromString(name.substring(CHANNEL.length())));
                if (theirs != null) {
                    theirs.forEach(Listener::changed);
                }
            } catch (IllegalArgumentException e) {
                // not a person's channel
            }
        };
        var mine = ++started;
        Thread.ofVirtual().name("notification-hub").start(() -> subscribe(heard, mine));
    }

    private void subscribe(MessageListener heard, int mine) {
        while (current(mine)) {
            var next = new RedisMessageListenerContainer();
            try {
                next.setConnectionFactory(connections);
                next.addMessageListener(heard, new PatternTopic(CHANNEL + "*"));
                next.afterPropertiesSet();
                next.start();
                synchronized (this) {
                    if (!current(mine)) {
                        destroy(next);
                        return;
                    }
                    container = next;
                }
                // What was published before listening began is lost, so everyone looks again.
                listeners.values().forEach(theirs -> theirs.forEach(Listener::changed));
                return;
            } catch (RuntimeException e) {
                LOG.warn("not yet listening for notifications: {}", e.getClass().getSimpleName());
                destroy(next);
                try {
                    Thread.sleep(Duration.ofSeconds(5));
                } catch (InterruptedException stopped) {
                    return;
                }
            }
        }
    }

    private synchronized boolean current(int mine) {
        return running && mine == started;
    }

    private static void destroy(RedisMessageListenerContainer container) {
        try {
            container.destroy();
        } catch (Exception e) {
            LOG.warn("stopping the listener failed: {}", e.getClass().getSimpleName());
        }
    }

    /**
     * Closes every screen's connection, so that a server that is stopping is not kept waiting. It runs before the web
     * server waits for requests to finish.
     */
    @Override
    public synchronized void stop() {
        running = false;
        listeners.values().forEach(theirs -> theirs.forEach(Listener::close));
        listeners.clear();
        if (container != null) {
            destroy(container);
            container = null;
        }
    }

    @Override
    public boolean isRunning() {
        return running;
    }
}
