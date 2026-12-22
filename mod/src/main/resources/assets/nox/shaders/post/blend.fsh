#version 330

// Motion blur: every picture keeps a part of the one before it.
uniform sampler2D NowSampler;
uniform sampler2D BeforeSampler;

layout(std140) uniform NoxPicture {
    vec4 Tint;
    vec4 Grade; // saturation, contrast, brightness, part kept
};

out vec4 fragColor;

void main() {
    ivec2 at = ivec2(gl_FragCoord.xy);
    vec3 now = texelFetch(NowSampler, at, 0).rgb * 255.0, before = texelFetch(BeforeSampler, at, 0).rgb * 255.0;
    vec3 mixed = round(mix(now, before, Grade.w));
    // Rounding could leave a faint trail forever, so always move at least one step.
    vec3 stuck = vec3(equal(mixed, before)) * step(0.001, Grade.w);
    fragColor = vec4((mixed + stuck * sign(round(now) - before)) / 255.0, 1.0);
}
