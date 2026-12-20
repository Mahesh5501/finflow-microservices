package com.finflow.streaming.video.storage;

import com.finflow.streaming.common.ApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.nio.file.Files;
import java.nio.file.Path;

@Component
@ConditionalOnProperty(name = "stream.storage", havingValue = "local", matchIfMissing = true)
public class LocalObjectStore implements ObjectStore {

    private final Path root;

    public LocalObjectStore(@Value("${stream.storage.dir}") String dir) {
        this.root = Path.of(dir).toAbsolutePath().normalize();
    }

    @Override
    public void put(String key, String contentType, byte[] bytes) {
        try {
            Path path = resolve(key);
            Files.createDirectories(path.getParent());
            Files.write(path, bytes);
        } catch (ApiException ex) {
            throw ex;
        } catch (Exception ex) {
            throw ApiException.badRequest("OBJECT_STORE_FAILED", "Could not store the video");
        }
    }

    @Override
    public byte[] get(String key) {
        try {
            return Files.readAllBytes(resolve(key));
        } catch (ApiException ex) {
            throw ex;
        } catch (Exception ex) {
            throw ApiException.notFound("VIDEO_NOT_FOUND", "Video file not found");
        }
    }

    private Path resolve(String key) {
        Path path = root.resolve(key).normalize();
        if (!path.startsWith(root)) {
            throw ApiException.badRequest("INVALID_OBJECT_KEY", "Object key is invalid");
        }
        return path;
    }
}
