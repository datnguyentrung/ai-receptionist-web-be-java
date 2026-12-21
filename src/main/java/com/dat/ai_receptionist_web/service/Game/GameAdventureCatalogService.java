package com.dat.ai_receptionist_web.service.Game;

import com.dat.ai_receptionist_web.dto.Game.GameRunDtos.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

import java.security.MessageDigest;
import java.util.*;

/**
 * Server-side catalog for the climbing tower: chapters (with the platforms the server accepts
 * checkpoints for) and cosmetic skins. Platform ids MUST match the frontend chapter catalog.
 */
@Service
public class GameAdventureCatalogService {
    public static final String CATALOG_VERSION = "adventure.2";
    public static final String DEFAULT_CHAPTER_ID = "ch1_dojo";
    public static final String DEFAULT_SKIN_ID = "tbot_classic";

    private final List<ChapterSpec> chapters;
    private final Map<String, ChapterSpec> chapterMap;
    private final List<SkinSpec> skins;
    private final Map<String, SkinSpec> skinMap;
    private final String catalogHash;

    public GameAdventureCatalogService(ObjectMapper objectMapper) {
        this.chapters = buildChapters();
        this.chapterMap = new LinkedHashMap<>();
        for (ChapterSpec c : chapters) chapterMap.put(c.id(), c);

        this.skins = buildSkins();
        this.skinMap = new LinkedHashMap<>();
        for (SkinSpec s : skins) skinMap.put(s.id(), s);

        this.catalogHash = computeHash(objectMapper);
    }

    public String getCatalogVersion() {
        return CATALOG_VERSION;
    }

    public String getCatalogHash() {
        return catalogHash;
    }

    public CatalogResponse getCatalogResponse() {
        return new CatalogResponse(CATALOG_VERSION, catalogHash, chapters, skins);
    }

    public Optional<ChapterSpec> findChapter(String chapterId) {
        return Optional.ofNullable(chapterMap.get(chapterId));
    }

    public String getNextChapterId(String chapterId) {
        for (int i = 0; i < chapters.size(); i++) {
            if (chapters.get(i).id().equals(chapterId) && i + 1 < chapters.size()) {
                return chapters.get(i + 1).id();
            }
        }
        return null;
    }

    public Optional<SkinSpec> findSkin(String id) {
        return Optional.ofNullable(skinMap.get(id));
    }

    private String computeHash(ObjectMapper objectMapper) {
        try {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("catalogVersion", CATALOG_VERSION);
            payload.put("chapters", chapters);
            payload.put("skins", skins);
            byte[] json = objectMapper.writeValueAsBytes(payload);
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(json);
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException("Failed to compute catalog hash", e);
        }
    }

    private List<ChapterSpec> buildChapters() {
        return List.of(
                new ChapterSpec(
                        "ch1_dojo", 1, "Sân Võ Đường", "Chương 1 • Khởi đầu bước nhảy Tolo", 1,
                        360.0, 0.0, -1240.0, 180.0, -1240.0,
                        List.of(
                        new PlatformSpec("ch1_p0", 0.0, 0.0, 360.0, 24.0, "floor", 0),
                        new PlatformSpec("ch1_p1", 185.0, -115.0, 135.0, 18.0, "one_way", 5),
                        new PlatformSpec("ch1_p2", 35.0, -240.0, 135.0, 18.0, "one_way", 5),
                        new PlatformSpec("ch1_r1", 290.0, -310.0, 60.0, 18.0, "one_way", 20),
                        new PlatformSpec("ch1_p3", 180.0, -375.0, 130.0, 18.0, "one_way", 8),
                        new PlatformSpec("ch1_p4", 40.0, -515.0, 125.0, 18.0, "one_way", 8),
                        new PlatformSpec("ch1_p5", 190.0, -660.0, 125.0, 18.0, "one_way", 10),
                        new PlatformSpec("ch1_p6", 45.0, -805.0, 120.0, 18.0, "one_way", 10),
                        new PlatformSpec("ch1_p7", 185.0, -955.0, 120.0, 18.0, "one_way", 12),
                        new PlatformSpec("ch1_p8", 45.0, -1100.0, 125.0, 18.0, "one_way", 12),
                        new PlatformSpec("ch1_p9", 80.0, -1240.0, 200.0, 22.0, "checkpoint", 20)
                        ),
                        60, 120),
                new ChapterSpec(
                        "ch2_bamboo", 2, "Rừng Tre", "Chương 2 • Thử thách thân pháp giữa rừng trúc", 1,
                        360.0, 0.0, -1720.0, 180.0, -1720.0,
                        List.of(
                        new PlatformSpec("ch2_p0", 0.0, 0.0, 360.0, 24.0, "floor", 0),
                        new PlatformSpec("ch2_p1", 30.0, -120.0, 125.0, 18.0, "one_way", 6),
                        new PlatformSpec("ch2_p2", 200.0, -255.0, 120.0, 18.0, "one_way", 6),
                        new PlatformSpec("ch2_p3", 40.0, -400.0, 115.0, 18.0, "moving", 8),
                        new PlatformSpec("ch2_r1", 300.0, -480.0, 50.0, 18.0, "one_way", 24),
                        new PlatformSpec("ch2_p4", 195.0, -555.0, 115.0, 18.0, "one_way", 8),
                        new PlatformSpec("ch2_p5", 35.0, -715.0, 110.0, 18.0, "ice", 10),
                        new PlatformSpec("ch2_p6", 205.0, -875.0, 110.0, 18.0, "crumble", 10),
                        new PlatformSpec("ch2_p7", 50.0, -1045.0, 105.0, 18.0, "one_way", 12),
                        new PlatformSpec("ch2_r2", 160.0, -1130.0, 50.0, 18.0, "one_way", 30),
                        new PlatformSpec("ch2_p8", 195.0, -1210.0, 105.0, 18.0, "moving", 12),
                        new PlatformSpec("ch2_p9", 40.0, -1385.0, 110.0, 18.0, "ice", 14),
                        new PlatformSpec("ch2_p10", 195.0, -1555.0, 110.0, 18.0, "one_way", 14),
                        new PlatformSpec("ch2_p11", 85.0, -1720.0, 190.0, 22.0, "checkpoint", 25)
                        ),
                        85, 170),
                new ChapterSpec(
                        "ch3_cliff", 3, "Vách Núi", "Chương 3 • Đỉnh Thạch Vương hiểm trở", 1,
                        360.0, 0.0, -2260.0, 180.0, -2260.0,
                        List.of(
                        new PlatformSpec("ch3_p0", 0.0, 0.0, 360.0, 24.0, "floor", 0),
                        new PlatformSpec("ch3_p1", 195.0, -130.0, 115.0, 18.0, "one_way", 8),
                        new PlatformSpec("ch3_p2", 35.0, -275.0, 110.0, 18.0, "moving", 8),
                        new PlatformSpec("ch3_p3", 200.0, -435.0, 105.0, 18.0, "ice", 10),
                        new PlatformSpec("ch3_p4", 40.0, -600.0, 105.0, 18.0, "crumble", 10),
                        new PlatformSpec("ch3_r1", 300.0, -690.0, 50.0, 18.0, "one_way", 26),
                        new PlatformSpec("ch3_p5", 205.0, -775.0, 100.0, 18.0, "one_way", 12),
                        new PlatformSpec("ch3_p6", 45.0, -955.0, 100.0, 18.0, "bounce", 12),
                        new PlatformSpec("ch3_p7", 205.0, -1140.0, 95.0, 18.0, "ice", 14),
                        new PlatformSpec("ch3_p8", 45.0, -1325.0, 95.0, 18.0, "moving", 14),
                        new PlatformSpec("ch3_p9", 200.0, -1515.0, 95.0, 18.0, "one_way", 16),
                        new PlatformSpec("ch3_r2", 150.0, -1610.0, 50.0, 18.0, "one_way", 36),
                        new PlatformSpec("ch3_p10", 50.0, -1705.0, 95.0, 18.0, "crumble", 16),
                        new PlatformSpec("ch3_p11", 200.0, -1895.0, 100.0, 18.0, "one_way", 18),
                        new PlatformSpec("ch3_p12", 55.0, -2080.0, 105.0, 18.0, "one_way", 18),
                        new PlatformSpec("ch3_p13", 90.0, -2260.0, 180.0, 22.0, "checkpoint", 30)
                        ),
                        120, 240),
                new ChapterSpec(
                        "ch4_glacier", 4, "Đỉnh Băng Giá", "Chương 4 • Băng trơn, gió rét và vách gai băng", 1,
                        360.0, 0.0, -3480.0, 180.0, -3480.0,
                        List.of(
                        new PlatformSpec("ch4_p0", 0.0, 0.0, 360.0, 24.0, "floor", 0),
                        new PlatformSpec("ch4_p1", 40.0, -135.0, 110.0, 18.0, "one_way", 10),
                        new PlatformSpec("ch4_p2", 205.0, -280.0, 105.0, 18.0, "ice", 10),
                        new PlatformSpec("ch4_p3", 45.0, -440.0, 100.0, 18.0, "moving", 12),
                        new PlatformSpec("ch4_p4", 205.0, -605.0, 95.0, 18.0, "ice", 12),
                        new PlatformSpec("ch4_r1", 300.0, -700.0, 50.0, 18.0, "one_way", 38),
                        new PlatformSpec("ch4_p5", 45.0, -780.0, 95.0, 18.0, "crumble", 14),
                        new PlatformSpec("ch4_p6", 200.0, -955.0, 95.0, 18.0, "bounce", 14),
                        new PlatformSpec("ch4_p7", 50.0, -1150.0, 95.0, 18.0, "ice", 14),
                        new PlatformSpec("ch4_p8", 205.0, -1330.0, 90.0, 18.0, "moving", 16),
                        new PlatformSpec("ch4_p9", 50.0, -1515.0, 90.0, 18.0, "crumble", 16),
                        new PlatformSpec("ch4_r2", 155.0, -1610.0, 48.0, 18.0, "ice", 42),
                        new PlatformSpec("ch4_p10", 205.0, -1700.0, 90.0, 18.0, "one_way", 16),
                        new PlatformSpec("ch4_p11", 50.0, -1885.0, 90.0, 18.0, "ice", 18),
                        new PlatformSpec("ch4_p12", 205.0, -2075.0, 90.0, 18.0, "moving", 18),
                        new PlatformSpec("ch4_p13", 45.0, -2265.0, 90.0, 18.0, "bounce", 18),
                        new PlatformSpec("ch4_p14", 205.0, -2465.0, 88.0, 18.0, "crumble", 20),
                        new PlatformSpec("ch4_p15", 55.0, -2660.0, 88.0, 18.0, "ice", 20),
                        new PlatformSpec("ch4_r3", 280.0, -2755.0, 48.0, 18.0, "one_way", 48),
                        new PlatformSpec("ch4_p16", 205.0, -2855.0, 90.0, 18.0, "moving", 20),
                        new PlatformSpec("ch4_p17", 55.0, -3055.0, 90.0, 18.0, "ice", 22),
                        new PlatformSpec("ch4_p18", 200.0, -3260.0, 92.0, 18.0, "one_way", 22),
                        new PlatformSpec("ch4_p19", 90.0, -3480.0, 180.0, 22.0, "checkpoint", 40)
                        ),
                        170, 340),
                new ChapterSpec(
                        "ch5_tempest", 5, "Tháp Bão Tố", "Chương 5 • Gió xoáy, đá rơi và trần đá cản lối", 1,
                        360.0, 0.0, -4560.0, 180.0, -4560.0,
                        List.of(
                        new PlatformSpec("ch5_p0", 0.0, 0.0, 360.0, 24.0, "floor", 0),
                        new PlatformSpec("ch5_p1", 195.0, -140.0, 105.0, 18.0, "one_way", 12),
                        new PlatformSpec("ch5_p2", 40.0, -295.0, 100.0, 18.0, "moving", 12),
                        new PlatformSpec("ch5_p3", 205.0, -460.0, 95.0, 18.0, "crumble", 14),
                        new PlatformSpec("ch5_p4", 45.0, -635.0, 95.0, 18.0, "ice", 14),
                        new PlatformSpec("ch5_p5", 205.0, -815.0, 90.0, 18.0, "one_way", 14),
                        new PlatformSpec("ch5_r1", 15.0, -910.0, 48.0, 18.0, "one_way", 46),
                        new PlatformSpec("ch5_p6", 50.0, -1005.0, 90.0, 18.0, "bounce", 16),
                        new PlatformSpec("ch5_p7", 205.0, -1205.0, 90.0, 18.0, "moving", 16),
                        new PlatformSpec("ch5_p8", 45.0, -1395.0, 88.0, 18.0, "crumble", 18),
                        new PlatformSpec("ch5_p9", 205.0, -1585.0, 88.0, 18.0, "ice", 18),
                        new PlatformSpec("ch5_p10", 50.0, -1780.0, 88.0, 18.0, "one_way", 18),
                        new PlatformSpec("ch5_p11", 200.0, -1975.0, 88.0, 18.0, "moving", 20),
                        new PlatformSpec("ch5_r2", 298.0, -2075.0, 46.0, 18.0, "ice", 52),
                        new PlatformSpec("ch5_p12", 45.0, -2170.0, 86.0, 18.0, "crumble", 20),
                        new PlatformSpec("ch5_p13", 205.0, -2370.0, 86.0, 18.0, "bounce", 20),
                        new PlatformSpec("ch5_p14", 50.0, -2575.0, 86.0, 18.0, "ice", 22),
                        new PlatformSpec("ch5_p15", 205.0, -2775.0, 86.0, 18.0, "crumble", 22),
                        new PlatformSpec("ch5_p16", 45.0, -2975.0, 86.0, 18.0, "moving", 22),
                        new PlatformSpec("ch5_p17", 205.0, -3175.0, 84.0, 18.0, "one_way", 24),
                        new PlatformSpec("ch5_r3", 150.0, -3275.0, 46.0, 18.0, "one_way", 58),
                        new PlatformSpec("ch5_p18", 50.0, -3375.0, 84.0, 18.0, "ice", 24),
                        new PlatformSpec("ch5_p19", 205.0, -3575.0, 84.0, 18.0, "crumble", 24),
                        new PlatformSpec("ch5_p20", 50.0, -3775.0, 84.0, 18.0, "bounce", 26),
                        new PlatformSpec("ch5_p21", 205.0, -3980.0, 84.0, 18.0, "moving", 26),
                        new PlatformSpec("ch5_p22", 50.0, -4180.0, 86.0, 18.0, "ice", 28),
                        new PlatformSpec("ch5_p23", 200.0, -4375.0, 90.0, 18.0, "one_way", 28),
                        new PlatformSpec("ch5_p24", 90.0, -4560.0, 180.0, 22.0, "checkpoint", 50)
                        ),
                        230, 460),
                new ChapterSpec(
                        "ch6_dragon_peak", 6, "Đỉnh Long Vương", "Chương 6 • Trường thành thử thách — chậm đầu, khốc liệt về sau", 1,
                        360.0, 0.0, -5920.0, 180.0, -5920.0,
                        List.of(
                        new PlatformSpec("ch6_p0", 0.0, 0.0, 360.0, 24.0, "floor", 0),
                        new PlatformSpec("ch6_p1", 40.0, -140.0, 108.0, 18.0, "one_way", 14),
                        new PlatformSpec("ch6_p2", 205.0, -290.0, 104.0, 18.0, "one_way", 14),
                        new PlatformSpec("ch6_p3", 45.0, -450.0, 100.0, 18.0, "ice", 16),
                        new PlatformSpec("ch6_p4", 205.0, -620.0, 98.0, 18.0, "moving", 16),
                        new PlatformSpec("ch6_p5", 45.0, -795.0, 96.0, 18.0, "crumble", 18),
                        new PlatformSpec("ch6_p6", 205.0, -975.0, 94.0, 18.0, "one_way", 18),
                        new PlatformSpec("ch6_r1", 300.0, -1070.0, 46.0, 18.0, "one_way", 60),
                        new PlatformSpec("ch6_p7", 50.0, -1165.0, 92.0, 18.0, "bounce", 18),
                        new PlatformSpec("ch6_p8", 205.0, -1370.0, 90.0, 18.0, "ice", 20),
                        new PlatformSpec("ch6_p9", 45.0, -1570.0, 88.0, 18.0, "moving", 20),
                        new PlatformSpec("ch6_p10", 205.0, -1770.0, 86.0, 18.0, "crumble", 22),
                        new PlatformSpec("ch6_p11", 45.0, -1975.0, 86.0, 18.0, "ice", 22),
                        new PlatformSpec("ch6_p12", 205.0, -2180.0, 86.0, 18.0, "moving", 22),
                        new PlatformSpec("ch6_r2", 15.0, -2280.0, 46.0, 18.0, "crumble", 66),
                        new PlatformSpec("ch6_p13", 45.0, -2385.0, 84.0, 18.0, "bounce", 24),
                        new PlatformSpec("ch6_p14", 205.0, -2595.0, 84.0, 18.0, "crumble", 24),
                        new PlatformSpec("ch6_p15", 45.0, -2805.0, 84.0, 18.0, "ice", 24),
                        new PlatformSpec("ch6_p16", 205.0, -3015.0, 82.0, 18.0, "moving", 26),
                        new PlatformSpec("ch6_p17", 50.0, -3225.0, 82.0, 18.0, "crumble", 26),
                        new PlatformSpec("ch6_p18", 205.0, -3435.0, 80.0, 18.0, "ice", 28),
                        new PlatformSpec("ch6_r3", 152.0, -3540.0, 44.0, 18.0, "one_way", 74),
                        new PlatformSpec("ch6_p19", 45.0, -3645.0, 80.0, 18.0, "moving", 28),
                        new PlatformSpec("ch6_p20", 205.0, -3855.0, 80.0, 18.0, "bounce", 28),
                        new PlatformSpec("ch6_p21", 45.0, -4070.0, 78.0, 18.0, "crumble", 30),
                        new PlatformSpec("ch6_p22", 205.0, -4285.0, 78.0, 18.0, "ice", 30),
                        new PlatformSpec("ch6_p23", 45.0, -4500.0, 78.0, 18.0, "moving", 30),
                        new PlatformSpec("ch6_p24", 205.0, -4715.0, 78.0, 18.0, "crumble", 32),
                        new PlatformSpec("ch6_r4", 300.0, -4820.0, 44.0, 18.0, "ice", 82),
                        new PlatformSpec("ch6_p25", 45.0, -4925.0, 78.0, 18.0, "ice", 32),
                        new PlatformSpec("ch6_p26", 205.0, -5140.0, 78.0, 18.0, "bounce", 32),
                        new PlatformSpec("ch6_p27", 50.0, -5355.0, 80.0, 18.0, "crumble", 34),
                        new PlatformSpec("ch6_p28", 205.0, -5565.0, 82.0, 18.0, "moving", 34),
                        new PlatformSpec("ch6_p29", 60.0, -5750.0, 88.0, 18.0, "one_way", 36),
                        new PlatformSpec("ch6_p30", 90.0, -5920.0, 180.0, 22.0, "checkpoint", 70)
                        ),
                        320, 650)
        );
    }

    private List<SkinSpec> buildSkins() {
        return List.of(
                new SkinSpec("tbot_classic", "TBot Võ Đường", "Trang phục võ sinh tiêu chuẩn (Mặc định)", 0, "Mặc định", "none"),
                new SkinSpec("tbot_gold", "TBot Kim Đai", "Phiên bản ánh kim kỷ niệm (Chỉ ngoại hình)", 120, "Kim Đai", "sepia(0.6) saturate(1.8) brightness(1.08)"),
                new SkinSpec("tbot_shadow", "TBot Ảnh Vệ", "Phiên bản tím huyền bí (Chỉ ngoại hình)", 180, "Ảnh Vệ", "hue-rotate(220deg) saturate(1.3)")
        );
    }
}
