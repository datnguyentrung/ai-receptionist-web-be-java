package com.dat.ai_receptionist_web.service.Game;

public final class GameAccountProgression {
    public static final int LEVEL_CAP = 50;

    private GameAccountProgression() {
    }

    public static int xpRequiredForNextLevel(int level) {
        return level >= LEVEL_CAP ? 0 : 100 + 25 * (Math.max(1, level) - 1);
    }

    public static int levelForTotalXp(int totalXp) {
        int remaining = Math.max(0, totalXp);
        int level = 1;
        while (level < LEVEL_CAP) {
            int req = xpRequiredForNextLevel(level);
            if (remaining < req) {
                break;
            }
            remaining -= req;
            level++;
        }
        return level;
    }
}
