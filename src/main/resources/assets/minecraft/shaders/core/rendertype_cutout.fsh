#version 150

#moj_import <fog.glsl>

uniform sampler2D Sampler0;
uniform vec4 ColorModulator;
uniform float FogStart;
uniform float FogEnd;
uniform vec4 FogColor;
uniform float RtsFoliageStrength;
uniform float RtsFoliageClear;
uniform float RtsFoliageFade;

in float vertexDistance;
in vec4 vertexColor;
in vec2 texCoord0;
in vec4 normal;

out vec4 fragColor;

float porousCutout(vec2 uv) {
    vec2 texel = 2.0 / vec2(textureSize(Sampler0, 0));
    float holes = 0.0;
    holes += texture(Sampler0, uv + vec2(texel.x, 0.0)).a < 0.1 ? 1.0 : 0.0;
    holes += texture(Sampler0, uv - vec2(texel.x, 0.0)).a < 0.1 ? 1.0 : 0.0;
    holes += texture(Sampler0, uv + vec2(0.0, texel.y)).a < 0.1 ? 1.0 : 0.0;
    holes += texture(Sampler0, uv - vec2(0.0, texel.y)).a < 0.1 ? 1.0 : 0.0;
    return step(0.5, holes);
}

float dither(vec2 pixel) {
    return fract(52.9829189 * fract(dot(floor(pixel), vec2(0.06711056, 0.00583715))));
}

void main() {
    vec4 color = texture(Sampler0, texCoord0) * vertexColor * ColorModulator;
    if (color.a < 0.1) discard;
    if (RtsFoliageStrength > 0.001 && porousCutout(texCoord0) > 0.5) {
        float distanceOpacity = smoothstep(RtsFoliageClear, RtsFoliageFade, vertexDistance);
        float opacity = mix(1.0, distanceOpacity, RtsFoliageStrength);
        if (opacity <= dither(gl_FragCoord.xy)) discard;
    }
    fragColor = linear_fog(color, vertexDistance, FogStart, FogEnd, FogColor);
}
