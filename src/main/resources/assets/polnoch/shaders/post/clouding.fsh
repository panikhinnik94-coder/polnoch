#version 330
#extension GL_ARB_separate_shader_objects : require

// Stage 9, the clouding of the gas: the picture swims and breathes, the colours come apart at the edges, everything is
// seen twice, what moves leaves a trail (the Trail target keeps the last frame), and a sick yellow-green lies over it.

#include <minecraft:globals.glsl>
#include <polnoch:fx.glsl>

uniform sampler2D InSampler;
uniform sampler2D TrailSampler;

layout(location = 0) in vec2 texCoord;

layout(location = 0) out vec4 fragColor;

void main() {
    vec4 cloud = fxParam(8);  // how clouded, wobble, double vision, trail
    vec4 cloud2 = fxParam(9); // colours apart, sick tint, the slow breath of it (0..1)
    float seconds = fxSeconds();
    float k = cloud.r;

    // The picture swims (the wobble is off for a player who asked for no shaking: then it only breathes).
    vec2 uv = texCoord;
    vec2 swim = vec2(sin(uv.y * 11.0 + seconds * 1.7) + 0.6 * sin(uv.y * 23.0 - seconds * 2.9),
            cos(uv.x * 9.0 + seconds * 1.3) + 0.6 * cos(uv.x * 19.0 + seconds * 2.3));
    uv += swim * 0.0045 * cloud.g;
    vec2 centre = uv - 0.5;
    uv = 0.5 + centre * (1.0 - 0.025 * k * cloud2.b);

    // Colours come apart towards the edges.
    vec2 apart = centre * 0.018 * cloud2.r;
    vec3 color = vec3(texture(InSampler, uv + apart).r, texture(InSampler, uv).g, texture(InSampler, uv - apart).b);

    // Twice: a ghost of the picture drifts beside it.
    vec2 drift = vec2(sin(seconds * 0.7), cos(seconds * 0.5)) * 0.014 * cloud.b;
    color = mix(color, texture(InSampler, uv + drift).rgb, 0.38 * cloud.b);

    // What moved a moment ago is still there.
    color = mix(color, texture(TrailSampler, texCoord).rgb, 0.55 * cloud.a);

    // A sick tint.
    float luma = fxLuma(color);
    vec3 sick = vec3(luma * 1.05, luma * 1.08, luma * 0.62) + vec3(0.02, 0.025, 0.0);
    color = mix(color, sick, 0.45 * cloud2.g);

    fragColor = vec4(max(color, vec3(0.0)), 1.0);
}
