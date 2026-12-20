package com.finflow.chat.chat.application;

import io.lettuce.core.RedisClient;
import io.lettuce.core.SetArgs;
import io.lettuce.core.api.StatefulRedisConnection;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@ConditionalOnProperty(name = "chat.presence", havingValue = "redis")
public class RedisPresenceStore implements PresenceStore {

    private final RedisClient client;
    private final StatefulRedisConnection<String, String> connection;

    public RedisPresenceStore(@Value("${chat.redis-uri}") String redisUri) {
        this.client = RedisClient.create(redisUri);
        this.connection = client.connect();
    }

    @Override
    public void markOnline(Long userId) {
        connection.sync().set(key(userId), "1", SetArgs.Builder.ex(45));
    }

    @Override
    public boolean online(Long userId) {
        return connection.sync().exists(key(userId)) > 0;
    }

    @Override
    public List<Long> onlineAmong(List<Long> userIds) {
        return userIds.stream().filter(this::online).toList();
    }

    @PreDestroy
    public void close() {
        connection.close();
        client.shutdown();
    }

    private static String key(Long userId) {
        return "chat:presence:" + userId;
    }
}
