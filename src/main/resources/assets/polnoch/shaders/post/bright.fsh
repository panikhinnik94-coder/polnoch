#version 330
#extension GL_ARB_separate_shader_objects : require

// Stage 9: the bright pass of the night vision device — only what is bright enough to blind the tube (lamps, a
// spotlight, the glow of eyes), written into a small target that is blurred into the bloom.

uniform sampler2D InSampler;

layout(location = 0) in vec2 texCoord;

layout(location = 0) out vec4 fragColor;

void main() {
    vec3 color = texture(InSampler, texCoord).rgb;
    float luma = dot(color, vec3(0.299, 0.587, 0.114));
    float over = max(luma - 0.55, 0.0) / 0.45;
    fragColor = vec4(color * over * over, 1.0);
}
