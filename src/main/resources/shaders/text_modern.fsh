#version 330
#extension GL_ARB_separate_shader_objects : require
// Minecraft 26.3+ text shader with JavaSkript text effects
//@DEFINES
#ifdef JS_FORMAT_97
#if !defined(IS_GUI) && !defined(IS_SEE_THROUGH)
#define JS_FOG
#endif
#elif defined(AFFECTED_BY_FOG_AND_LIGHT)
#define JS_FOG
#endif

#ifdef JS_FOG
#include <minecraft:fog.glsl>
#endif
#include <minecraft:globals.glsl>
#include <minecraft:dynamictransforms.glsl>
#include <minecraft:oit.glsl>

uniform sampler2D Sampler0;

#ifdef JS_FOG
layout(location = 0) in float sphericalVertexDistance;
layout(location = 1) in float cylindricalVertexDistance;
#endif

layout(location = 2) in vec4 vertexColor;
layout(location = 3) in vec2 texCoord0;
layout(location = 4) flat in int jsEffect;
layout(location = 5) in vec2 jsPosition;
layout(location = 6) in vec4 jsLight;

#ifndef OIT_ALPHA_ONLY
layout(location = 0) out vec4 fragColor;
#endif

float random(float seed) {
    return fract(sin(seed * 12.9898) * 43758.5453);
}

vec3 hsv(vec3 c) {
    vec3 p = abs(fract(c.xxx + vec3(1.0, 2.0 / 3.0, 1.0 / 3.0)) * 6.0 - 3.0);
    return c.z * mix(vec3(1.0), clamp(p - 1.0, 0.0, 1.0), c.y);
}

//@EFFECTS
vec4 jsFog(vec4 color, vec4 fogColor) {
#ifdef JS_FOG
    return apply_fog(color, sphericalVertexDistance, cylindricalVertexDistance, FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, fogColor);
#else
    return color;
#endif
}

vec4 jsFinish(vec4 color) {
#ifdef JS_FOG
    vec4 fogColor = FogColor;
#else
    vec4 fogColor = vec4(0.0);
#endif
#ifndef OIT_ACCUMULATE
    return jsFog(color, fogColor);
#elif defined(JS_FORMAT_97)
    color = sampleColorForAccumulation(color);
    return jsFog(color, vec4(fogColor.rgb * color.a, fogColor.a));
#else
    return sampleColorForAccumulation(jsFog(color, fogColor));
#endif
}

void main() {
    vec4 texColor = texture(Sampler0, texCoord0);
#ifdef IS_GRAYSCALE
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
#ifdef OIT_ALPHA_ONLY
    executeAlphaOnlyPhase(gl_FragCoord.z, color.a);
#else
    fragColor = jsFinish(color);
#endif
}
