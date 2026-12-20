package com.dat.ai_receptionist_web.controller.Sparring;

import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.dto.Sparring.SparringPracticeCreateRequest;
import com.dat.ai_receptionist_web.dto.Sparring.SparringPracticeRoomResponse;
import com.dat.ai_receptionist_web.dto.Sparring.SparringSocketTicketResponse;
import com.dat.ai_receptionist_web.enums.Security.PermissionDefinition;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.SparringErrorCode;
import com.dat.ai_receptionist_web.service.Sparring.LocalPracticeVideoStorageService;
import com.dat.ai_receptionist_web.service.Sparring.SparringPracticeRoomRegistry;
import com.dat.ai_receptionist_web.service.Sparring.SparringSocketTicketService;
import com.dat.ai_receptionist_web.util.SecurityUtil;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpRange;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

/**
 * API cho host web tạo/cấu hình phòng tập, upload/stream video LAN và cho client lấy ticket socket.
 */
@RestController
@RequestMapping("/api/v1/sparring/practice-rooms")
@RequiredArgsConstructor
public class SparringPracticeRoomController {
    private static final MediaType VIDEO_MP4 = MediaType.valueOf("video/mp4");

    private final SparringPracticeRoomRegistry rooms;
    private final SparringSocketTicketService tickets;
    private final LocalPracticeVideoStorageService localVideoStorage;

    @PostMapping
    @PreAuthorize("hasAuthority(T(com.dat.ai_receptionist_web.enums.Security.PermissionDefinition).SPARRING_OPERATE.getCode())")
    public SparringPracticeRoomResponse create(@Valid @RequestBody SparringPracticeCreateRequest request) {
        return rooms.create(request, TenantContext.requireTenantId());
    }

    @GetMapping("/{roomCode}")
    public SparringPracticeRoomResponse get(@PathVariable String roomCode) {
        return rooms.get(roomCode, TenantContext.requireTenantId());
    }

    @PostMapping("/{roomCode}/socket-ticket")
    public SparringSocketTicketResponse socketTicket(
            @PathVariable String roomCode,
            @RequestParam(defaultValue = "judge") String role
    ) {
        rooms.get(roomCode, TenantContext.requireTenantId());
        UUID userId = SecurityUtil.getCurrentUserId().orElseThrow();
        boolean hasOperatorPermission = SecurityUtil.getJwt().map(jwt -> jwt.getClaimAsStringList("permissions"))
                .map(values -> values.contains(PermissionDefinition.SPARRING_OPERATE.getCode())).orElse(false);
        boolean operator = switch (role) {
            // Nếu là judge thì không cần quyền, nếu là operator thì cần quyền SPARRING_OPERATE, còn role khác thì báo lỗi.
            case "judge" -> false;
            case "operator" -> {
                if (!hasOperatorPermission) throw new ApiException(SparringErrorCode.COMMAND_NOT_ALLOWED);
                yield true;
            }
            default -> throw new ApiException(SparringErrorCode.COMMAND_INVALID);
        };
        SparringSocketTicketService.IssuedTicket ticket = tickets.issue(roomCode, userId, operator, "practice");
        return new SparringSocketTicketResponse(roomCode, ticket.value(), operator, ticket.expiresAtEpochMs());
    }

    /**
     * Nhận raw binary MP4 stream từ trình duyệt qua LAN, lưu tạm trên disk và phát URL tương đối qua WebSocket.
     */
    @PutMapping(value = "/{roomCode}/video", consumes = "video/mp4")
    @PreAuthorize("hasAuthority(T(com.dat.ai_receptionist_web.enums.Security.PermissionDefinition).SPARRING_OPERATE.getCode())")
    public SparringPracticeRoomResponse uploadVideo(
            @PathVariable String roomCode,
            HttpServletRequest request
    ) throws IOException {
        rooms.requireTenant(roomCode, TenantContext.requireTenantId());
        rooms.expectedVideoPath(roomCode);
        long contentLength = request.getContentLengthLong();
        if (contentLength > LocalPracticeVideoStorageService.MAX_VIDEO_BYTES) {
            throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "Video exceeds 500 MB limit");
        }
        LocalPracticeVideoStorageService.StoredVideo stored = localVideoStorage.save(
                roomCode,
                request.getInputStream(),
                LocalPracticeVideoStorageService.MAX_VIDEO_BYTES
        );
        String videoUrl = "/api/v1/sparring/practice-rooms/" + roomCode + "/video.mp4?token=" + stored.token();
        return rooms.videoUploaded(roomCode, stored.objectPath(), videoUrl);
    }

    /**
     * Phát video MP4 qua LAN hỗ trợ GET/HEAD và HTTP 206 Partial Content (Range) cho Web và iOS/Android.
     */
    @RequestMapping(
            value = {"/{roomCode}/video", "/{roomCode}/video.mp4"},
            method = {RequestMethod.GET, RequestMethod.HEAD}
    )
    public ResponseEntity<StreamingResponseBody> streamVideo(
            @PathVariable String roomCode,
            @RequestParam String token,
            @RequestHeader HttpHeaders headers,
            HttpMethod method
    ) throws IOException {
        FileSystemResource resource = localVideoStorage.loadIfAuthorized(roomCode, token);
        long contentLength = resource.contentLength();
        List<HttpRange> ranges = headers.getRange();
        CacheControl cacheControl = CacheControl.maxAge(Duration.ofHours(1)).cachePrivate();
        boolean isHead = HttpMethod.HEAD.equals(method);

        if (ranges.isEmpty()) {
            ResponseEntity.BodyBuilder builder = ResponseEntity.ok()
                    .contentType(VIDEO_MP4)
                    .header(HttpHeaders.ACCEPT_RANGES, "bytes")
                    .cacheControl(cacheControl)
                    .contentLength(contentLength);
            if (isHead) {
                return builder.build();
            }
            return builder.body(streamRange(resource, 0, contentLength));
        }

        HttpRange range = ranges.get(0);
        long start = range.getRangeStart(contentLength);
        long end = range.getRangeEnd(contentLength);
        if (contentLength <= 0 || start >= contentLength || end < start) {
            return ResponseEntity.status(HttpStatus.REQUESTED_RANGE_NOT_SATISFIABLE)
                    .header(HttpHeaders.CONTENT_RANGE, "bytes */" + contentLength)
                    .build();
        }
        long rangeLength = end - start + 1;
        ResponseEntity.BodyBuilder builder = ResponseEntity.status(HttpStatus.PARTIAL_CONTENT)
                .contentType(VIDEO_MP4)
                .header(HttpHeaders.ACCEPT_RANGES, "bytes")
                .header(HttpHeaders.CONTENT_RANGE, "bytes " + start + "-" + end + "/" + contentLength)
                .cacheControl(cacheControl)
                .contentLength(rangeLength);
        if (isHead) {
            return builder.build();
        }
        return builder.body(streamRange(resource, start, rangeLength));
    }

    private static StreamingResponseBody streamRange(FileSystemResource resource, long start, long length) {
        return outputStream -> {
            byte[] buffer = new byte[65_536];
            long remaining = length;
            try (InputStream in = Files.newInputStream(resource.getFile().toPath())) {
                long skipped = 0;
                while (skipped < start) {
                    long s = in.skip(start - skipped);
                    if (s <= 0) break;
                    skipped += s;
                }
                while (remaining > 0) {
                    int read = in.read(buffer, 0, (int) Math.min(buffer.length, remaining));
                    if (read == -1) break;
                    outputStream.write(buffer, 0, read);
                    remaining -= read;
                }
            }
        };
    }

    @PostMapping("/{roomCode}/close")
    @PreAuthorize("hasAuthority(T(com.dat.ai_receptionist_web.enums.Security.PermissionDefinition).SPARRING_OPERATE.getCode())")
    public void close(@PathVariable String roomCode) {
        String objectPath = rooms.close(roomCode, TenantContext.requireTenantId());
        if (objectPath != null) localVideoStorage.deleteByObjectPath(objectPath);
    }
}
