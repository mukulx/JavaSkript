#version 330
// Minecraft 1.21.11 text shader with JavaSkript text effects
//@DEFINES
#moj_import <minecraft:fog.glsl>
#moj_import <minecraft:globals.glsl>
#moj_import <minecraft:dynamictransforms.glsl>

uniform sampler2D Sampler0;

#ifdef JS_FOG
in float sphericalVertexDistance;
in float cylindricalVertexDistance;
#endif

in vec4 vertexColor;
in vec2 texCoord0;
flat in int jsEffect;
in vec2 jsPosition;
in vec4 jsLight;

out vec4 fragColor;

float random(float seed) {
    return fract(sin(seed * 12.9898) * 43758.5453);
}

vec3 hsv(vec3 c) {
    vec3 p = abs(fract(c.xxx + vec3(1.0, 2.0 / 3.0, 1.0 / 3.0)) * 6.0 - 3.0);
    return c.z * mix(vec3(1.0), clamp(p - 1.0, 0.0, 1.0), c.y);
}

//@EFFECTS
void main() {
    vec4 texColor = texture(Sampler0, texCoord0);
#ifdef JS_GRAYSCALE
    texColor = texColor.rrrr;
#endif
    vec4 tint = vertexColor;
    if (jsEffect != 0) {
        jsColor(jsEffect / 2, tint, jsPosition, GameTime * 1200.0);
        if ((jsEffect & 1) == 1) {
            tint.rgb *= 0.25;
        }
        tint *= jsLight;
    }
    vec4 color = texColor * tint * ColorModulator;
    if (color.a < 0.1) {
        discard;
    }
#ifdef JS_FOG
    color = apply_fog(color, sphericalVertexDistance, cylindricalVertexDistance, FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, FogColor);
#endif
    fragColor = color;
}
