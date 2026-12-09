#version 330
#extension GL_ARB_separate_shader_objects : require

// Stage 9: the view from a hiding spot. In a locker the world shows only through four louvre slits across the middle
// of the door, with the blades' shadow on the light that comes in; in a crate — through three gaps between the boards;
// under a bed — below its edge. The inside is dark, a little light from the slits falls on it, and the door swings
// shut from the left (the lid comes down) while the player gets in.

#include <minecraft:globals.glsl>
#include <polnoch:fx.glsl>

uniform sampler2D InSampler;

layout(location = 0) in vec2 texCoord;

layout(location = 0) out vec4 fragColor;

// 1 inside an open band [from, to] of 0..1, with soft edges `soft` wide.
float band(float x, float from, float to, float soft) {
    return smoothstep(from - soft, from + soft, x) * (1.0 - smoothstep(to - soft, to + soft, x));
}

void main() {
    vec4 hiding = fxParam(7); // kind / 3 (1 locker, 2 crate, 3 under a bed), how shut the door is, -, -
    int kind = int(hiding.r * 3.0 + 0.5);
    float shut = hiding.g;

    vec3 world = texture(InSampler, texCoord).rgb;
    float px = 1.0 / max(ScreenSize.y, 1.0);
    // From the top of the screen (texture coordinates start at the bottom).
    float down = 1.0 - texCoord.y;
    float open = 1.0;
    vec3 inside = vec3(0.012, 0.012, 0.014);

    if (kind == 1) {
        // Louvres: four slits from 36 % of the height, 8 % apart, each 1/26 of the height (at least 3 pixels).
        float slit = max(3.0 * px, 1.0 / 26.0);
        float through = 0.0;

        for (int i = 0; i < 4; i++) {
            float top = 0.36 + 0.08 * float(i);
            float lit = band(down, top, top + slit, 1.5 * px);
            // The blade above each slit throws a shadow on its upper half.
            lit *= mix(0.55, 1.0, smoothstep(top, top + slit * 0.6, down));
            through = max(through, lit);
        }

        // The door swings shut from the left.
        float door = smoothstep(shut - 0.02, shut + 0.02, texCoord.x);
        open = mix(through, 1.0, door);
        inside = vec3(0.014, 0.015, 0.017) + world * 0.035;
    } else if (kind == 2) {
        // Boards: three gaps at 30, 50 and 70 % of the width, each 1/40 of it.
        float gap = max(4.0 / max(ScreenSize.x, 1.0), 1.0 / 40.0);
        float through = 0.0;

        for (int i = 0; i < 3; i++) {
            float left = 0.30 + 0.20 * float(i);
            through = max(through, band(texCoord.x, left, left + gap, 1.0 / max(ScreenSize.x, 1.0)));
        }

        // The lid comes down from the top: below its edge the world still shows whole.
        float uncovered = smoothstep(shut - 0.02, shut + 0.02, down);
        open = mix(through, 1.0, uncovered);
        inside = vec3(0.018, 0.012, 0.007) + world * 0.03;
    } else if (kind == 3) {
        // Under a bed: its underside fills the top; the floor shows below its edge.
        float edge = 0.25 + 0.37 * shut;
        open = smoothstep(edge - 0.08, edge, down);
        inside = vec3(0.01);
    }

    vec3 color = mix(inside, world, open);
    fragColor = vec4(color, 1.0);
}
