#version 120

uniform vec2 rectSize;
uniform vec4 color;
uniform float radius;
uniform float softness;

float roundSDF(vec2 p, vec2 b, float r) {
    return length(max(abs(p) - b, 0.0)) - r;
}

void main() {
    vec2 halfSize = rectSize * 0.5;
    float safeSoft = max(1.0, softness);
    vec2 p = gl_TexCoord[0].st * rectSize - halfSize;
    vec2 innerHalf = max(vec2(0.0), halfSize - vec2(safeSoft + radius));
    float d = roundSDF(p, innerHalf, radius);
    float alpha = (1.0 - smoothstep(-safeSoft * 0.25, safeSoft, d)) * color.a;
    // Slight quadratic falloff for natural shadow/glow softness
    alpha *= smoothstep(safeSoft, 0.0, max(0.0, d));
    gl_FragColor = vec4(color.rgb, clamp(alpha, 0.0, 1.0));
}
