package com.maksimys.neeblocks.snow;

/** Stateless, seed-dependent coherent noise. No mutable RNG or chunk-local coordinates. */
public final class SnowDriftNoise {
    private static final long COVERAGE_SALT = 0x5C0F2A7B193DE641L;
    private static final long PILE_SALT = 0xB87C619D42E503AFL;
    private static final long DETAIL_SALT = 0x29F3D0C6A5817B4EL;

    private SnowDriftNoise() {}

    /** strength represents the first Bedrock climate value in units of 0.125. */
    public static boolean covered(long seed, int x, int z, int strength) {
        if (strength <= 0) return true;
        double coverage = 0.80 * noise(seed ^ COVERAGE_SALT, x, z, 9)
                + 0.20 * noise(seed ^ DETAIL_SALT, x, z, 3);
        return coverage >= 0.27;
    }

    /** One base layer plus correlated snow piles, independently of coverage. */
    public static int baseLayers(long seed, int x, int z, int strength) {
        if (strength <= 1) return 1;
        int scale = 12 + strength * 3;
        double pile = 0.85 * noise(seed ^ PILE_SALT, x, z, scale)
                + 0.15 * noise(seed ^ DETAIL_SALT ^ PILE_SALT, x, z, 5);
        int maxExtra = Math.min(7, 2 * (strength - 1));
        double amount = Math.max(0.0, Math.min(1.0, (pile - 0.43) / 0.43));
        return Math.min(8, 1 + (int) Math.round(maxExtra * amount));
    }

    private static double noise(long seed, int x, int z, int scale) {
        int gx = Math.floorDiv(x, scale);
        int gz = Math.floorDiv(z, scale);
        double tx = smooth(Math.floorMod(x, scale) / (double) scale);
        double tz = smooth(Math.floorMod(z, scale) / (double) scale);
        return lerp(lerp(sample(seed, gx, gz), sample(seed, gx + 1, gz), tx),
                lerp(sample(seed, gx, gz + 1), sample(seed, gx + 1, gz + 1), tx), tz);
    }

    private static double smooth(double t) { return t * t * (3.0 - 2.0 * t); }
    private static double lerp(double a, double b, double t) { return a + (b - a) * t; }

    private static double sample(long seed, int x, int z) {
        long n = seed ^ ((long) x * 0x9E3779B97F4A7C15L) ^ ((long) z * 0xD1B54A32D192ED03L);
        n = (n ^ (n >>> 30)) * 0xBF58476D1CE4E5B9L;
        n = (n ^ (n >>> 27)) * 0x94D049BB133111EBL;
        n ^= n >>> 31;
        return (n >>> 11) * 0x1.0p-53;
    }
}
