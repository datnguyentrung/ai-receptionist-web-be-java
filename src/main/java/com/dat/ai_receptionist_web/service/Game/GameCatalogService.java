package com.dat.ai_receptionist_web.service.Game;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

/**
 * Loads the pinned mission and quiz catalogs from classpath:game/catalog/*.json
 * and computes a deterministic SHA-256 content hash.
 * (The climbing-tower catalog lives in {@link GameAdventureCatalogService}.)
 */
@Service
@RequiredArgsConstructor
public class GameCatalogService {
    private final ObjectMapper objectMapper;

    @Getter private JsonNode missionsCatalog;
    @Getter private JsonNode questionsCatalog;
    @Getter private String catalogHash;
    @Getter private final String catalogVersion = "6.0.0";

    private final Map<String, JsonNode> questionsById = new LinkedHashMap<>();

    @PostConstruct
    public void loadAll() {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            missionsCatalog = read("missions.json", md);
            questionsCatalog = read("questions.json", md);
            catalogHash = HexFormat.of().formatHex(md.digest());

            questionsCatalog.get("questions").forEach(n -> questionsById.put(n.get("id").asText(), n));
        } catch (Exception e) {
            throw new IllegalStateException("Failed to load game catalogs", e);
        }
    }

    private JsonNode read(String fileName, MessageDigest md) throws IOException {
        ClassPathResource res = new ClassPathResource("game/catalog/" + fileName);
        try (InputStream is = res.getInputStream()) {
            byte[] bytes = is.readAllBytes();
            md.update(bytes);
            return objectMapper.readTree(new String(bytes, StandardCharsets.UTF_8));
        }
    }

    public JsonNode getQuestion(String questionId) { return questionsById.get(questionId); }
    public Collection<JsonNode> getAllQuestions() { return questionsById.values(); }
}
