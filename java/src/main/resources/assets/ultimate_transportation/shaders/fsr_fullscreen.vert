#version 330 core
// Fullscreen triangle generated from gl_VertexID (no vertex buffers).
// Shared by the FSR1 EASU/RCAS passes, the UT frame-generation warp
// pass and the depth-copy pass. vUv covers [0,1] over the viewport in
// GL framebuffer orientation (uv (0,0) = texel row 0 of the source
// framebuffer textures), which is the same orientation the game's own
// framebuffer textures use, so no flipping is needed anywhere.
out vec2 vUv;

void main() {
    vec2 p = vec2(float((gl_VertexID << 1) & 2), float(gl_VertexID & 2));
    vUv = p;
    gl_Position = vec4(p * 2.0 - 1.0, 0.0, 1.0);
}
