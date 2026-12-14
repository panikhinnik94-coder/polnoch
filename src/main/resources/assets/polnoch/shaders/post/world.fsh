#version 330
#extension GL_ARB_separate_shader_objects : require

// Stage 9, «настоящая тьма»: the look of the zone over the whole picture while the player is inside a trial —
// the darkness swallows what is dim, the colour is graded to the zone, the emergency lights cast red, a little grain
// lives in the dark and the edges sink.
// v0.5.1 (the playtest of v0.5.0: the morgue was all but black without the night vision device): the darkness frightens,
// it does not hide everything — the darkest keeps a share of its light (pale tiles, doors and bodies stand out as
// silhouettes), a light spills over the dark around it (glints on the glaze, a strip of light under a door) and the eye
// picks out the edges of what is dim.

#include <minecraft:globals.glsl>
#include <polnoch:fx.glsl>

uniform sampler2D InSampler;

layout(location = 0) in vec2 texCoord;

layout(location = 0) out vec4 fragColor;

// The glints around a light: what is brighter than a dim lamp, gathered from a ring around the point (in screen heights).
vec3 glow(vec2 uv, float radius) {
    vec2 scale = vec2(ScreenSize.y / max(ScreenSize.x, 1.0), 1.0) * radius;
    vec3 sum = vec3(0.0);

    for (int i = 0; i < 8; i++) {
        float angle = float(i) * 0.7853982 + 0.3926991;
        vec3 c = texture(InSampler, uv + vec2(cos(angle), sin(angle)) * scale).rgb;
        sum += max(c - vec3(0.16), vec3(0.0));
    }

    return sum / 8.0;
}

void main() {
    vec4 world = fxParam(0);     // darkness, saturation / 1.5, vignette, grain
    vec4 grade = fxParam(1);     // the zone's colour, its share
    vec4 emergency = fxParam(2); // the colour of the emergency light, how much of it is near
    vec4 sight = fxParam(10);    // v0.5.1: the darkest kept, glints of light, edges of the dim

    vec3 color = texture(InSampler, texCoord).rgb;
    float luma = fxLuma(color);
    float dim = 1.0 - smoothstep(0.03, 0.16, luma);

    // The edges of what is dim: the local contrast of the dark, raised a little (the eye gets used to the dark).
    vec2 px = 1.5 / max(ScreenSize, vec2(1.0));
    vec3 around = (texture(InSampler, texCoord + vec2(px.x, 0.0)).rgb + texture(InSampler, texCoord - vec2(px.x, 0.0)).rgb
            + texture(InSampler, texCoord + vec2(0.0, px.y)).rgb + texture(InSampler, texCoord - vec2(0.0, px.y)).rgb) * 0.25;
    color = max(color + (color - around) * sight.b * 2.5 * dim, vec3(0.0));

    // A light spills over the dark around it: glints on the glaze of the tiles, on the floor in front of a lit door.
    vec3 glints = glow(texCoord, 0.012) * 0.6 + glow(texCoord, 0.028) * 0.4;
    color += glints * sight.g * 0.45 * dim;
    luma = fxLuma(color);

    // The darkness: where no light falls (the game never draws pure black: its darkest is about 0.03 of the full) the
    // picture sinks towards black — down to the share the zone keeps; the faintest light — a light level of 3 and up —
    // still shows.
    float keep = mix(sight.r, 1.0, smoothstep(0.0, 0.07, luma));
    color *= mix(1.0, keep, world.r);

    // The grade of the zone: its colour (as a tint: no darker or brighter) and how grey it is.
    luma = fxLuma(color);
    color = mix(vec3(luma), color, world.g * 1.5);
    vec3 tint = grade.rgb / max(fxLuma(grade.rgb), 0.05);
    color *= mix(vec3(1.0), tint, grade.a);

    // An emergency lamp near: its light is red, and a dim red hangs in the dark around it.
    color = mix(color, color * emergency.rgb * 1.6, emergency.a);
    color += emergency.rgb * 0.06 * emergency.a * (1.0 - smoothstep(0.0, 0.25, fxLuma(color)));

    // Grain that lives in the dark.
    float noise = fxHash(floor(texCoord * ScreenSize) + vec2(fract(fxSeconds() * 7.31) * 977.0, fract(fxSeconds() * 3.17) * 613.0)) - 0.5;
    color += noise * world.a * 0.05 * (1.0 - smoothstep(0.0, 0.45, luma));

    // The edges sink.
    float edge = smoothstep(0.38, 1.05, length(fxCentred(texCoord)));
    color *= 1.0 - edge * world.b;

    fragColor = vec4(max(color, vec3(0.0)), 1.0);
}
