package com.finflow.streaming.video.storage;

import com.finflow.streaming.common.ApiException;
import io.minio.BucketExistsArgs;
import io.minio.GetObjectArgs;
import io.minio.MakeBucketArgs;
import io.minio.MinioClient;
import io.minio.PutObjectArgs;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;

@Component
@ConditionalOnProperty(name = "stream.storage", havingValue = "minio")
public class MinioObjectStore implements ObjectStore {

    private final MinioClient client;
    private final String bucket;

    public MinioObjectStore(@Value("${stream.minio.endpoint}") String endpoint,
                            @Value("${stream.minio.access-key}") String accessKey,
                            @Value("${stream.minio.secret-key}") String secretKey,
                            @Value("${stream.minio.bucket}") String bucket) {
        this.bucket = bucket;
        this.client = MinioClient.builder().endpoint(endpoint).credentials(accessKey, secretKey).build();
        try {
            boolean exists = client.bucketExists(BucketExistsArgs.builder().bucket(bucket).build());
            if (!exists) {
                client.makeBucket(MakeBucketArgs.builder().bucket(bucket).build());
            }
        } catch (Exception ex) {
            throw new IllegalStateException("MinIO bucket is not available", ex);
        }
    }

    @Override
    public void put(String key, String contentType, byte[] bytes) {
        try {
            client.putObject(PutObjectArgs.builder()
                    .bucket(bucket)
                    .object(key)
                    .contentType(contentType)
                    .stream(new ByteArrayInputStream(bytes), bytes.length, -1)
                    .build());
        } catch (Exception ex) {
            throw ApiException.badRequest("OBJECT_STORE_FAILED", "Could not store the video");
        }
    }

    @Override
    public byte[] get(String key) {
        try (var stream = client.getObject(GetObjectArgs.builder().bucket(bucket).object(key).build())) {
            return stream.readAllBytes();
        } catch (Exception ex) {
            throw ApiException.notFound("VIDEO_NOT_FOUND", "Video file not found");
        }
    }
}
