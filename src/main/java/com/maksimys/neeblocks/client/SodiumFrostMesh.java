package com.maksimys.neeblocks.client;

/** Mesh-worker-local metadata; both 20-bit position encoders leave bits 30 and 31 unused. */
public final class SodiumFrostMesh {
    private static final ThreadLocal<Integer> CODE = new ThreadLocal<>();
    // Separate from the four position frost bits: the native chunk material byte
    // uses bits 0..2 for mipmaps/alpha cutoff; bits 6..7 are unused in Sodium
    // 0.8.12 and the matching Veil compact encoder.
    private static final ThreadLocal<Integer> WIND = ThreadLocal.withInitial(() -> 0);
    private static final ThreadLocal<Boolean> AZALEA = new ThreadLocal<>();
    private SodiumFrostMesh() {}
    public static int get() { Integer c=CODE.get(); return c==null?0:c; }
    public static void set(int code) { if (code == 0) CODE.remove(); else CODE.set(code); }
    public static void wind(int mode) { WIND.set(mode); }
    public static int windMaterial(int packed) {
        int mode = WIND.get();
        // The material byte is at bits 16..23 of packLightAndData.
        // Leave light, section index, all other material bits and geometry intact.
        return mode == 0 ? packed : (packed & ~0x00C00000) | ((mode & 3) << 22);
    }
    public static void azalea(boolean keep) { if (keep) AZALEA.set(Boolean.TRUE); else AZALEA.remove(); }
    public static boolean keepAzaleaFaces() { return Boolean.TRUE.equals(AZALEA.get()); }
    public static float insetAzalea(float position) {
        return keepAzaleaFaces() ? 0.00125F + position * 0.9975F : position;
    }
    // Replace, rather than OR, the two reserved bits: a dry/unmarked quad
    // must not inherit frost metadata from a previous write.
    public static int high(int packed) { Integer c=CODE.get(); return (packed & 0x3FFFFFFF) | ((c==null?0:c & 3) << 30); }
    public static int low(int packed) { Integer c=CODE.get(); return (packed & 0x3FFFFFFF) | ((c==null?0:(c >>> 2) & 3) << 30); }
}
