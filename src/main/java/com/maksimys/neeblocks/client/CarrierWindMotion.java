package com.maksimys.neeblocks.client;

/** The native Sodium terrain wind profiles, evaluated on carrier-local vertices.
 * All phases share the terrain clock and are evaluated once per carrier frame. */
final class CarrierWindMotion {
    private static final double TAU = Math.PI * 2.0;
    private CarrierWindMotion() {}

    record Phases(double plant, double leaf, double water, double lava) {
        static Phases at(long millis) {
            double t = Math.floorMod(millis, 60_000L) / 60_000.0 * TAU;
            return new Phases(t * 20 % TAU, t * 32 % TAU, t * 48 % TAU, t * 24 % TAU);
        }
    }

    private static float smooth(float low, float high, float value) {
        float t = Math.max(0.0F, Math.min(1.0F, (value-low)/(high-low)));
        return t*t*(3.0F-2.0F*t);
    }

    private static float fract(float value) {
        return value - (float)Math.floor(value);
    }

    static double plantAngle(int mode, double worldY, Phases phase) {
        if (mode == 12) return phase.leaf() + worldY;
        if (mode == 5 || mode == 6) return phase.plant() + worldY;
        return phase.plant();
    }

    static float plantAmplitude(int mode, float textureHeight, float localY) {
        if (mode == 12) return 0.03125F;
        if (mode == 5) return 0.038F;
        if (mode == 6) return 0.014F;
        // Baked carrier vertices are already block-local. In particular a
        // vertex at y=1 is the ceiling attachment, not y=0 after fract().
        float y = Math.max(0.0F, Math.min(1.0F, localY));
        if (mode == 13) return 0.038F * smooth(0.025F, 0.40F, 1.0F-y);
        float h = smooth(0.10F, 0.90F, textureHeight);
        switch (mode) {
            case 1 -> h *= 0.5F;
            case 2, 4 -> h = 0.5F + h * 0.5F;
            case 3 -> h = 1.0F - h;
            case 7 -> h = smooth(0.0F, 0.75F, y) * 0.55F;
            case 8 -> h = smooth(0.0F, 0.185F, y) * 0.42F;
            case 9 -> h = smooth(0.0F, 1.0F, textureHeight);
            case 10 -> h = 1.0F;
            case 11 -> h = 0.5F + y * 0.5F;
            case 0 -> { }
            default -> { return 0.0F; }
        }
        return 0.065F * h;
    }

    static float fluidOffset(boolean water, float localY, double worldX, double worldZ, Phases phases) {
        float y = fract(localY);
        float clearance = Math.min(y, 1.0F-y);
        float envelope = smooth(0.002F, 0.12F, clearance);
        double theta = water ? phases.water() : phases.lava();
        float wave = (float)((Math.sin(worldX+theta)-Math.cos(worldZ+theta))
                * (water ? 0.0234375 : 0.015625));
        float limit = clearance * 0.85F;
        return Math.max(-limit, Math.min(limit, wave*envelope));
    }
}
