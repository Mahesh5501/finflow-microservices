package com.finflow.chat.chat.application;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

@Component
@ConditionalOnProperty(name = "chat.presence", havingValue = "memory", matchIfMissing = true)
public class MemoryPresenceStore implements PresenceStore {

    private static final Duration TTL = Duration.ofSeconds(45);
    private final ConcurrentHashMap<Long, Instant> expiry = new ConcurrentHashMap<>();

    @Override
    public void markOnline(Long userId) {
        expiry.put(userId, Instant.now().plus(TTL));
    }

    @Override
    public boolean online(Long userId) {
        Instant until = expiry.get(userId);
        if (until == null) {
            return false;
        }
        if (Instant.now().isAfter(until)) {
            expiry.remove(userId, until);
            return false;
        }
        return true;
    }

    @Override
    public List<Long> onlineAmong(List<Long> userIds) {
        return userIds.stream().filter(this::online).toList();
    }
}
