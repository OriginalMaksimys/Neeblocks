// Retain texture detail and vanilla light/AO; only replace the material tint.
vec3 frostedColor(vec3 textureColor, vec3 lightAndShade) {
    float detail = dot(textureColor, vec3(0.2126, 0.7152, 0.0722));
    return mix(vec3(0.66, 0.70, 0.74), vec3(0.98, 0.99, 1.0), detail) * lightAndShade;
}
