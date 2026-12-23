// Stage 3.1 spatial wind field, with BlusteryDay's faster animation period.
// World-relative coordinates preserve the same deformation at shared vertices.
vec2 leafWind(vec3 p) {
    float phase = fract(GameTime * 637.0) * 6.28318530718;
    vec2 world = p.xz + CameraPhase;
    float y = p.y + CameraPhaseY;
    return vec2(sin(world.x + phase + y), cos(world.y + phase + y)) * 0.03125;
}
