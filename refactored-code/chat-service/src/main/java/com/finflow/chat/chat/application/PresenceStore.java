package com.finflow.chat.chat.application;

import java.util.List;

public interface PresenceStore {

    void markOnline(Long userId);

    boolean online(Long userId);

    List<Long> onlineAmong(List<Long> userIds);
}
