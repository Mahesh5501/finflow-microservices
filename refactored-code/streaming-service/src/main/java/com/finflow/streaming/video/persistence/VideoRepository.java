package com.finflow.streaming.video.persistence;

import com.finflow.streaming.video.domain.Video;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface VideoRepository extends JpaRepository<Video, Long> {

    List<Video> findTop50ByOwnerUserIdOrderByCreatedAtDesc(Long ownerUserId);

    List<Video> findTop50ByStatusOrderByPublishedAtDesc(Video.Status status);

    List<Video> findTop50ByStatusAndTitleContainingIgnoreCaseOrderByPublishedAtDesc(Video.Status status, String title);
}
