#version 150

#moj_import <light.glsl>
#moj_import <fog.glsl>

in vec3 Position;
in vec4 Color;
in vec2 UV0;
in ivec2 UV2;
in vec3 Normal;

uniform sampler2D Sampler2;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform vec3 ChunkOffset;
uniform int FogShape;
uniform float GameTime;
uniform float SnowFrost;
uniform vec4 LavaStillUV;
uniform vec4 LavaFlowUV;
uniform vec2 CameraPhase;
uniform float CameraPhaseY;

uniform vec4 PlantGroup0;
uniform vec4 PlantGroup1;
uniform vec4 PlantGroup2;
uniform vec4 PlantGroup3;
uniform vec4 PlantRect0;
uniform vec4 PlantRect1;
uniform vec4 PlantRect2;
uniform vec4 PlantRect3;
uniform vec4 PlantRect4;
uniform vec4 PlantRect5;
uniform vec4 PlantRect6;
uniform vec4 PlantRect7;
uniform vec4 PlantRect8;
uniform vec4 PlantRect9;
uniform vec4 PlantRect10;
uniform vec4 PlantRect11;


out float vertexDistance;
out vec4 vertexColor;
out vec2 texCoord0;
out float snowAmount;
out vec3 snowLight;

bool insideSprite(vec2 uv, vec4 bounds) {
    // Fluid side faces may use the exact edge of their sprite, so include its boundaries.
    return all(greaterThanEqual(uv, bounds.xy)) && all(lessThanEqual(uv, bounds.zw));
}

// Packed x = atlas U0 + integer profile. Invalid rectangles have negative U1.
vec2 spriteProfile(vec2 uv, vec4 packedRect) {
    if (packedRect.z < 0.0) return vec2(-1.0, 0.0);
    float mode = floor(packedRect.x);
    vec4 bounds = vec4(fract(packedRect.x), packedRect.yzw);
    if (!insideSprite(uv, bounds)) return vec2(-1.0, 0.0);
    float height = clamp((bounds.w - uv.y) / (bounds.w - bounds.y), 0.0, 1.0);
    return vec2(mode, height);
}
vec2 plantProfile(vec2 uv) {
    vec2 h;
    if (insideSprite(uv, PlantGroup0)) {
        h = spriteProfile(uv, PlantRect0); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect1); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect2); if (h.x >= 0.0) return h;
    }
    if (insideSprite(uv, PlantGroup1)) {
        h = spriteProfile(uv, PlantRect3); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect4); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect5); if (h.x >= 0.0) return h;
    }
    if (insideSprite(uv, PlantGroup2)) {
        h = spriteProfile(uv, PlantRect6); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect7); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect8); if (h.x >= 0.0) return h;
    }
    if (insideSprite(uv, PlantGroup3)) {
        h = spriteProfile(uv, PlantRect9); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect10); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect11); if (h.x >= 0.0) return h;
    }
    return vec2(-1.0, 0.0);
}

#moj_import <neeblocks:waving_lava.glsl>
#moj_import <neeblocks:waving_leaves.glsl>
#moj_import <neeblocks:snow_frost.glsl>

void main() {
    vec3 p = Position + ChunkOffset;
    if (insideSprite(UV0, LavaStillUV) || insideSprite(UV0, LavaFlowUV)) {
        p.y += lavaWave(p);
    }
    else if (plantProfile(UV0).x >= 0.0) {
        p.xz += leafWind(p);
    }
    gl_Position = ProjMat * ModelViewMat * vec4(p, 1.0);
    vertexDistance = fog_distance(p, FogShape);
    vec4 light = minecraft_sample_lightmap(Sampler2, UV2);
    vertexColor = Color * light;
    snowAmount = frostAmount(Normal, SnowFrost);
    snowLight = light.rgb * clamp(Normal.z, 0.0, 1.0);
    texCoord0 = UV0;
}
