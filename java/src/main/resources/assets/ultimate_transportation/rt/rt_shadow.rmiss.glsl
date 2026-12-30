#version 460
#extension GL_EXT_ray_tracing : require

// Shadow miss (index 1): the sun ray reached the sky, so the point is lit.

layout(location = 1) rayPayloadEXT float shadowVis;

void main() {
    shadowVis = 1.0;
}
