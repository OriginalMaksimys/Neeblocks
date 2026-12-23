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
uniform vec2 CameraPhase;
uniform float CameraPhaseY;
uniform vec4 PlantGroup0;
uniform vec4 PlantGroup1;
uniform vec4 PlantGroup2;
uniform vec4 PlantGroup3;
uniform vec4 PlantGroup4;
uniform vec4 PlantGroup5;
uniform vec4 PlantGroup6;
uniform vec4 PlantGroup7;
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
uniform vec4 PlantRect12;
uniform vec4 PlantRect13;
uniform vec4 PlantRect14;
uniform vec4 PlantRect15;
uniform vec4 PlantRect16;
uniform vec4 PlantRect17;
uniform vec4 PlantRect18;
uniform vec4 PlantRect19;
uniform vec4 PlantRect20;
uniform vec4 PlantRect21;
uniform vec4 PlantRect22;
uniform vec4 PlantRect23;
uniform vec4 PlantRect24;
uniform vec4 PlantRect25;
uniform vec4 PlantRect26;
uniform vec4 PlantRect27;
uniform vec4 PlantRect28;
uniform vec4 PlantRect29;
uniform vec4 PlantRect30;
uniform vec4 PlantRect31;
uniform vec4 PlantRect32;
uniform vec4 PlantRect33;
uniform vec4 PlantRect34;
uniform vec4 PlantRect35;
uniform vec4 PlantRect36;
uniform vec4 PlantRect37;
uniform vec4 PlantRect38;
uniform vec4 PlantRect39;
uniform vec4 PlantRect40;
uniform vec4 PlantRect41;
uniform vec4 PlantRect42;
uniform vec4 PlantRect43;
uniform vec4 PlantRect44;
uniform vec4 PlantRect45;
uniform vec4 PlantRect46;
uniform vec4 PlantRect47;
uniform vec4 PlantRect48;
uniform vec4 PlantRect49;
uniform vec4 PlantRect50;
uniform vec4 PlantRect51;
uniform vec4 PlantRect52;
uniform vec4 PlantRect53;
uniform vec4 PlantRect54;
uniform vec4 PlantRect55;
uniform vec4 PlantRect56;
uniform vec4 PlantRect57;
uniform vec4 PlantRect58;
uniform vec4 PlantRect59;
uniform vec4 PlantRect60;
uniform vec4 PlantRect61;
uniform vec4 PlantRect62;
uniform vec4 PlantRect63;
uniform vec4 PlantRect64;
uniform vec4 PlantRect65;
uniform vec4 PlantRect66;
uniform vec4 PlantRect67;
uniform vec4 PlantRect68;
uniform vec4 PlantRect69;
uniform vec4 PlantRect70;
uniform vec4 PlantRect71;
uniform vec4 PlantRect72;
uniform vec4 PlantRect73;
uniform vec4 PlantRect74;
uniform vec4 PlantRect75;
uniform vec4 PlantRect76;
uniform vec4 PlantRect77;
uniform vec4 PlantRect78;
uniform vec4 PlantRect79;
uniform vec4 PlantRect80;
uniform vec4 PlantRect81;
uniform vec4 PlantRect82;
uniform vec4 PlantRect83;
uniform vec4 PlantRect84;
uniform vec4 PlantRect85;
uniform vec4 PlantRect86;
uniform vec4 PlantRect87;
uniform vec4 PlantRect88;
uniform vec4 PlantRect89;
uniform vec4 PlantRect90;
uniform vec4 PlantRect91;
uniform vec4 PlantRect92;
uniform vec4 PlantRect93;
uniform vec4 PlantRect94;
uniform vec4 PlantRect95;
uniform vec4 PlantRect96;
uniform vec4 PlantRect97;
uniform vec4 PlantRect98;
uniform vec4 PlantRect99;
uniform vec4 PlantRect100;
uniform vec4 PlantRect101;
uniform vec4 PlantRect102;
uniform vec4 PlantRect103;
uniform vec4 PlantRect104;
uniform vec4 PlantRect105;
uniform vec4 PlantRect106;
uniform vec4 PlantRect107;
uniform vec4 PlantRect108;
uniform vec4 PlantRect109;
uniform vec4 PlantRect110;
uniform vec4 PlantRect111;
uniform vec4 PlantRect112;
uniform vec4 PlantRect113;
uniform vec4 PlantRect114;
uniform vec4 PlantRect115;
uniform vec4 PlantRect116;
uniform vec4 PlantRect117;
uniform vec4 PlantRect118;
uniform vec4 PlantRect119;
uniform vec4 PlantRect120;
uniform vec4 PlantRect121;
uniform vec4 PlantRect122;
uniform vec4 PlantRect123;
uniform vec4 PlantRect124;
uniform vec4 PlantRect125;
uniform vec4 PlantRect126;
uniform vec4 PlantRect127;
uniform vec4 PlantRect128;
uniform vec4 PlantRect129;
uniform vec4 PlantRect130;
uniform vec4 PlantRect131;
uniform vec4 PlantRect132;
uniform vec4 PlantRect133;
uniform vec4 PlantRect134;
uniform vec4 PlantRect135;
uniform vec4 PlantRect136;
uniform vec4 PlantRect137;
uniform vec4 PlantRect138;
uniform vec4 PlantRect139;
uniform vec4 PlantRect140;
uniform vec4 PlantRect141;
uniform vec4 PlantRect142;
uniform vec4 PlantRect143;

out float vertexDistance;
out vec4 vertexColor;
out vec2 texCoord0;
out float snowAmount;
out vec3 snowLight;

bool insideSprite(vec2 uv, vec4 bounds) {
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
        h = spriteProfile(uv, PlantRect3); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect4); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect5); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect6); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect7); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect8); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect9); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect10); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect11); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect12); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect13); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect14); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect15); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect16); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect17); if (h.x >= 0.0) return h;
    }
    if (insideSprite(uv, PlantGroup1)) {
        h = spriteProfile(uv, PlantRect18); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect19); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect20); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect21); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect22); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect23); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect24); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect25); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect26); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect27); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect28); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect29); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect30); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect31); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect32); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect33); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect34); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect35); if (h.x >= 0.0) return h;
    }
    if (insideSprite(uv, PlantGroup2)) {
        h = spriteProfile(uv, PlantRect36); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect37); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect38); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect39); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect40); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect41); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect42); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect43); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect44); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect45); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect46); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect47); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect48); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect49); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect50); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect51); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect52); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect53); if (h.x >= 0.0) return h;
    }
    if (insideSprite(uv, PlantGroup3)) {
        h = spriteProfile(uv, PlantRect54); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect55); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect56); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect57); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect58); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect59); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect60); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect61); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect62); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect63); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect64); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect65); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect66); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect67); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect68); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect69); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect70); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect71); if (h.x >= 0.0) return h;
    }
    if (insideSprite(uv, PlantGroup4)) {
        h = spriteProfile(uv, PlantRect72); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect73); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect74); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect75); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect76); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect77); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect78); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect79); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect80); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect81); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect82); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect83); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect84); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect85); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect86); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect87); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect88); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect89); if (h.x >= 0.0) return h;
    }
    if (insideSprite(uv, PlantGroup5)) {
        h = spriteProfile(uv, PlantRect90); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect91); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect92); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect93); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect94); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect95); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect96); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect97); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect98); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect99); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect100); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect101); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect102); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect103); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect104); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect105); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect106); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect107); if (h.x >= 0.0) return h;
    }
    if (insideSprite(uv, PlantGroup6)) {
        h = spriteProfile(uv, PlantRect108); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect109); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect110); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect111); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect112); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect113); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect114); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect115); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect116); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect117); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect118); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect119); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect120); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect121); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect122); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect123); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect124); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect125); if (h.x >= 0.0) return h;
    }
    if (insideSprite(uv, PlantGroup7)) {
        h = spriteProfile(uv, PlantRect126); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect127); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect128); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect129); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect130); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect131); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect132); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect133); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect134); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect135); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect136); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect137); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect138); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect139); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect140); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect141); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect142); if (h.x >= 0.0) return h;
        h = spriteProfile(uv, PlantRect143); if (h.x >= 0.0) return h;
    }
    return vec2(-1.0, 0.0);
}

#moj_import <neeblocks:waving_leaves.glsl>
#moj_import <neeblocks:snow_frost.glsl>

vec2 plantWind(vec3 p, vec2 profile, float phase) {
    float mode = profile.x;
    if (mode == 12.0) return leafWind(p);
    float h = smoothstep(0.10, 0.90, profile.y);
    vec2 world = p.xz + CameraPhase;
    vec2 wind = vec2(sin(world.x + phase), cos(world.y + phase));
    // Long stems and vines share one displacement field at matching world-space vertices.
    if (mode == 5.0 || mode == 6.0) {
        float y = p.y + CameraPhaseY;
        vec2 chainWind = vec2(sin(world.x + phase + y), cos(world.y + phase + y));
        return chainWind * (mode == 6.0 ? 0.014 : 0.038);
    }
    float localY = fract(Position.y); // section origins are integral, even in negative chunks
    // Spore blossom petals hang from the ceiling. Weight by distance
    // from the attachment, not sprite V (the four petals rotate their UVs).
    if (mode == 13.0) return wind * (0.038 * smoothstep(0.025, 0.40, 1.0 - localY));
    if (mode == 1.0) h *= 0.5;
    else if (mode == 2.0 || mode == 4.0) h = 0.5 + h * 0.5;
    else if (mode == 3.0) h = 1.0 - h;
    else if (mode == 7.0) h = smoothstep(0.0, 0.75, localY) * 0.55;
    else if (mode == 8.0) h = smoothstep(0.0, 0.185, localY) * 0.42;
    else if (mode == 9.0) h = smoothstep(0.0, 1.0, profile.y);
    else if (mode == 10.0) h = 1.0;
    else if (mode == 11.0) h = 0.5 + localY * 0.5;
    return wind * (0.065 * h);
}

void main() {
    vec3 p = Position + ChunkOffset;
    vec2 profile = plantProfile(UV0);
    if (profile.x >= 0.0) {
        float phase = fract(GameTime * 400.0) * 6.28318530718;
        p.xz += plantWind(p, profile, phase) * azaleaWindMask(Normal);
    }
    gl_Position = ProjMat * ModelViewMat * vec4(p, 1.0);
    vertexDistance = fog_distance(p, FogShape);
    vec4 light = minecraft_sample_lightmap(Sampler2, UV2);
    vertexColor = Color * light;
    snowAmount = frostAmount(Normal, SnowFrost);
    snowLight = light.rgb * clamp(Normal.z, 0.0, 1.0);
    texCoord0 = UV0;
}
