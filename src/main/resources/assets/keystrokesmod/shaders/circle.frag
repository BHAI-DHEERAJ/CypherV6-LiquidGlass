#version 120

uniform vec2 rectSize;
uniform vec4 color;
uniform float thickness;
uniform float startAngle;
uniform float sweepAngle;

void main() {
    vec2 p = gl_TexCoord[0].st * 2.0 - 1.0;
    float r = length(p);
    float outer = 1.0 - smoothstep(0.95, 1.0, r);
    float inner = (thickness <= 0.0) ? 1.0 : smoothstep(max(0.0, 1.0 - thickness * 2.0 - 0.05), max(0.0, 1.0 - thickness * 2.0), r);
    float alpha = outer * inner;

    if (sweepAngle < 6.280) {
        float angle = atan(p.y, p.x);
        float rel = mod(angle - startAngle + 6.2831853, 6.2831853);
        float arcMask = 1.0 - smoothstep(sweepAngle - 0.04, sweepAngle + 0.04, rel);
        alpha *= arcMask;
    }

    gl_FragColor = vec4(color.rgb, color.a * clamp(alpha, 0.0, 1.0));
}
