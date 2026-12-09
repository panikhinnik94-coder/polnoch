#version 330
#extension GL_ARB_separate_shader_objects : require

// Stage 9: the night vision device «Филин». The light is amplified into the green of a phosphor screen; bright sources
// bloom (the Bloom target is the blurred bright pass); the picture has grain and the lines of the tube, and the eyepiece
// darkens the edges. On a low battery the picture flickers, tears into bands and drops out.

#include <minecraft:globals.glsl>
#include <polnoch:fx.glsl>

uniform sampler2D InSampler;
uniform sampler2D BloomSampler;

layout(location = 0) in vec2 texCoord;

layout(location = 0) out vec4 fragColor;

void main() {
    vec4 nv = fxParam(5);  // on, interference, dropout, grain
    vec4 nv2 = fxParam(6); // bloom, flicker of the brightness, scan lines, eyepiece
    float seconds = fxSeconds();
    vec2 uv = texCoord;

    // Interference: rows of the picture slide sideways and fill with noise.
    float row = floor(uv.y * 90.0);
    float tear = step(1.0 - nv.g * 0.35, fxHash(vec2(row, floor(seconds * 24.0))));
    uv.x += tear * (fxHash(vec2(row * 1.7, floor(seconds * 30.0))) - 0.5) * 0.06 * nv.g;

    vec3 world = texture(InSampler, uv).rgb;
    vec3 bloom = texture(BloomSampler, uv).rgb;

    // The tube amplifies the light it gets; bright sources spill over.
    float light = fxLuma(world) * 1.55 + fxLuma(bloom) * 1.6 * nv2.r;
    light = 1.0 - exp(-light * 1.9);
    light *= 1.0 - nv2.g * (0.35 + 0.35 * fxHash(vec2(floor(seconds * 18.0), 3.0)));

    // Grain of the tube, and its lines.
    vec2 pixel = floor(texCoord * ScreenSize);
    float grain = fxHash(pixel + vec2(fract(seconds * 13.7) * 811.0, fract(seconds * 5.3) * 389.0)) - 0.5;
    light += grain * (0.10 * nv.a + 0.35 * tear * nv.g);
    light *= 1.0 - nv2.b * 0.12 * (0.5 + 0.5 * sin(pixel.y * 3.14159));

    vec3 phosphor = vec3(0.16, 1.0, 0.28) * clamp(light, 0.0, 1.2) + vec3(0.0, 0.03, 0.008);

    // The eyepiece: a round field of view.
    float r = length(fxCentred(texCoord));
    phosphor *= 1.0 - smoothstep(0.45, 0.82, r) * nv2.a;

    // Dropout: the battery gives out for a moment.
    phosphor *= 1.0 - nv.b * 0.93;

    fragColor = vec4(mix(world, phosphor, nv.r), 1.0);
}
