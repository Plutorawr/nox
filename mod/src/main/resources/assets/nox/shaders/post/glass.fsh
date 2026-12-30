#version 330

// The blur behind the menu, in four steps: a quarter-size copy, blurred across and then down, and back to full size.
uniform sampler2D NowSampler;

layout(std140) uniform NoxGlass {
    vec4 Glass; // strength of the blur in quarter-size pixels, how much of it is visible
};

in vec2 texCoord;

out vec4 fragColor;

void main() {
    vec2 texel = 1.0 / vec2(textureSize(NowSampler, 0));
#if defined(SMALLER)
    fragColor = vec4((texture(NowSampler, texCoord + texel * vec2(-1, -1)).rgb + texture(NowSampler, texCoord + texel * vec2(1, -1)).rgb
        + texture(NowSampler, texCoord + texel * vec2(-1, 1)).rgb + texture(NowSampler, texCoord + texel).rgb) / 4.0, 1.0);
#elif defined(BACK)
    fragColor = vec4(texture(NowSampler, texCoord).rgb, Glass.y);
#else
#ifdef ACROSS
    vec2 way = vec2(texel.x, 0);
#else
    vec2 way = vec2(0, texel.y);
#endif
    vec3 sum = texture(NowSampler, texCoord).rgb;
    float all = 1.0;
    // Two neighbours per look: between them the graphics card mixes both.
    for (float i = 1.0; i < Glass.x * 2.6; i += 2.0) {
        float a = exp(-i * i / (2.0 * Glass.x * Glass.x)), b = exp(-(i + 1.0) * (i + 1.0) / (2.0 * Glass.x * Glass.x));
        vec2 at = way * (i + b / (a + b));
        sum += (texture(NowSampler, texCoord + at).rgb + texture(NowSampler, texCoord - at).rgb) * (a + b);
        all += (a + b) * 2.0;
    }
    fragColor = vec4(sum / all, 1.0);
#endif
}
