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
uniform vec4 WaterStillUV;
uniform vec4 WaterFlowUV;
uniform vec4 WaterOverlayUV;
uniform vec2 CameraPhase;

out float vertexDistance;
out vec4 vertexColor;
out vec2 texCoord0;

bool insideSprite(vec2 uv, vec4 bounds) {
    // Fluid side faces may use the exact edge of their sprite, so include its boundaries.
    return all(greaterThanEqual(uv, bounds.xy)) && all(lessThanEqual(uv, bounds.zw));
}

void main() {
    vec3 p = Position + ChunkOffset;
    if (insideSprite(UV0, WaterStillUV) || insideSprite(UV0, WaterFlowUV) || insideSprite(UV0, WaterOverlayUV)) {
        // GameTime wraps every 24000 ticks. An integer number of cycles makes the wrap seamless.
        float phase = fract(GameTime * 955.0) * 6.28318530718;
        vec2 worldPhase = p.xz + CameraPhase;
        float wave = (sin(worldPhase.x + phase) - cos(worldPhase.y + phase)) * 0.0234375;

        // Section origins are integer multiples of 16. Position.y therefore retains the
        // block-local fractional height even at very large world coordinates.
        // Keep the bottom of the fluid and almost-full vertical columns anchored.
        float h = fract(Position.y);
        float clearance = min(h, 1.0 - h);
        float envelope = smoothstep(0.002, 0.12, clearance);
        float limit = clearance * 0.85;
        p.y += clamp(wave * envelope, -limit, limit);
    }
    gl_Position = ProjMat * ModelViewMat * vec4(p, 1.0);
    vertexDistance = fog_distance(p, FogShape);
    vertexColor = Color * minecraft_sample_lightmap(Sampler2, UV2);
    texCoord0 = UV0;
}
