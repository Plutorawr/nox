#version 330

uniform sampler2D NowSampler;

layout(std140) uniform NoxPicture {
    vec4 Tint;
    vec4 Grade; // saturation, contrast, brightness, part kept
};

out vec4 fragColor;

void main() {
    vec3 c = texelFetch(NowSampler, ivec2(gl_FragCoord.xy), 0).rgb;
    c = mix(vec3(dot(c, vec3(0.2126, 0.7152, 0.0722))), c, Grade.x);
    c = clamp((c - 0.5) * Grade.y + 0.5, 0.0, 1.0) * Grade.z;
    c = clamp(c, 0.0, 1.0);
    // Soft light: tints the middle tones and leaves black and white alone.
    vec3 soft = mix(c - (1.0 - 2.0 * Tint.rgb) * c * (1.0 - c), c + (2.0 * Tint.rgb - 1.0) * (sqrt(c) - c), step(0.5, Tint.rgb));
    fragColor = vec4(mix(c, soft, Tint.a), 1.0);
}
