#version 460
#extension GL_EXT_ray_tracing : require

// ULTIMATE TRANSPORTATION — real hardware ray tracing (VK_KHR_ray_tracing_pipeline).
// Ray generation: one primary ray per pixel. Miss on the primary ray
// leaves alpha 0 so the normal raster world shows through the overlay.

layout(set = 0, binding = 0) uniform accelerationStructureEXT tlas;
layout(set = 0, binding = 1, rgba8) uniform image2D outImage;
layout(set = 0, binding = 4) uniform Ubo {
    vec4 camPos;
    vec4 camRight;
    vec4 camUp;
    vec4 camFwd;
    vec4 sunDir;
    vec4 misc; // x: tanHalfFovY, y: aspect
    ivec4 defTriOff[16];
    ivec4 defVertOff[16];
};

struct Payload {
    vec3 color;
    float dist;
    vec3 normal;
    float glass;
    vec3 hitPos;
    int depth;
};
layout(location = 0) rayPayloadEXT Payload payload;

void main() {
    ivec2 px = ivec2(gl_LaunchIDEXT.xy);
    vec2 size = vec2(gl_LaunchSizeEXT.xy);
    float ndcX = ((float(px.x) + 0.5) / size.x) * 2.0 - 1.0;
    float ndcY = 1.0 - ((float(px.y) + 0.5) / size.y) * 2.0;
    vec3 dir = normalize(camFwd.xyz
        + camRight.xyz * (ndcX * misc.y * misc.x)
        + camUp.xyz * (ndcY * misc.x));
    payload.color = vec3(0.0);
    payload.dist = -1.0;
    payload.glass = 0.0;
    payload.depth = 0;
    traceRayEXT(tlas, gl_RayFlagsOpaqueEXT, 0xFF, 0, 0, 0,
                camPos.xyz, 0.05, dir, 1200.0, 0);
    vec4 outCol = payload.dist < 0.0
        ? vec4(0.0, 0.0, 0.0, 0.0)
        : vec4(payload.color, 1.0);
    imageStore(outImage, px, outCol);
}
