package com.dat.ai_receptionist_web.socket;

import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.service.Game.GameBattleService;
import com.dat.ai_receptionist_web.service.Game.engine.GameCombatModels.EngineStepResult;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.NonNull;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import java.io.IOException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

@Component
@RequiredArgsConstructor
public class GameBattleWebSocketHandler extends TextWebSocketHandler {
    private final ObjectMapper objectMapper;
    private final GameBattleService battleService;

    private final Map<String, WebSocketSession> activeWriterByBattle = new ConcurrentHashMap<>();

    @Override
    public void afterConnectionEstablished(@NonNull WebSocketSession session) throws IOException {
        sendJson(session, Map.of("type", "ACK", "payload", Map.of("connected", true)));
    }

    @Override
    protected void handleTextMessage(@NonNull WebSocketSession session, @NonNull TextMessage message) throws Exception {
        JsonNode root = objectMapper.readTree(message.getPayload());
        String type = root.path("type").asText("");
        if ("PING".equals(type)) {
            sendJson(session, Map.of("type", "PONG", "clientTime", root.path("payload").path("clientTime").asLong(0)));
            return;
        }
        String battleIdStr = root.path("battleId").asText("");
        String studentIdStr = root.path("studentId").asText("");
        String tenantIdStr = root.path("tenantId").asText("");
        if (battleIdStr.isEmpty() || studentIdStr.isEmpty()) {
            sendJson(session, Map.of("type", "REJECT", "errorCode", "INVALID_COMMAND"));
            return;
        }
        UUID battleId = UUID.fromString(battleIdStr);
        UUID studentId = UUID.fromString(studentIdStr);
        UUID tenantId = tenantIdStr.isEmpty() ? TenantContext.DEFAULT_TENANT_ID : UUID.fromString(tenantIdStr);

        if ("HELLO".equals(type) || "RESUME".equals(type)) {
            WebSocketSession prev = activeWriterByBattle.put(battleIdStr, session);
            if (prev != null && prev != session && prev.isOpen()) {
                sendJson(prev, Map.of("type", "CONNECTION_REPLACED", "battleId", battleIdStr, "payload", Map.of("writerLeaseLost", true)));
            }
            var snap = TenantContext.runWithTenant(tenantId, () -> battleService.getSnapshot(studentId, battleId));
            sendJson(session, Map.of("type", "STATE_SNAPSHOT", "battleId", battleIdStr, "seq", snap.getLastSeq(), "stateVersion", snap.getStateVersion(), "round", snap.getRound(), "payload", snap));
            return;
        }

        UUID actionId = UUID.fromString(root.path("actionId").asText(UUID.randomUUID().toString()));
        int expectedVersion = root.path("expectedVersion").asInt(1);
        Map<String, Object> payload = objectMapper.convertValue(root.path("payload"), Map.class);
        if (payload == null) payload = Map.of();

        Map<String, Object> finalPayload = payload;
        EngineStepResult res = TenantContext.runWithTenant(tenantId, () ->
                battleService.handleCommand(studentId, battleId, actionId, type, expectedVersion, finalPayload));

        if (!res.isAccepted()) {
            sendJson(session, Map.of("type", "REJECT", "battleId", battleIdStr, "actionId", actionId.toString(), "errorCode", res.getErrorCode()));
        } else {
            sendJson(session, Map.of("type", "ACK", "battleId", battleIdStr, "actionId", actionId.toString(), "acceptedVersion", res.getSnapshot().getStateVersion()));
            for (var ev : res.getEvents()) {
                sendJson(session, Map.of("type", ev.getType(), "battleId", battleIdStr, "seq", ev.getSeq(), "stateVersion", ev.getStateVersion(), "round", ev.getRound(), "payload", ev.getPayload()));
            }
        }
    }

    @Override
    public void afterConnectionClosed(@NonNull WebSocketSession session, @NonNull CloseStatus status) {
        activeWriterByBattle.values().removeIf(s -> s == session);
    }

    private void sendJson(WebSocketSession session, Object obj) throws IOException {
        if (session.isOpen()) {
            session.sendMessage(new TextMessage(objectMapper.writeValueAsString(obj)));
        }
    }
}
