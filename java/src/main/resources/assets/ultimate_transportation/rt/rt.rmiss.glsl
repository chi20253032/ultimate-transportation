#version 460
#extension GL_EXT_ray_tracing : require

// Miss (index 0): sky gradient. Primary rays use dist = -1 to stay
// transparent in the overlay; reflection rays pick up the sky colour.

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
    float h = normalize(gl_WorldRayDirectionEXT).y;
    payload.color = mix(vec3(0.62, 0.72, 0.85), vec3(0.25, 0.45, 0.75),
                        smoothstep(-0.1, 0.6, h));
    payload.dist = -1.0;
    payload.glass = 0.0;
}
