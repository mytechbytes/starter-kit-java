package com.mytechbytes.starterkit.common.changes;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.PatternTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.springframework.stereotype.Component;

/**
 * Carries "something changed" between the instances of the program, through Redis, so that what one holds in memory is
 * read again when another changes it. A notice that is missed costs little: what is held is read again after a short
 * while anyway.
 */
@Component
public class ChangeNotices implements SmartLifecycle {

    private static final Logger LOG = LoggerFactory.getLogger(ChangeNotices.class);
    private static final String CHANNEL = "starterkit:changed:";

    private final StringRedisTemplate redis;
    private final RedisConnectionFactory connections;
    private final Map<String, List<Runnable>> listeners = new ConcurrentHashMap<>();
    private RedisMessageListenerContainer container;
    private volatile boolean running;
    private int started;

    ChangeNotices(StringRedisTemplate redis, RedisConnectionFactory connections) {
        this.redis = redis;
        this.connections = connections;
    }

    /** Has {@code heard} run whenever any instance says the topic changed. */
    public void on(String topic, Runnable heard) {
        listeners.computeIfAbsent(topic, key -> new CopyOnWriteArrayList<>()).add(heard);
    }

    /** Says that something changed. Called once the change is really there. */
    public void say(String topic) {
        try {
            redis.convertAndSend(CHANNEL + topic, "");
        } catch (RuntimeException e) {
            LOG.warn("other instances not told of a change: {}", e.getClass().getSimpleName());
        }
    }

    private void hear(String topic) {
        listeners.getOrDefault(topic, List.of()).forEach(Runnable::run);
    }

    @Override
    public synchronized void start() {
        running = true;
        var mine = ++started;
        Thread.ofVirtual().name("change-notices").start(() -> subscribe(mine));
    }

    private synchronized boolean current(int mine) {
        return running && mine == started;
    }

    private void subscribe(int mine) {
        MessageListener heard = (message, pattern) -> {
            var channel = new String(message.getChannel(), StandardCharsets.UTF_8);
            hear(channel.substring(CHANNEL.length()));
        };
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
                // What was said before listening began is lost, so everything is read again.
                listeners.keySet().forEach(this::hear);
                return;
            } catch (RuntimeException e) {
                LOG.warn("not yet listening for changes: {}", e.getClass().getSimpleName());
                destroy(next);
                try {
                    Thread.sleep(Duration.ofSeconds(5));
                } catch (InterruptedException stopped) {
                    return;
                }
            }
        }
    }

    private static void destroy(RedisMessageListenerContainer container) {
        try {
            container.destroy();
        } catch (Exception e) {
            LOG.warn("stopping the listener failed: {}", e.getClass().getSimpleName());
        }
    }

    @Override
    public synchronized void stop() {
        running = false;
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
