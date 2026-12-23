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
uniform vec4 LavaStillUV;
uniform vec4 LavaFlowUV;
uniform vec2 CameraPhase;

out float vertexDistance;
out vec4 vertexColor;
out vec2 texCoord0;

bool insideSprite(vec2 uv, vec4 bounds) {
    // Fluid side faces may use the exact edge of their sprite, so include its boundaries.
    return all(greaterThanEqual(uv, bounds.xy)) && all(lessThanEqual(uv, bounds.zw));
}

#moj_import <neeblocks:waving_lava.glsl>

void main() {
    vec3 p = Position + ChunkOffset;
    if (insideSprite(UV0, LavaStillUV) || insideSprite(UV0, LavaFlowUV)) {
        p.y += lavaWave(p);
    }
    gl_Position = ProjMat * ModelViewMat * vec4(p, 1.0);
    vertexDistance = fog_distance(p, FogShape);
    vertexColor = Color * minecraft_sample_lightmap(Sampler2, UV2);
    texCoord0 = UV0;
}
