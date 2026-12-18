#version 150

#moj_import <fog.glsl>
#moj_import <neeblocks:snow_frost_color.glsl>

uniform sampler2D Sampler0;

uniform vec4 ColorModulator;
uniform float FogStart;
uniform float FogEnd;
uniform vec4 FogColor;

in float vertexDistance;
in vec4 vertexColor;
in vec2 texCoord0;
in float snowAmount;
in vec3 snowLight;

out vec4 fragColor;

void main() {
    vec4 texel = texture(Sampler0, texCoord0);
    vec4 color = texel * vertexColor * ColorModulator;
    if (snowAmount > 0.0) {
        color.rgb = mix(color.rgb, frostedColor(texel.rgb, snowLight) * ColorModulator.rgb, snowAmount);
    }
    if (color.a < 0.5) {
        discard;
    }
    fragColor = linear_fog(color, vertexDistance, FogStart, FogEnd, FogColor);
}
