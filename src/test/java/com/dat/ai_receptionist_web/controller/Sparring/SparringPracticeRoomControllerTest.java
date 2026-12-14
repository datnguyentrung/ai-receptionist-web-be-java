package com.dat.ai_receptionist_web.controller.Sparring;

import com.dat.ai_receptionist_web.service.Sparring.LocalPracticeVideoStorageService;
import com.dat.ai_receptionist_web.service.Sparring.SparringPracticeRoomRegistry;
import com.dat.ai_receptionist_web.service.Sparring.SparringSocketTicketService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpRange;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class SparringPracticeRoomControllerTest {

    private static final long TEST_FILE_SIZE = 3 * 1024 * 1024L;

    @Mock
    private SparringPracticeRoomRegistry rooms;

    @Mock
    private SparringSocketTicketService tickets;

    @Mock
    private LocalPracticeVideoStorageService localVideoStorage;

    private SparringPracticeRoomController controller;

    @TempDir
    Path tempDir;

    @BeforeEach
    void setUp() throws IOException {
        controller = new SparringPracticeRoomController(rooms, tickets, localVideoStorage);
        Path videoPath = tempDir.resolve("sample.mp4");
        try (RandomAccessFile raf = new RandomAccessFile(videoPath.toFile(), "rw")) {
            raf.setLength(TEST_FILE_SIZE);
        }
        when(localVideoStorage.loadIfAuthorized("5557", "tok"))
                .thenReturn(new FileSystemResource(videoPath));
    }

    @Test
    void streamVideo_openEndedRange_returnsFullRemainingLengthWithoutClamping() throws IOException {
        HttpHeaders headers = new HttpHeaders();
        headers.setRange(List.of(HttpRange.createByteRange(0)));

        ResponseEntity<StreamingResponseBody> response = controller.streamVideo("5557", "tok", headers, HttpMethod.GET);

        assertEquals(HttpStatus.PARTIAL_CONTENT, response.getStatusCode());
        assertEquals("bytes 0-" + (TEST_FILE_SIZE - 1) + "/" + TEST_FILE_SIZE, response.getHeaders().getFirst(HttpHeaders.CONTENT_RANGE));
        assertEquals(TEST_FILE_SIZE, response.getHeaders().getContentLength());
        assertNotNull(response.getBody());
    }

    @Test
    void streamVideo_probeRange_returnsExactTwoBytes() throws Exception {
        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
        var mvcResult = mockMvc.perform(get("/api/v1/sparring/practice-rooms/5557/video.mp4?token=tok")
                        .header(HttpHeaders.RANGE, "bytes=0-1"))
                .andExpect(request().asyncStarted())
                .andReturn();
        mockMvc.perform(asyncDispatch(mvcResult))
                .andExpect(status().isPartialContent())
                .andExpect(header().string(HttpHeaders.ACCEPT_RANGES, "bytes"))
                .andExpect(header().string(HttpHeaders.CONTENT_RANGE, "bytes 0-1/" + TEST_FILE_SIZE))
                .andExpect(header().string(HttpHeaders.CONTENT_LENGTH, "2"))
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "video/mp4"))
                .andExpect(result -> assertEquals(2, result.getResponse().getContentAsByteArray().length));
    }

    @Test
    void streamVideo_explicitFullRange_returnsExactRequestedLength() throws IOException {
        HttpHeaders headers = new HttpHeaders();
        headers.setRange(List.of(HttpRange.createByteRange(0, TEST_FILE_SIZE - 1)));

        ResponseEntity<StreamingResponseBody> response = controller.streamVideo("5557", "tok", headers, HttpMethod.GET);

        assertEquals(HttpStatus.PARTIAL_CONTENT, response.getStatusCode());
        assertEquals(TEST_FILE_SIZE, response.getHeaders().getContentLength());
        assertNotNull(response.getBody());
    }

    @Test
    void streamVideo_noRangeHeader_returns200WithFullContentLength() throws Exception {
        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
        mockMvc.perform(head("/api/v1/sparring/practice-rooms/5557/video.mp4?token=tok"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCEPT_RANGES, "bytes"))
                .andExpect(header().string(HttpHeaders.CONTENT_LENGTH, String.valueOf(TEST_FILE_SIZE)))
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "video/mp4"));
    }

    @Test
    void streamVideo_outOfBoundsRange_returns416() throws IOException {
        HttpHeaders headers = new HttpHeaders();
        headers.setRange(List.of(HttpRange.createByteRange(99_999_999L)));

        ResponseEntity<StreamingResponseBody> response = controller.streamVideo("5557", "tok", headers, HttpMethod.GET);

        assertEquals(HttpStatus.REQUESTED_RANGE_NOT_SATISFIABLE, response.getStatusCode());
        assertEquals("bytes */" + TEST_FILE_SIZE, response.getHeaders().getFirst(HttpHeaders.CONTENT_RANGE));
        assertNull(response.getBody());
    }
}
