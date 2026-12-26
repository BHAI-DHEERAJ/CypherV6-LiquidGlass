#version 120

uniform vec2 location, rectSize;
uniform vec4 tintColor;
uniform vec4 accentColor;
uniform float radius;
uniform float glassIntensity;
uniform float time;

float roundSDF(vec2 p, vec2 b, float r) {
    return length(max(abs(p) - b, 0.0)) - r;
}

void main() {
    vec2 uv = gl_TexCoord[0].st;
    vec2 halfSize = rectSize * 0.5;
    float r = clamp(radius, 0.0, min(halfSize.x, halfSize.y));
    vec2 p = uv * rectSize - halfSize;
    float dist = roundSDF(p, halfSize - vec2(r + 1.0), r);

    // Anti-aliased SDF mask
    float mask = 1.0 - smoothstep(-0.75, 0.75, dist);
    if (mask <= 0.001) {
        discard;
    }

    // Subtle frosted vertical gradient (lighter top lip like iOS Liquid Glass)
    float topGrad = 1.0 - smoothstep(0.0, 1.0, uv.y);
    vec3 base = tintColor.rgb + vec3(0.08, 0.09, 0.12) * topGrad * glassIntensity;

    // Inner specular rim highlight
    float edgeBand = smoothstep(-2.4, -0.2, dist) * (1.0 - smoothstep(-0.2, 0.6, dist));
    float topRim = edgeBand * (0.45 + 0.55 * topGrad);

    // Soft moving diagonal sheen reflection
    float diag = uv.x * 0.75 + uv.y * 0.55;
    float sheenCenter = fract(time * 0.08) * 1.8 - 0.4;
    float sheen = exp(-pow((diag - sheenCenter) * 4.5, 2.0)) * 0.12 * glassIntensity;

    // Combine tint, accent rim, top lip specular, and sheen
    vec3 finalRgb = base;
    finalRgb += vec3(1.0) * (topRim * 0.28 * glassIntensity + sheen);
    finalRgb = mix(finalRgb, accentColor.rgb, edgeBand * accentColor.a * 0.55);

    float finalAlpha = clamp(tintColor.a + topRim * 0.20 * glassIntensity + sheen * 0.4, 0.0, 1.0) * mask;
    gl_FragColor = vec4(finalRgb, finalAlpha);
}
