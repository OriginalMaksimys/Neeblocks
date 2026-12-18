// Chunk marker stored in the unused terrain normal attribute. Its length is impossible for a unit normal.
bool terrainMarker(vec3 marker) {
    return abs(marker.x) >= 0.93 && abs(marker.y) >= 0.49;
}
float frostAmount(vec3 marker, float weather) {
    if (!terrainMarker(marker)) return 0.0;
    float strength = clamp((abs(marker.y) - 0.5) * 2.0, 0.0, 1.0);
    const float WEATHER_FROST_MAX = 0.45;
    const float SNOW_COVER_FROST = 0.55;
    return strength * (marker.y > 0.0 ? SNOW_COVER_FROST : clamp(weather, 0.0, 1.0) * WEATHER_FROST_MAX);
}
// x = 1: unrestricted; -1: block X; +0.95: block Z; -0.95: block both.
vec2 azaleaWindMask(vec3 marker) {
    if (!terrainMarker(marker)) return vec2(1.0);
    return vec2(marker.x < 0.0 ? 0.0 : 1.0, abs(marker.x) < 0.98 ? 0.0 : 1.0);
}
