package com.finflow.streaming.video.application;

import com.finflow.streaming.common.ApiException;
import com.finflow.streaming.security.AuthenticatedUser;
import com.finflow.streaming.video.domain.Video;
import com.finflow.streaming.video.persistence.VideoRepository;
import com.finflow.streaming.video.storage.ObjectStore;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Service
public class VideoService {

    private final VideoRepository videos;
    private final ObjectStore objects;
    private final VideoEventPublisher events;
    private final Clock clock;

    public VideoService(VideoRepository videos, ObjectStore objects, VideoEventPublisher events, Clock clock) {
        this.videos = videos;
        this.objects = objects;
        this.events = events;
        this.clock = clock;
    }

    @Transactional
    public VideoResponse upload(AuthenticatedUser caller, String title, String description, MultipartFile file) {
        require(caller, "stream:write");
        String name = title == null ? "" : title.trim();
        if (name.isEmpty() || name.length() > 140) {
            throw ApiException.badRequest("INVALID_TITLE", "Title must be 1 to 140 characters");
        }
        if (file == null || file.isEmpty()) {
            throw ApiException.badRequest("EMPTY_FILE", "Choose a video file");
        }
        String contentType = file.getContentType() == null ? "application/octet-stream" : file.getContentType();
        if (!contentType.startsWith("video/") && !"application/octet-stream".equals(contentType)) {
            throw ApiException.badRequest("UNSUPPORTED_MEDIA", "Upload a video file");
        }
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (Exception ex) {
            throw ApiException.badRequest("EMPTY_FILE", "Could not read the upload");
        }
        String key = "videos/" + caller.userId() + "/" + UUID.randomUUID();
        objects.put(key, contentType, bytes);
        String about = description == null || description.isBlank() ? null : description.trim();
        Video saved = videos.save(new Video(caller.userId(), name, about, key, contentType, bytes.length, clock.instant()));
        return VideoResponse.from(saved);
    }

    @Transactional
    public VideoResponse publish(AuthenticatedUser caller, Long videoId) {
        require(caller, "stream:write");
        Video video = owned(caller, videoId);
        boolean firstPublish = video.publish(clock.instant());
        if (firstPublish) {
            Video published = video;
            afterCommit(() -> events.published(published));
        }
        return VideoResponse.from(video);
    }

    @Transactional(readOnly = true)
    public List<VideoResponse> catalogue(AuthenticatedUser caller, String query) {
        require(caller, "stream:read");
        List<Video> found = query == null || query.isBlank()
                ? videos.findTop50ByStatusOrderByPublishedAtDesc(Video.Status.PUBLISHED)
                : videos.findTop50ByStatusAndTitleContainingIgnoreCaseOrderByPublishedAtDesc(
                Video.Status.PUBLISHED, query.trim());
        return found.stream().map(VideoResponse::from).toList();
    }

    @Transactional(readOnly = true)
    public List<VideoResponse> mine(AuthenticatedUser caller) {
        require(caller, "stream:read");
        return videos.findTop50ByOwnerUserIdOrderByCreatedAtDesc(caller.userId()).stream()
                .map(VideoResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public VideoResponse get(AuthenticatedUser caller, Long videoId) {
        require(caller, "stream:read");
        return VideoResponse.from(visible(caller, videoId));
    }

    @Transactional
    public Playback playback(AuthenticatedUser caller, Long videoId) {
        require(caller, "stream:read");
        Video video = visible(caller, videoId);
        if (video.getStatus() != Video.Status.PUBLISHED) {
            throw ApiException.notFound("VIDEO_NOT_FOUND", "Video not found");
        }
        video.countView();
        byte[] bytes = objects.get(video.getObjectKey());
        return new Playback(video.getContentType(), video.getTitle(), bytes, video.getViewCount());
    }

    private Video owned(AuthenticatedUser caller, Long videoId) {
        Video video = videos.findById(videoId)
                .orElseThrow(() -> ApiException.notFound("VIDEO_NOT_FOUND", "Video not found"));
        if (!video.getOwnerUserId().equals(caller.userId()) && !caller.has("admin:all")) {
            throw ApiException.notFound("VIDEO_NOT_FOUND", "Video not found");
        }
        return video;
    }

    private Video visible(AuthenticatedUser caller, Long videoId) {
        Video video = videos.findById(videoId)
                .orElseThrow(() -> ApiException.notFound("VIDEO_NOT_FOUND", "Video not found"));
        if (video.getStatus() == Video.Status.PUBLISHED || video.getOwnerUserId().equals(caller.userId())
                || caller.has("admin:all")) {
            return video;
        }
        throw ApiException.notFound("VIDEO_NOT_FOUND", "Video not found");
    }

    private static void require(AuthenticatedUser caller, String permission) {
        if (!caller.has(permission)) {
            throw ApiException.notFound("VIDEO_NOT_FOUND", "Video not found");
        }
    }

    private static void afterCommit(Runnable action) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            action.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                action.run();
            }
        });
    }

    public record Playback(String contentType, String title, byte[] bytes, long viewCount) {
    }

    public record VideoResponse(
            Long videoId,
            Long ownerUserId,
            String title,
            String description,
            String status,
            String contentType,
            long sizeBytes,
            long viewCount,
            Instant createdAt,
            Instant publishedAt
    ) {
        static VideoResponse from(Video video) {
            return new VideoResponse(video.getId(), video.getOwnerUserId(), video.getTitle(), video.getDescription(),
                    video.getStatus().name().toLowerCase(Locale.ROOT), video.getContentType(), video.getSizeBytes(),
                    video.getViewCount(), video.getCreatedAt(), video.getPublishedAt());
        }
    }
}
