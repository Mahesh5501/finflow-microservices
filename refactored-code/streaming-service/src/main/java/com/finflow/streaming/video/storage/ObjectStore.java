package com.finflow.streaming.video.storage;

public interface ObjectStore {

    void put(String key, String contentType, byte[] bytes);

    byte[] get(String key);
}
