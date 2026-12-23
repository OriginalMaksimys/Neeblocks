// Shared lava displacement; inputs are declared by the terrain vertex shader.
float lavaWave(vec3 p) {
    // GameTime wraps every 24000 ticks. An integer number of cycles makes the wrap seamless.
    float phase = fract(GameTime * 477.0) * 6.28318530718;
    vec2 worldPhase = p.xz + CameraPhase;
    float wave = (sin(worldPhase.x + phase) - cos(worldPhase.y + phase)) * 0.015625;

    // Section origins are integer multiples of 16. Position.y therefore retains the
    // block-local fractional height even at very large world coordinates.
    // Keep the bottom of the fluid and almost-full vertical columns anchored.
    float h = fract(Position.y);
    float clearance = min(h, 1.0 - h);
    float envelope = smoothstep(0.002, 0.12, clearance);
    float limit = clearance * 0.85;
    return clamp(wave * envelope, -limit, limit);
}
