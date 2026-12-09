#ifndef POLNOCH_FX_GLSL
#define POLNOCH_FX_GLSL

// Stage 9: what every post shader of the mod shares. Needs <minecraft:globals.glsl> included before it.
//
// The numbers that change every frame (how wounded the player is, how close a chase is, the battery of the night
// vision device...) come in a small texture, not in uniforms: a post pass of the game keeps its uniform values as they
// are in its file. The client writes them into the texture polnoch:fx_params (16 x 2, RGBA, 0..1 per channel) before
// the passes run; the layout is in dev.polnoch.client.fx.FxParams.

uniform sampler2D ParamsSampler;

vec4 fxParam(int index) {
    return texelFetch(ParamsSampler, ivec2(index, 0), 0);
}

float fxLuma(vec3 color) {
    return dot(color, vec3(0.299, 0.587, 0.114));
}

// A hash of a 2D point, 0..1 (the "hash without sine" of D. Hoskins: no trigonometry, the same on every GPU).
float fxHash(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

// Seconds of the game clock (GameTime goes round every 24000 ticks).
float fxSeconds() {
    return GameTime * 1200.0;
}

// The point from the middle of the screen, in screen heights (a circle stays a circle on a wide screen).
vec2 fxCentred(vec2 uv) {
    vec2 centre = uv - 0.5;
    centre.x *= ScreenSize.x / max(ScreenSize.y, 1.0);
    return centre;
}

#endif
