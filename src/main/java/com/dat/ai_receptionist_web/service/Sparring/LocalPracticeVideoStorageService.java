package com.dat.ai_receptionist_web.service.Sparring;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Lưu trữ và cấp quyền stream video MP4 tạm trên đĩa cục bộ (LAN) cho phòng tập trọng tài.
 */
@Slf4j
@Service
public class LocalPracticeVideoStorageService {
    public static final long MAX_VIDEO_BYTES = 524_288_000L;
    private static final long TOKEN_TTL_MS = 24L * 60 * 60 * 1000;
    private static final int BUFFER_SIZE = 65_536;
    private static final Pattern ROOM_CODE_PATTERN = Pattern.compile("\\d{4}");
    private static final Pattern OBJECT_PATH_PATTERN = Pattern.compile("^practice/(\\d{4})/video\\.mp4$");

    private final Path baseDir;
    private final SecureRandom random = new SecureRandom();
    private final ConcurrentHashMap<String, VideoAccessToken> tokens = new ConcurrentHashMap<>();

    @Autowired
    public LocalPracticeVideoStorageService(
            @Value("${sparring.practice.video-dir:${java.io.tmpdir}/tkd-practice-videos}") String videoDir
    ) {
        this(Path.of(videoDir));
    }

    public LocalPracticeVideoStorageService(Path baseDir) {
        this.baseDir = baseDir.toAbsolutePath().normalize();
    }

    public StoredVideo save(String roomCode, InputStream input, long maxBytes) throws IOException {
        validateRoomCode(roomCode);
        Files.createDirectories(baseDir);
        Path target = videoFile(roomCode);
        Path tmp = baseDir.resolve(roomCode + ".mp4.tmp");

        long totalBytes = 0;
        byte[] buffer = new byte[BUFFER_SIZE];
        try {
            try (OutputStream out = Files.newOutputStream(tmp)) {
                int read;
                while ((read = input.read(buffer)) != -1) {
                    totalBytes += read;
                    if (totalBytes > maxBytes) {
                        throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "Video exceeds 500 MB limit");
                    }
                    out.write(buffer, 0, read);
                }
            }
            if (totalBytes == 0) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Video file is empty");
            }
            moveWithFallback(tmp, target);
        } catch (IOException | RuntimeException ex) {
            Files.deleteIfExists(tmp);
            throw ex;
        }

        String token = issueToken(roomCode);
        String objectPath = "practice/" + roomCode + "/video.mp4";
        return new StoredVideo(objectPath, token);
    }

    public FileSystemResource loadIfAuthorized(String roomCode, String token) {
        validateRoomCode(roomCode);
        if (token == null || token.isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid video token");
        }
        VideoAccessToken storedToken = tokens.get(roomCode);
        long now = Instant.now().toEpochMilli();
        if (storedToken == null || storedToken.expiresAtEpochMs() < now) {
            if (storedToken != null) {
                tokens.remove(roomCode, storedToken);
            }
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid video token");
        }
        boolean matched = MessageDigest.isEqual(
                storedToken.token().getBytes(StandardCharsets.UTF_8),
                token.getBytes(StandardCharsets.UTF_8)
        );
        if (!matched) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid video token");
        }

        Path target = videoFile(roomCode);
        if (!Files.isRegularFile(target)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Video not found");
        }
        return new FileSystemResource(target);
    }

    public void delete(String roomCode) {
        validateRoomCode(roomCode);
        tokens.remove(roomCode);
        try {
            Files.deleteIfExists(videoFile(roomCode));
            Files.deleteIfExists(baseDir.resolve(roomCode + ".mp4.tmp"));
        } catch (IOException ex) {
            log.warn("Could not delete local practice video for roomCode={}", roomCode, ex);
        }
    }

    public void deleteByObjectPath(String objectPath) {
        if (objectPath == null || objectPath.isBlank()) {
            return;
        }
        if (ROOM_CODE_PATTERN.matcher(objectPath).matches()) {
            delete(objectPath);
            return;
        }
        Matcher matcher = OBJECT_PATH_PATTERN.matcher(objectPath);
        if (matcher.matches()) {
            delete(matcher.group(1));
        }
    }

    private String issueToken(String roomCode) {
        byte[] bytes = new byte[24];
        random.nextBytes(bytes);
        String value = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        tokens.put(roomCode, new VideoAccessToken(value, Instant.now().toEpochMilli() + TOKEN_TTL_MS));
        return value;
    }

    private Path videoFile(String roomCode) {
        return baseDir.resolve(roomCode + ".mp4");
    }

    private static void validateRoomCode(String roomCode) {
        if (roomCode == null || !ROOM_CODE_PATTERN.matcher(roomCode).matches()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid room code");
        }
    }

    private static void moveWithFallback(Path source, Path target) throws IOException {
        try {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException ex) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private record VideoAccessToken(String token, long expiresAtEpochMs) {
    }

    public record StoredVideo(String objectPath, String token) {
    }
}
