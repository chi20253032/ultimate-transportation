#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D InSampler;
uniform sampler2D DepthSampler;

layout(std140) uniform Warp {
    mat4 InvVpPrev;
    mat4 VpCur;
    vec4 CamDelta;   // w: how far off a found pixel may be
    vec4 Mode;       // x: rounds, y: 1 where depth and clip space both run from 0 to 1
};

layout(location = 0) in vec2 texCoord;

layout(location = 0) out vec4 fragColor;


// Reproject the history pixel at srcUv into current-frame UV.
// Returns false when the point ends up behind the current camera.
bool projectToCurrent(vec2 srcUv, out vec2 projUv) {
    float d = texture(DepthSampler, srcUv).r;
    vec4 rel = InvVpPrev * vec4(srcUv * 2.0 - 1.0, Mode.y > 0.5 ? d : d * 2.0 - 1.0, 1.0);
    vec3 relPos = rel.xyz / rel.w;
    vec3 relCur = relPos + CamDelta.xyz;
    vec4 cp = VpCur * vec4(relCur, 1.0);
    if (cp.w <= 0.0001) {
        projUv = vec2(0.0);
        return false;
    }
    projUv = (cp.xy / cp.w) * 0.5 + 0.5;
    return true;
}

void main() {
    vec2 srcUv = texCoord;
    vec2 projUv = texCoord;
    bool ok = true;
    // Fixed-point iteration: find srcUv whose reprojection lands on
    // this output pixel.
    for (int i = 0; i < 4; i++) {
        if (i >= int(Mode.x)) break;
        if (!projectToCurrent(srcUv, projUv)) {
            ok = false;
            break;
        }
        srcUv += (texCoord - projUv);
    }
    if (ok) {
        if (!projectToCurrent(srcUv, projUv)) ok = false;
    }
    float residual = length(projUv - texCoord);
    bool inBounds = srcUv == clamp(srcUv, vec2(0.0), vec2(1.0));
    vec3 warped = texture(InSampler, clamp(srcUv, vec2(0.0), vec2(1.0))).rgb;
    vec3 plain = texture(InSampler, texCoord).rgb;
    // Non-converged or out-of-history pixels (disocclusions, fast
    // motion) fall back to the unwarped history pixel: one frame
    // stale, but free of smearing.
    vec3 col = (ok && inBounds && residual <= CamDelta.w) ? warped : plain;
    fragColor = vec4(col, 1.0);
}
