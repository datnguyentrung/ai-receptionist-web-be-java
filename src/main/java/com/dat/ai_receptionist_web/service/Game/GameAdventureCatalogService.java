package com.dat.ai_receptionist_web.service.Game;

import com.dat.ai_receptionist_web.dto.Game.GameRunDtos.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

@Service
public class GameAdventureCatalogService {
    public static final String CATALOG_VERSION = "adventure.1";
    public static final String DEFAULT_CHAPTER_ID = "ch1_dojo";
    public static final String DEFAULT_ULTIMATE_ID = "cuon360";
    public static final String DEFAULT_SKIN_ID = "tbot_classic";

    public static final List<String> SPECIAL_TECHNIQUE_IDS = List.of(
            "bande", "side", "slide", "glide_axe", "heel_hook", "spin", "axe_kick", "combo"
    );
    public static final List<String> ENHANCEMENT_IDS = List.of(
            "than_toc", "khong_lo", "tinh_gon", "cu_dai", "tam_xa",
            "nhan_doi", "tam_lien", "lien_xa", "cuong_kich", "tu_luc",
            "cuong_luc", "bao_luc", "trong_kich", "pha_the", "khuech_dai",
            "du_luc", "chan_luc", "tuc_phat"
    );
    private static final List<String> SIZE_EXCLUSIVITY_GROUP = List.of("khong_lo", "tinh_gon", "cu_dai");
    private static final Map<String, String> LEGACY_ENHANCEMENT_MAP = Map.of(
            "power", "cuong_luc",
            "speed", "lien_xa",
            "range", "tam_xa"
    );

    private final List<ChapterSpec> chapters;
    private final Map<String, ChapterSpec> chapterMap;
    private final List<TechniqueSpec> techniques;
    private final Map<String, TechniqueSpec> techniqueMap;
    private final List<EnhancementSpec> enhancements;
    private final Map<String, EnhancementSpec> enhancementMap;
    private final List<UltimateSpec> ultimates;
    private final Map<String, UltimateSpec> ultimateMap;
    private final List<SkinSpec> skins;
    private final Map<String, SkinSpec> skinMap;
    private final String catalogHash;

    public GameAdventureCatalogService(ObjectMapper objectMapper) {
        this.chapters = buildChapters();
        this.chapterMap = new LinkedHashMap<>();
        for (ChapterSpec c : chapters) chapterMap.put(c.id(), c);

        this.techniques = buildTechniques();
        this.techniqueMap = new LinkedHashMap<>();
        for (TechniqueSpec t : techniques) techniqueMap.put(t.id(), t);

        this.enhancements = buildEnhancements();
        this.enhancementMap = new LinkedHashMap<>();
        for (EnhancementSpec e : enhancements) enhancementMap.put(e.id(), e);

        this.ultimates = buildUltimates();
        this.ultimateMap = new LinkedHashMap<>();
        for (UltimateSpec u : ultimates) ultimateMap.put(u.id(), u);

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
        return new CatalogResponse(CATALOG_VERSION, catalogHash, chapters, techniques, enhancements, ultimates, skins);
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

    public Optional<TechniqueSpec> findTechnique(String id) {
        return Optional.ofNullable(techniqueMap.get(id));
    }

    public Optional<EnhancementSpec> findEnhancement(String id) {
        return Optional.ofNullable(enhancementMap.get(id));
    }

    public Optional<UltimateSpec> findUltimate(String id) {
        return Optional.ofNullable(ultimateMap.get(id));
    }

    public Optional<SkinSpec> findSkin(String id) {
        return Optional.ofNullable(skinMap.get(id));
    }

    public int computeUltimateDamage(String ultimateId, double powerMult, double statDamageMult) {
        UltimateSpec spec = ultimateMap.getOrDefault(ultimateId, ultimateMap.get(DEFAULT_ULTIMATE_ID));
        int baseTolo = techniqueMap.get("tolo").damage(); // 24
        return (int) Math.round(baseTolo * spec.baseDamageMultiplier() * powerMult * statDamageMult);
    }

    public RunBuildDto createInitialBuild(int maxHp) {
        return new RunBuildDto(
                new ArrayList<>(List.of("tolo")),
                new LinkedHashMap<>(),
                1.0,
                1.0,
                1.0,
                1.0,
                false,
                false,
                390,
                maxHp,
                maxHp,
                new ArrayList<>()
        );
    }

    public RunBuildDto cloneBuild(RunBuildDto b) {
        return new RunBuildDto(
                new ArrayList<>(b.techniques()),
                new LinkedHashMap<>(b.enhancements()),
                b.powerMult(),
                b.rateMult(),
                b.moveMult(),
                b.kiGainMult(),
                b.pierce(),
                b.homing(),
                b.shotRange(),
                b.hp(),
                b.maxHp(),
                new ArrayList<>(b.appliedOfferIds())
        );
    }

    /**
     * Exact Mulberry32 PRNG matching TaekLink-web/src/features/game/v7/catalog/skills.ts.
     */
    public static final class Mulberry32 {
        private int state;

        public Mulberry32(long seed) {
            this.state = (int) (seed & 0xFFFFFFFFL);
        }

        public double nextDouble() {
            state = state + 0x6d2b79f5;
            int t = (state ^ (state >>> 15)) * (1 | state);
            t = (t + ((t ^ (t >>> 7)) * (61 | t))) ^ t;
            long unsigned = Integer.toUnsignedLong(t ^ (t >>> 14));
            return unsigned / 4294967296.0;
        }
    }

    private <T> List<T> seededShuffle(List<T> items, Mulberry32 rng) {
        List<T> copy = new ArrayList<>(items);
        for (int i = copy.size() - 1; i > 0; i--) {
            int j = (int) Math.floor(rng.nextDouble() * (i + 1));
            T tmp = copy.get(i);
            copy.set(i, copy.get(j));
            copy.set(j, tmp);
        }
        return copy;
    }

    public List<UpgradeOptionDto> generateUpgradeChoices(long seed, RunBuildDto build, boolean prioritizeTechniques) {
        Mulberry32 rng = new Mulberry32(seed);

        List<String> unownedTechIds = SPECIAL_TECHNIQUE_IDS.stream()
                .filter(id -> !build.techniques().contains(id))
                .toList();
        List<UpgradeOptionDto> unownedTechniques = seededShuffle(unownedTechIds, rng).stream()
                .map(id -> {
                    TechniqueSpec t = techniqueMap.get(id);
                    String desc = String.format("Kỹ thuật • Tầm %d–%d • %d sát thương",
                            (int) t.activationMin(), (int) t.activationMax(), t.damage());
                    return new UpgradeOptionDto(t.id(), "technique", t.name(), desc, 0, 1);
                })
                .toList();

        List<String> eligibleEnhIds = ENHANCEMENT_IDS.stream()
                .filter(id -> isEnhancementEligible(id, build))
                .toList();
        List<UpgradeOptionDto> eligibleEnhancements = seededShuffle(eligibleEnhIds, rng).stream()
                .map(id -> {
                    EnhancementSpec e = enhancementMap.get(id);
                    int stacks = build.enhancements().getOrDefault(id, 0);
                    return new UpgradeOptionDto(e.id(), "enhancement", e.name(), e.description(), stacks, e.maxStacks());
                })
                .toList();

        List<UpgradeOptionDto> selected = new ArrayList<>();
        Set<String> seen = new HashSet<>();

        if (prioritizeTechniques) {
            for (UpgradeOptionDto opt : unownedTechniques) pushUnique(selected, seen, opt);
            for (UpgradeOptionDto opt : eligibleEnhancements) pushUnique(selected, seen, opt);
        } else {
            List<UpgradeOptionDto> combined = new ArrayList<>(unownedTechniques.size() + eligibleEnhancements.size());
            combined.addAll(unownedTechniques);
            combined.addAll(eligibleEnhancements);
            for (UpgradeOptionDto opt : seededShuffle(combined, rng)) pushUnique(selected, seen, opt);
        }
        return selected;
    }

    private void pushUnique(List<UpgradeOptionDto> selected, Set<String> seen, UpgradeOptionDto opt) {
        if (selected.size() >= 3 || seen.contains(opt.id())) return;
        seen.add(opt.id());
        selected.add(opt);
    }

    private boolean isEnhancementEligible(String id, RunBuildDto build) {
        EnhancementSpec spec = enhancementMap.get(id);
        if (spec == null) return false;
        int stacks = build.enhancements().getOrDefault(id, 0);
        if (stacks >= spec.maxStacks()) return false;

        if (SIZE_EXCLUSIVITY_GROUP.contains(id)) {
            boolean anyOtherSize = SIZE_EXCLUSIVITY_GROUP.stream()
                    .anyMatch(other -> !other.equals(id) && build.enhancements().getOrDefault(other, 0) > 0);
            if (anyOtherSize) return false;
        }
        if ("nhan_doi".equals(id) && build.enhancements().getOrDefault("tam_lien", 0) > 0) {
            return false;
        }
        return isModifierCompatibleWithTechniques(id, build.techniques());
    }

    public boolean isModifierCompatibleWithTechniques(String modId, List<String> techniques) {
        List<String> techs = (techniques == null || techniques.isEmpty()) ? List.of("tolo") : techniques;
        return switch (modId) {
            case "than_toc" -> techs.stream().anyMatch(t ->
                    List.of("tolo", "bande", "side", "slide", "heel_hook", "spin").contains(t));
            case "khuech_dai" -> techs.stream().anyMatch(t -> "glide_axe".equals(t) || "axe_kick".equals(t));
            case "du_luc" -> techs.contains("heel_hook");
            case "chan_luc" -> techs.contains("side");
            case "tuc_phat" -> techs.stream().anyMatch(t ->
                    "glide_axe".equals(t) || "axe_kick".equals(t) || "tolo".equals(t));
            default -> true;
        };
    }

    public RunBuildDto applyUpgradeChoice(RunBuildDto build, String offerId, List<UpgradeOptionDto> choices, String optionId) {
        RunBuildDto next = cloneBuild(build);
        if (next.appliedOfferIds().contains(offerId)) {
            return next;
        }
        UpgradeOptionDto chosen = choices.stream()
                .filter(c -> c.id().equals(optionId))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Invalid optionId: " + optionId));

        List<String> techs = new ArrayList<>(next.techniques());
        Map<String, Integer> enhs = new LinkedHashMap<>(next.enhancements());
        double powerMult = next.powerMult();
        double rateMult = next.rateMult();
        double moveMult = next.moveMult();
        double kiGainMult = next.kiGainMult();
        boolean pierce = next.pierce();
        boolean homing = next.homing();
        int shotRange = next.shotRange();
        int hp = next.hp();
        int maxHp = next.maxHp();

        if ("technique".equals(chosen.category())) {
            if (!techs.contains(chosen.id())) {
                techs.add(chosen.id());
            }
        } else {
            String resolvedId = LEGACY_ENHANCEMENT_MAP.getOrDefault(chosen.id(), chosen.id());
            EnhancementSpec spec = enhancementMap.get(resolvedId);
            int prevStacks = enhs.getOrDefault(resolvedId, 0);
            if (spec != null && prevStacks < spec.maxStacks()) {
                if ("tam_lien".equals(resolvedId)) {
                    enhs.remove("nhan_doi");
                }
                enhs.put(resolvedId, prevStacks + 1);
                switch (resolvedId) {
                    case "cuong_luc" -> powerMult = round4(powerMult * 1.25);
                    case "tu_luc" -> {
                        powerMult = round4(powerMult * 1.8);
                        rateMult = round4(rateMult / 0.65);
                    }
                    case "cuong_kich" -> {
                        powerMult = round4(powerMult * 0.8);
                        rateMult = round4(rateMult / 1.65);
                    }
                    case "lien_xa" -> rateMult = round4(rateMult / 1.3);
                    case "tam_xa" -> shotRange = Math.min(780, (int) Math.round(shotRange * 1.35));
                    default -> {}
                }
            }
        }

        List<String> applied = new ArrayList<>(next.appliedOfferIds());
        applied.add(offerId);

        return new RunBuildDto(techs, enhs, powerMult, rateMult, moveMult, kiGainMult, pierce, homing, shotRange, hp, maxHp, applied);
    }

    private static double round4(double v) {
        return Math.round(v * 10000.0) / 10000.0;
    }

    private String computeHash(ObjectMapper objectMapper) {
        try {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("catalogVersion", CATALOG_VERSION);
            payload.put("chapters", chapters);
            payload.put("techniques", techniques);
            payload.put("enhancements", enhancements);
            payload.put("ultimates", ultimates);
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
        ChapterSpec ch1 = new ChapterSpec(
                "ch1_dojo", 1, "Sân Võ Đường", "Chương 1 • Khởi đầu bước nhảy Tolo", 1,
                360, 0, -1240, 180, -1240,
                List.of(
                        new PlatformSpec("ch1_p0", 0, 0, 360, 24, "floor", 0),
                        new PlatformSpec("ch1_p1", 185, -115, 135, 18, "one_way", 5),
                        new PlatformSpec("ch1_p2", 35, -240, 135, 18, "one_way", 5),
                        new PlatformSpec("ch1_p3", 180, -375, 130, 18, "one_way", 8),
                        new PlatformSpec("ch1_p4", 40, -515, 125, 18, "one_way", 8),
                        new PlatformSpec("ch1_p5", 190, -660, 125, 18, "one_way", 10),
                        new PlatformSpec("ch1_p6", 45, -805, 120, 18, "one_way", 10),
                        new PlatformSpec("ch1_p7", 185, -955, 120, 18, "one_way", 12),
                        new PlatformSpec("ch1_p8", 45, -1100, 125, 18, "one_way", 12),
                        new PlatformSpec("ch1_p9", 80, -1240, 200, 22, "checkpoint", 20)
                ),
                List.of(
                        new SealSpec("ch1_seal_1", "ch1_p2", 102, -258, true),
                        new SealSpec("ch1_seal_2", "ch1_p5", 252, -678, true),
                        new SealSpec("ch1_seal_3", "ch1_p8", 107, -1118, false)
                ),
                new BossSpec(
                        "vo_su_ho_phap", "Võ Sư Hộ Pháp", "Người gác cổng Sân Võ Đường",
                        540, 31, 180, 157, 38, 1.2, 0.9, 3.0, 2.35, 14, 68, 10, 150, 3, 5, 0.5, 1.2, 0.65,
                        List.of(0.72, 0.36),
                        List.of(new RockSpec(82, 270, 22), new RockSpec(278, 330, 22)),
                        "#e8a849"
                ),
                60, 120
        );

        ChapterSpec ch2 = new ChapterSpec(
                "ch2_bamboo", 2, "Rừng Tre", "Chương 2 • Thử thách thân pháp giữa rừng trúc", 1,
                360, 0, -1720, 180, -1720,
                List.of(
                        new PlatformSpec("ch2_p0", 0, 0, 360, 24, "floor", 0),
                        new PlatformSpec("ch2_p1", 30, -120, 125, 18, "one_way", 6),
                        new PlatformSpec("ch2_p2", 200, -255, 120, 18, "one_way", 6),
                        new PlatformSpec("ch2_p3", 40, -400, 115, 18, "one_way", 8),
                        new PlatformSpec("ch2_p4", 195, -555, 115, 18, "one_way", 8),
                        new PlatformSpec("ch2_p5", 35, -715, 110, 18, "one_way", 10),
                        new PlatformSpec("ch2_p6", 205, -875, 110, 18, "one_way", 10),
                        new PlatformSpec("ch2_p7", 50, -1045, 105, 18, "one_way", 12),
                        new PlatformSpec("ch2_p8", 195, -1210, 105, 18, "one_way", 12),
                        new PlatformSpec("ch2_p9", 40, -1385, 110, 18, "one_way", 14),
                        new PlatformSpec("ch2_p10", 195, -1555, 110, 18, "one_way", 14),
                        new PlatformSpec("ch2_p11", 85, -1720, 190, 22, "checkpoint", 25)
                ),
                List.of(
                        new SealSpec("ch2_seal_1", "ch2_p3", 97, -418, true),
                        new SealSpec("ch2_seal_2", "ch2_p6", 260, -893, true),
                        new SealSpec("ch2_seal_3", "ch2_p9", 95, -1403, false)
                ),
                new BossSpec(
                        "ho_ve_truc_lam", "Hộ Vệ Trúc Lâm", "Ảnh vệ rừng tre sâu thẳm",
                        640, 31, 180, 157, 46, 1.1, 0.8, 2.8, 2.2, 16, 72, 11, 168, 5, 7, 0.5, 1.05, 0.55,
                        List.of(0.72, 0.36),
                        List.of(new RockSpec(78, 255, 22), new RockSpec(282, 255, 22), new RockSpec(180, 345, 20)),
                        "#67d996"
                ),
                85, 170
        );

        ChapterSpec ch3 = new ChapterSpec(
                "ch3_cliff", 3, "Vách Núi", "Chương 3 • Đỉnh Thạch Vương hiểm trở", 1,
                360, 0, -2260, 180, -2260,
                List.of(
                        new PlatformSpec("ch3_p0", 0, 0, 360, 24, "floor", 0),
                        new PlatformSpec("ch3_p1", 195, -130, 115, 18, "one_way", 8),
                        new PlatformSpec("ch3_p2", 35, -275, 110, 18, "one_way", 8),
                        new PlatformSpec("ch3_p3", 200, -435, 105, 18, "one_way", 10),
                        new PlatformSpec("ch3_p4", 40, -600, 105, 18, "one_way", 10),
                        new PlatformSpec("ch3_p5", 205, -775, 100, 18, "one_way", 12),
                        new PlatformSpec("ch3_p6", 45, -955, 100, 18, "one_way", 12),
                        new PlatformSpec("ch3_p7", 205, -1140, 95, 18, "one_way", 14),
                        new PlatformSpec("ch3_p8", 45, -1325, 95, 18, "one_way", 14),
                        new PlatformSpec("ch3_p9", 200, -1515, 95, 18, "one_way", 16),
                        new PlatformSpec("ch3_p10", 50, -1705, 95, 18, "one_way", 16),
                        new PlatformSpec("ch3_p11", 200, -1895, 100, 18, "one_way", 18),
                        new PlatformSpec("ch3_p12", 55, -2080, 105, 18, "one_way", 18),
                        new PlatformSpec("ch3_p13", 90, -2260, 180, 22, "checkpoint", 30)
                ),
                List.of(
                        new SealSpec("ch3_seal_1", "ch3_p3", 252, -453, true),
                        new SealSpec("ch3_seal_2", "ch3_p6", 95, -973, true),
                        new SealSpec("ch3_seal_3", "ch3_p9", 247, -1533, false),
                        new SealSpec("ch3_seal_4", "ch3_p12", 107, -2098, false)
                ),
                new BossSpec(
                        "thach_vuong", "Thạch Vương", "Chúa tể Vách Núi Cổ",
                        720, 31, 180, 157, 50, 1.05, 0.75, 2.8, 2.1, 17, 76, 12, 180, 5, 9, 0.5, 0.95, 0.5,
                        List.of(0.72, 0.36),
                        List.of(new RockSpec(77, 260, 23), new RockSpec(283, 329, 23)),
                        "#ff8e6e"
                ),
                120, 240
        );

        return List.of(ch1, ch2, ch3);
    }

    private List<TechniqueSpec> buildTechniques() {
        return List.of(
                new TechniqueSpec("tolo", "Kẹp Tolo", "Kẹp Tolo", "bolt", true, 0, 175, 0, 175, 25, 0.75, 0.3, 0, 1.33, 9, "#a9e3c0", "2 bolt nội lực liên tiếp tầm gần (2.5 DMG tổng)."),
                new TechniqueSpec("bande", "Đá Bande", "Bande", "boomerang_arc", false, 0, 285, 0, 285, 18, 0.8, 0.3, 0, 1.25, 10, "#98dcfb", "Boomerang vòng cung, tối đa 1 hit mỗi lượt cast."),
                new TechniqueSpec("side", "Yop Chagi", "Yop Chagi", "bolt_break", false, 0, 390, 0, 390, 20, 0.65, 0.3, 0, 1.54, 12, "#7dd3fc", "Bolt nội lực đẩy lùi và phá thế Boss tầm xa."),
                new TechniqueSpec("slide", "Lướt Tolo", "Lướt Tolo", "bolt", false, 0, 390, 0, 390, 15, 1.0, 0.25, 0, 1.0, 8, "#ffd082", "Bolt nhỏ tốc độ cao tầm xa, hồi chiêu nhanh."),
                new TechniqueSpec("glide_axe", "Lướt chẻ", "Lướt chẻ", "meteor", false, 0, 390, 0, 390, 20, 0.8, 0.3, 0, 1.25, 11, "#fca5a5", "Meteor nội lực giáng nhanh xuống vị trí đánh dấu."),
                new TechniqueSpec("heel_hook", "Móc gót", "Móc gót", "ricochet", false, 0, 310, 0, 310, 12, 1.0, 0.3, 0, 1.0, 9, "#c4b5fd", "Nội lực phản xạ tường 1 lần."),
                new TechniqueSpec("spin", "Móc gót xoay", "Móc gót xoay", "return", false, 0, 390, 0, 390, 15, 0.7, 0.35, 0, 1.43, 12, "#e7b2ff", "Boomerang lưỡi nội lực, đi và về mỗi lượt 1 hit."),
                new TechniqueSpec("axe_kick", "Đá chẻ", "Đá chẻ", "bomb", false, 0, 285, 0, 285, 25, 0.65, 0.35, 0, 1.54, 14, "#fdba74", "Bomb nội lực tại vị trí đánh dấu, nổ sau 600ms."),
                new TechniqueSpec("combo", "Đá liên hoàn", "Liên hoàn", "lightning", false, 0, 310, 0, 310, 14, 1.0, 0.25, 0, 1.0, 10, "#fde047", "Sét nội lực đánh trực tiếp Boss trong trận đơn.")
        );
    }

    private List<EnhancementSpec> buildEnhancements() {
        return List.of(
                new EnhancementSpec("than_toc", "Thần tốc", "Tốc độ đạn ×1.5", "projectile", 2),
                new EnhancementSpec("khong_lo", "Khổng lồ", "Kích thước ×1.8, tốc độ ×0.55, DMG ×1.3", "projectile", 1),
                new EnhancementSpec("tinh_gon", "Tinh gọn", "Kích thước ×0.6, tốc độ ×1.7, DMG ×0.9", "projectile", 1),
                new EnhancementSpec("cu_dai", "Cự đại", "Kích thước ×2.2, tốc độ ×0.5, DMG ×1.5, tốc độ đánh ×0.85", "projectile", 1),
                new EnhancementSpec("tam_xa", "Tầm xa", "Tầm đánh ×1.35", "stat", 2),
                new EnhancementSpec("nhan_doi", "Nhân đôi", "Số hiệu ứng ×2, DMG/hiệu ứng ×0.7", "multishot", 1),
                new EnhancementSpec("tam_lien", "Tam liên", "Số hiệu ứng ×3, DMG/hiệu ứng ×0.55 (thay Nhân đôi)", "multishot", 1),
                new EnhancementSpec("lien_xa", "Liên xạ", "Tốc độ đánh ×1.3", "stat", 2),
                new EnhancementSpec("cuong_kich", "Cuồng kích", "Tốc độ đánh ×1.65, DMG ×0.8", "stat", 1),
                new EnhancementSpec("tu_luc", "Tụ lực", "DMG ×1.8, tốc độ đánh ×0.65", "stat", 1),
                new EnhancementSpec("cuong_luc", "Cường lực", "DMG ×1.25", "stat", 3),
                new EnhancementSpec("bao_luc", "Bạo lực", "Tỉ lệ chí mạng +15%", "stat", 2),
                new EnhancementSpec("trong_kich", "Trọng kích", "Sát thương chí mạng +50%", "stat", 2),
                new EnhancementSpec("pha_the", "Phá thế", "DMG lên Boss ×1.25", "stat", 2),
                new EnhancementSpec("khuech_dai", "Khuếch đại", "Bán kính AoE ×1.4 (chỉ Lướt chẻ / Đá chẻ)", "aoe", 2),
                new EnhancementSpec("du_luc", "Dư lực", "Số lần nảy +1 (chỉ Móc gót)", "ricochet", 2),
                new EnhancementSpec("chan_luc", "Chấn lực", "Lực đẩy/phá thế ×1.6 (chỉ Yop Chagi)", "knockback", 2),
                new EnhancementSpec("tuc_phat", "Tức phát", "Độ trễ ×0.65 (chỉ đòn có độ trễ)", "delay", 2)
        );
    }

    private List<UltimateSpec> buildUltimates() {
        return List.of(
                new UltimateSpec("cuon360", "Cuốn 360", "Tuyệt kỹ xoay người 360° tung cước Tolo tối thượng, gây 650% sát thương Tolo cơ sở (156 × Cường Lực). Không bị đá chặn.", true, "Mặc định sở hữu cho mọi võ sinh", 100, 22, 100, false, "tolo_650", 6.5, "/game/v7/cuon360.mp4", 2300),
                new UltimateSpec("lien_hoan_cuoc", "Tam Liên Hoàn Cước", "Ba đòn cước liên tiếp xuyên phòng ngự ở cự ly cận chiến (18–85px), hiệu quả cao khi Boss đang sơ hở.", false, "Hoàn thành Chương 1 và đạt 100% bài kiểm tra kiến thức đai Vàng", 100, 18, 85, true, "special_combo", 6.0, "/game/v7/cuon360.mp4", 2300),
                new UltimateSpec("chan_khong_pha", "Chấn Không Phá", "Sóng nội lực tầm trung-xa (70–190px) phá thế ra đòn của Boss, yêu cầu đường ngắm thông thoáng.", false, "Đánh bại Hộ Vệ Trúc Lâm và được HLV xác nhận kỹ thuật Đạp Ngang", 100, 70, 190, true, "shockwave", 5.5, "/game/v7/cuon360.mp4", 2300)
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
