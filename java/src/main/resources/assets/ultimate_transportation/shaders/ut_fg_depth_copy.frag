#version 330 core
// UT frame generation: depth copy pass. Copies the world framebuffer's
// depth into the history depth texture at capture time, in a
// format-agnostic way (sampling + gl_FragDepth) instead of a raw
// depth blit, whose format-matching rules vary by driver.
// Rendered into a depth-only FBO with no color attachment.
uniform sampler2D uDepth;

in vec2 vUv;

void main() {
    gl_FragDepth = texture(uDepth, vUv).r;
}
