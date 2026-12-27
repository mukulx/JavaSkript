#version 330
// Minecraft 1.21.11 text shader with JavaSkript text effects
//@DEFINES
#moj_import <minecraft:fog.glsl>
#moj_import <minecraft:globals.glsl>
#moj_import <minecraft:dynamictransforms.glsl>
#moj_import <minecraft:projection.glsl>

in vec3 Position;
in vec4 Color;
in vec2 UV0;
#ifdef JS_FOG
in ivec2 UV2;

uniform sampler2D Sampler2;

out float sphericalVertexDistance;
out float cylindricalVertexDistance;
#endif

out vec4 vertexColor;
out vec2 texCoord0;
flat out int jsEffect;
out vec2 jsPosition;
out vec4 jsLight;

float random(float seed) {
    return fract(sin(seed * 12.9898) * 43758.5453);
}

vec3 hsv(vec3 c) {
    vec3 p = abs(fract(c.xxx + vec3(1.0, 2.0 / 3.0, 1.0 / 3.0)) * 6.0 - 3.0);
    return c.z * mix(vec3(1.0), clamp(p - 1.0, 0.0, 1.0), c.y);
}

// The effect id in a text color, and whether it is a shadow; see PackText
ivec2 jsFind(vec3 rgb, out vec3 base) {
    ivec3 color = ivec3(rgb * 255.0 + 0.5);
    ivec3 high = color & 0xF8;
    ivec3 text = ivec3(greaterThanEqual(color, ivec3(0x50))) + ivec3(greaterThanEqual(color, ivec3(0xA8))) + ivec3(greaterThanEqual(color, ivec3(0xF8)));
    ivec3 shadow = ivec3(greaterThanEqual(color, ivec3(0x10))) + ivec3(greaterThanEqual(color, ivec3(0x28))) + ivec3(greaterThanEqual(color, ivec3(0x38)));
    bool isText = high == ((text * 85) & 0xF8);
    bool isShadow = !isText && high == ((shadow * 85 / 4) & 0xF8);
    if (!isText && !isShadow) {
        return ivec2(0);
    }
    ivec3 level = isText ? text : shadow;
    base = vec3(level) / 3.0;
    ivec3 id = (color ^ (level * 85)) & 7;
    return ivec2(id.r << 6 | id.g << 3 | id.b, isShadow ? 1 : 0);
}

//@EFFECTS
void main() {
    vec4 light = vec4(1.0);
#ifdef JS_FOG
    sphericalVertexDistance = fog_spherical_distance(Position);
    cylindricalVertexDistance = fog_cylindrical_distance(Position);
    light = texelFetch(Sampler2, UV2 / 16, 0);
#endif
    vec4 viewPosition = ModelViewMat * vec4(Position, 1.0);
    vertexColor = Color * light;
    texCoord0 = UV0;
    jsEffect = 0;
    jsPosition = vec2(0.0);
    jsLight = light;

    vec3 base = vec3(0.0);
    ivec2 effect = jsFind(Color.rgb, base);
    if (jsKnown(effect.x)) {
        // Text in the world is 40 times smaller, upside down and relative to the camera
        bool screen = ProjMat[3][3] > 0.5;
        vec3 world = Position + vec3(CameraBlockPos & 1023) - CameraOffset;
        jsPosition = screen ? Position.xy : vec2(world.x + world.z, -world.y) * 40.0;
        vec2 offset = vec2(0.0);
        jsMove(effect.x, offset, jsPosition, GameTime * 1200.0, float((gl_VertexID / 4) & 1023));
        viewPosition.xy += screen ? offset : offset * vec2(0.025, -0.025);
        jsEffect = effect.x * 2 + effect.y;
        vertexColor = vec4(base, Color.a);
    }
    gl_Position = ProjMat * viewPosition;
}
