#version 330
#extension GL_ARB_separate_shader_objects : require

// Stage 9: what the body feels, over the picture — the colour drains with the wounds, a chase closes the view in with
// dark red edges that throb with the heart, holding the breath narrows it to a tunnel, an enemy near makes the edges
// beat, a blow or a grab flashes, and down on the floor it all goes dark.

#include <minecraft:globals.glsl>
#include <polnoch:fx.glsl>

uniform sampler2D InSampler;

layout(location = 0) in vec2 texCoord;

layout(location = 0) out vec4 fragColor;

void main() {
    vec4 senses = fxParam(3); // desaturation, chase, tunnel, the heart's beat (1 at a beat, falling to 0)
    vec4 shock = fxParam(4);  // flash, its red share, red edges of the heart, down

    vec3 color = texture(InSampler, texCoord).rgb;
    float r = length(fxCentred(texCoord));
    float beat = senses.a;

    // Wounds: the colour drains away, a cold grey is left.
    color = mix(color, vec3(fxLuma(color)) * vec3(1.0, 0.98, 0.97), senses.r);

    // A chase: the picture closes in, dark red at the edges, throbbing with the heart.
    float chase = senses.g * (0.82 + 0.18 * beat);
    float closing = smoothstep(mix(0.62, 0.34, chase), 1.0, r);
    color = mix(color, color * vec3(0.5, 0.07, 0.05), closing * chase * 0.8);
    color *= 1.0 - closing * chase * 0.5;

    // The breath held: a tunnel, its edge beating.
    float tunnel = senses.b * (0.92 + 0.08 * beat);
    float inner = mix(1.3, 0.24, tunnel);
    color *= 1.0 - smoothstep(inner, inner + 0.38, r) * min(1.0, tunnel * 1.25) * 0.94;

    // The heart of a player an enemy is near: red edges with each beat.
    float heart = shock.b * beat;
    color = mix(color, vec3(0.42, 0.03, 0.03), smoothstep(0.42, 1.0, r) * heart * 0.7);

    // A blow, a grab: a flash.
    vec3 flash = mix(vec3(1.0, 0.96, 0.92), vec3(0.78, 0.05, 0.03), shock.g);
    color = mix(color, flash, shock.r * (0.45 + 0.35 * smoothstep(0.0, 0.8, r)));

    // Down: the world goes dim (the HUD's own dark red of the unconscious screen is over it).
    color *= 1.0 - shock.a * 0.35;

    fragColor = vec4(max(color, vec3(0.0)), 1.0);
}
