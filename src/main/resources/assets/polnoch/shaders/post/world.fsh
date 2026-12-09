#version 330
#extension GL_ARB_separate_shader_objects : require

// Stage 9, «настоящая тьма»: the look of the zone over the whole picture while the player is inside a trial —
// the darkness swallows what is dim, the colour is graded to the zone, the emergency lights cast red, a little grain
// lives in the dark and the edges sink.

#include <minecraft:globals.glsl>
#include <polnoch:fx.glsl>

uniform sampler2D InSampler;

layout(location = 0) in vec2 texCoord;

layout(location = 0) out vec4 fragColor;

void main() {
    vec4 world = fxParam(0);     // darkness, saturation / 1.5, vignette, grain
    vec4 grade = fxParam(1);     // the zone's colour, its share
    vec4 emergency = fxParam(2); // the colour of the emergency light, how much of it is near

    vec3 color = texture(InSampler, texCoord).rgb;
    float luma = fxLuma(color);

    // The darkness: what is dim sinks into black, what is lit stays as the game drew it.
    float keep = smoothstep(0.0, 0.35, luma);
    color *= mix(1.0, keep, world.r);

    // The grade of the zone: its colour and how grey it is.
    luma = fxLuma(color);
    color = mix(vec3(luma), color, world.g * 1.5);
    color *= mix(vec3(1.0), grade.rgb, grade.a);

    // An emergency lamp near: the light it gives is red.
    color = mix(color, color * emergency.rgb * 1.7 + emergency.rgb * 0.012, emergency.a);

    // Grain that lives in the dark.
    float noise = fxHash(floor(texCoord * ScreenSize) + vec2(fract(fxSeconds() * 7.31) * 977.0, fract(fxSeconds() * 3.17) * 613.0)) - 0.5;
    color += noise * world.a * 0.05 * (1.0 - smoothstep(0.0, 0.45, luma));

    // The edges sink.
    float edge = smoothstep(0.38, 1.05, length(fxCentred(texCoord)));
    color *= 1.0 - edge * world.b;

    fragColor = vec4(max(color, vec3(0.0)), 1.0);
}
