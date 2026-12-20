package com.finflow.streaming.video.api;

import com.finflow.streaming.security.AuthenticatedUser;
import com.finflow.streaming.video.application.VideoService;
import com.finflow.streaming.video.application.VideoService.Playback;
import com.finflow.streaming.video.application.VideoService.VideoResponse;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.util.List;

@RestController
@RequestMapping("/api/v1/videos")
public class VideoController {

    private final VideoService videos;

    public VideoController(VideoService videos) {
        this.videos = videos;
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('stream:write') or hasAuthority('admin:all')")
    public VideoResponse upload(@AuthenticationPrincipal AuthenticatedUser user,
                                @RequestPart("title") String title,
                                @RequestPart(value = "description", required = false) String description,
                                @RequestPart("file") MultipartFile file) {
        return videos.upload(user, title, description, file);
    }

    @PostMapping("/{videoId}/publish")
    @PreAuthorize("hasAuthority('stream:write') or hasAuthority('admin:all')")
    public VideoResponse publish(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable Long videoId) {
        return videos.publish(user, videoId);
    }

    @GetMapping
    @PreAuthorize("hasAuthority('stream:read') or hasAuthority('admin:all')")
    public List<VideoResponse> catalogue(@AuthenticationPrincipal AuthenticatedUser user,
                                         @RequestParam(required = false) String q) {
        return videos.catalogue(user, q);
    }

    @GetMapping("/mine")
    @PreAuthorize("hasAuthority('stream:read') or hasAuthority('admin:all')")
    public List<VideoResponse> mine(@AuthenticationPrincipal AuthenticatedUser user) {
        return videos.mine(user);
    }

    @GetMapping("/{videoId}")
    @PreAuthorize("hasAuthority('stream:read') or hasAuthority('admin:all')")
    public VideoResponse get(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable Long videoId) {
        return videos.get(user, videoId);
    }

    @GetMapping("/{videoId}/playback")
    @PreAuthorize("hasAuthority('stream:read') or hasAuthority('admin:all')")
    public ResponseEntity<byte[]> playback(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable Long videoId) {
        Playback playback = videos.playback(user, videoId);
        ContentDisposition disposition = ContentDisposition.inline()
                .filename(playback.title().replaceAll("[^A-Za-z0-9._-]", "_") + ".mp4", StandardCharsets.UTF_8)
                .build();
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .header("X-View-Count", Long.toString(playback.viewCount()))
                .contentType(MediaType.parseMediaType(playback.contentType()))
                .body(playback.bytes());
    }
}
