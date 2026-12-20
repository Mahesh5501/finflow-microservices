package com.finflow.streaming.video;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class StreamFlowTest {

    @Autowired private MockMvc mvc;

    @Test
    void creatorPublishesAClipAndAViewerPlaysIt() throws Exception {
        byte[] clip = "fake-video-bytes".getBytes();
        MockMultipartFile file = new MockMultipartFile("file", "clip.mp4", "video/mp4", clip);
        MockMultipartFile title = new MockMultipartFile("title", "", "text/plain", "Harbour".getBytes());
        MockMultipartFile description = new MockMultipartFile("description", "", "text/plain", "A short clip".getBytes());

        MvcResult created = mvc.perform(multipart("/api/v1/videos").file(file).file(title).file(description)
                        .header("X-Test-User-Id", "11"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("draft"))
                .andExpect(jsonPath("$.title").value("Harbour"))
                .andReturn();
        String videoId = com.jayway.jsonpath.JsonPath.read(created.getResponse().getContentAsString(), "$.videoId").toString();

        mvc.perform(get("/api/v1/videos/" + videoId + "/playback").header("X-Test-User-Id", "22"))
                .andExpect(status().isNotFound());

        mvc.perform(post("/api/v1/videos/" + videoId + "/publish").header("X-Test-User-Id", "11"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("published"));

        mvc.perform(get("/api/v1/videos").param("q", "harb").header("X-Test-User-Id", "22"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].title").value("Harbour"));

        mvc.perform(get("/api/v1/videos/" + videoId + "/playback").header("X-Test-User-Id", "22"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-View-Count", "1"))
                .andExpect(content().bytes(clip));

        mvc.perform(get("/api/v1/videos/" + videoId).header("X-Test-User-Id", "22"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.viewCount").value(1));
    }
}
