package com.finflow.streaming.video.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.finflow.streaming.video.domain.Video;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class VideoEventPublisherTest {

    @Test
    void publishEventNamesTheOwner() throws Exception {
        Video video = new Video(11L, "Harbour", null, "videos/11/a", "video/mp4", 4, Instant.parse("2026-12-20T12:00:00Z"));
        assertThat(video.publish(Instant.parse("2026-12-20T12:01:00Z"))).isTrue();
        assertThat(video.publish(Instant.parse("2026-12-20T12:02:00Z"))).isFalse();

        JsonNode envelope = new ObjectMapper().readTree(VideoEventPublisher.envelope(new ObjectMapper(), video));
        assertThat(envelope.get("eventType").asText()).isEqualTo("stream.video.published");
        assertThat(envelope.get("customerUserId").asLong()).isEqualTo(11L);
        assertThat(envelope.get("payload").get("title").asText()).isEqualTo("Harbour");
    }
}
