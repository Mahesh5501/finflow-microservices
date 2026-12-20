package com.finflow.chat.chat.application;

import org.springframework.stereotype.Component;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.io.IOException;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** In-process sockets for users connected to this instance. Redis presence is separate. */
@Component
public class ChatHub {

    private final ConcurrentHashMap<Long, Set<WebSocketSession>> sessions = new ConcurrentHashMap<>();

    public void register(Long userId, WebSocketSession session) {
        sessions.computeIfAbsent(userId, ignored -> ConcurrentHashMap.newKeySet()).add(session);
    }

    public void unregister(Long userId, WebSocketSession session) {
        Set<WebSocketSession> open = sessions.get(userId);
        if (open == null) {
            return;
        }
        open.remove(session);
        if (open.isEmpty()) {
            sessions.remove(userId, open);
        }
    }

    public void push(Long userId, String json) {
        Set<WebSocketSession> open = sessions.get(userId);
        if (open == null) {
            return;
        }
        for (WebSocketSession session : open) {
            if (!session.isOpen()) {
                continue;
            }
            try {
                session.sendMessage(new TextMessage(json));
            } catch (IOException ignored) {
                try {
                    session.close();
                } catch (IOException closeFailure) {
                    // The next push skips a closed socket.
                }
            }
        }
    }
}
