package com.maksimys.neeblocks.client;

/** Client-local visual frost progress; independent of FPS and chunk rebuilds. */
final class SnowFrostProgress {
    // Full buildup: 25 seconds; full recovery: 15 seconds at 20 client ticks/s.
    private static final double ACCUMULATE_PER_TICK = 1.0 / (25 * 20);
    private static final double RECOVER_PER_TICK = 1.0 / (15 * 20);
    private Object level;
    private double amount;

    void update(Object currentLevel, float precipitation, boolean paused) {
        if (level != currentLevel) {
            level = currentLevel;
            amount = 0.0;
        }
        if (currentLevel == null || paused) return;
        double target = Math.max(0.0, Math.min(1.0, precipitation));
        if (amount < target) {
            amount = Math.min(target, amount + ACCUMULATE_PER_TICK);
        } else if (amount > target) {
            amount = Math.max(target, amount - RECOVER_PER_TICK);
        }
    }

    float amountFor(Object currentLevel) {
        return currentLevel != null && currentLevel == level ? (float) amount : 0.0F;
    }
}
