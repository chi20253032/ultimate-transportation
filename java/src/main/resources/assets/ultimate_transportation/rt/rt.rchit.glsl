#version 460
#extension GL_EXT_ray_tracing : require

// Closest hit: diffuse shading with a shadow ray toward the sun, and
// one mirror-reflection bounce for glass triangles (reflection rays
// re-enter this shader with depth = 1 and shade diffusely).

layout(set = 0, binding = 0) uniform accelerationStructureEXT tlas;
layout(set = 0, binding = 2, std430) readonly buffer Verts { float verts[]; };
layout(set = 0, binding = 3, std430) readonly buffer Attrs { float attrs[]; }; // r,g,b,flag per tri (flag: 0 opaque, 1 glass, 2 emissive)
layout(set = 0, binding = 4) uniform Ubo {
    vec4 camPos;
    vec4 camRight;
    vec4 camUp;
    vec4 camFwd;
    vec4 sunDir;
    vec4 misc;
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
layout(location = 1) rayPayloadEXT float shadowVis;

hitAttributeEXT vec2 attribs;

void main() {
    int def = int(gl_InstanceCustomIndexEXT);
    int tri = defTriOff[def].x + gl_PrimitiveID;
    int vb = defVertOff[def].x + gl_PrimitiveID * 9;
    vec3 v0 = vec3(verts[vb], verts[vb + 1], verts[vb + 2]);
    vec3 v1 = vec3(verts[vb + 3], verts[vb + 4], verts[vb + 5]);
    vec3 v2 = vec3(verts[vb + 6], verts[vb + 7], verts[vb + 8]);
    vec3 n = normalize(mat3(gl_ObjectToWorldEXT) * cross(v1 - v0, v2 - v0));
    if (dot(n, gl_WorldRayDirectionEXT) > 0.0) n = -n;
    vec3 base = vec3(attrs[tri * 4], attrs[tri * 4 + 1], attrs[tri * 4 + 2]);
    float flag = attrs[tri * 4 + 3];
    vec3 hitPos = gl_WorldRayOriginEXT + gl_WorldRayDirectionEXT * gl_HitTEXT;
    float hitDist = gl_HitTEXT;

    payload.normal = n;
    payload.hitPos = hitPos;
    payload.glass = flag == 1.0 ? 1.0 : 0.0;
    payload.dist = hitDist;

    if (flag == 2.0) { // emissive (lamps, signs): unshaded
        payload.color = base;
        return;
    }
    if (flag == 1.0 && payload.depth == 0) { // glass: one reflection bounce
        payload.depth = 1;
        vec3 rdir = reflect(normalize(gl_WorldRayDirectionEXT), n);
        traceRayEXT(tlas, gl_RayFlagsOpaqueEXT, 0xFF, 0, 0, 0,
                    hitPos + n * 0.02, 0.02, rdir, 1200.0, 0);
        vec3 refl = payload.color;
        float ndv = abs(dot(-normalize(gl_WorldRayDirectionEXT), n));
        float fres = 0.25 + 0.75 * pow(1.0 - ndv, 3.0);
        payload.color = mix(base * 0.35, refl, clamp(fres, 0.0, 1.0));
        payload.dist = hitDist;
        payload.depth = 0;
        return;
    }
    // Diffuse + shadow ray to the sun (miss index 1 marks lit).
    shadowVis = 0.0;
    traceRayEXT(tlas,
                gl_RayFlagsTerminateOnFirstHitEXT | gl_RayFlagsSkipClosestHitShaderEXT,
                0xFF, 0, 0, 1, hitPos + n * 0.03, 0.03, sunDir.xyz, 600.0, 1);
    float diff = max(dot(n, sunDir.xyz), 0.0);
    payload.color = base * (0.32 + 0.80 * diff * shadowVis);
}
