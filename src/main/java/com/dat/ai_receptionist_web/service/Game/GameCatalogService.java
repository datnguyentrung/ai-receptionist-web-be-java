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
 * Loads pinned GDD V6.0 JSON catalogs from classpath:game/catalog/*.json
 * and computes deterministic SHA-256 content hash.
 */
@Service
@RequiredArgsConstructor
public class GameCatalogService {
    private final ObjectMapper objectMapper;

    @Getter private JsonNode companionsCatalog;
    @Getter private JsonNode cardsCatalog;
    @Getter private JsonNode equipmentCatalog;
    @Getter private JsonNode campaignCatalog;
    @Getter private JsonNode monthlyBossesCatalog;
    @Getter private JsonNode missionsCatalog;
    @Getter private JsonNode questionsCatalog;
    @Getter private JsonNode shopCatalog;
    @Getter private JsonNode achievementsCatalog;
    @Getter private JsonNode endgameCatalog;
    @Getter private String catalogHash;
    @Getter private final String catalogVersion = "6.0.0";

    private final Map<String, JsonNode> cardsById = new LinkedHashMap<>();
    private final Map<String, JsonNode> companionsById = new LinkedHashMap<>();
    private final Map<String, JsonNode> equipmentById = new LinkedHashMap<>();
    private final Map<Integer, JsonNode> stagesByNumber = new LinkedHashMap<>();
    private final Map<String, JsonNode> bossesById = new LinkedHashMap<>();
    private final Map<String, JsonNode> questionsById = new LinkedHashMap<>();

    @PostConstruct
    public void loadAll() {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            companionsCatalog = read("companions.json", md);
            cardsCatalog = read("cards.json", md);
            equipmentCatalog = read("equipment.json", md);
            campaignCatalog = read("campaign.json", md);
            monthlyBossesCatalog = read("monthly-bosses.json", md);
            missionsCatalog = read("missions.json", md);
            questionsCatalog = read("questions.json", md);
            shopCatalog = read("shop.json", md);
            achievementsCatalog = read("achievements.json", md);
            endgameCatalog = read("endgame.json", md);
            catalogHash = HexFormat.of().formatHex(md.digest());

            cardsCatalog.get("cards").forEach(n -> cardsById.put(n.get("id").asText(), n));
            companionsCatalog.get("companions").forEach(n -> companionsById.put(n.get("id").asText(), n));
            equipmentCatalog.get("items").forEach(n -> equipmentById.put(n.get("id").asText(), n));
            campaignCatalog.get("stages").forEach(n -> stagesByNumber.put(n.get("stageNumber").asInt(), n));
            monthlyBossesCatalog.get("bosses").forEach(n -> bossesById.put(n.get("id").asText(), n));
            questionsCatalog.get("questions").forEach(n -> questionsById.put(n.get("id").asText(), n));
        } catch (Exception e) {
            throw new IllegalStateException("Failed to load GDD V6.0 game catalogs", e);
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

    public JsonNode getCard(String cardId) { return cardsById.get(cardId); }
    public JsonNode getCompanion(String heroId) { return companionsById.get(heroId); }
    public JsonNode getEquipment(String equipId) { return equipmentById.get(equipId); }
    public JsonNode getStage(int stageNumber) { return stagesByNumber.get(stageNumber); }
    public JsonNode getBoss(String bossId) { return bossesById.get(bossId); }
    public JsonNode getQuestion(String questionId) { return questionsById.get(questionId); }
    public Collection<JsonNode> getAllCards() { return cardsById.values(); }
    public Collection<JsonNode> getAllQuestions() { return questionsById.values(); }
}
