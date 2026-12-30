#version 330 core
// =====================================================================
// UT frame generation ("UT frame generation" / UTフレーム生成) —
// this mod's own frame-generation system. It is NOT AMD FSR frame
// generation and shares no code or algorithm with it.
//
// Method: camera reprojection (the VR asynchronous-timewarp family).
// The previous REAL world frame (color + depth) is kept as history.
// For a generated frame, each output pixel is mapped back into the
// history frame by unprojecting the history depth with the capture
// camera's inverse view-projection and reprojecting with the current
// camera's view-projection (the mapping is solved with a fixed-point
// iteration, since the current frame has no depth of its own). The
// HUD/GUI is never part of this pass: it is drawn by the game
// afterwards, at native resolution and native rate, on top of the
// warped world image.
//
// Known artifact classes (by design — there are no per-object motion
// vectors):
//  - Anything that moved since the captured frame (vehicles, mobs,
//    players, particles, animated textures, the first-person hand)
//    is warped as if it were static geometry: it smears along the
//    camera motion and snaps to its true position on the next real
//    frame.
//  - Disocclusions (areas the capture camera could not see) have no
//    source data; the residual check below falls back to the
//    unwarped history pixel there instead of smeared data.
//  - World edits (blocks placed/broken) and lighting changes appear
//    one real frame later.
// =====================================================================
uniform sampler2D uColor;
uniform sampler2D uDepth;
// Capture camera: inverse of (projection * viewRotation), in
// camera-relative space (the engine renders positions relative to
// the camera; the view matrix is rotation-only).
uniform mat4 uInvVpPrev;
// Current camera: (projection * viewRotation). The projection is the
// captured frame's projection (see FgRuntime: adjacent-frame FOV/bob
// deltas are intentionally not re-derived).
uniform mat4 uVpCur;
// camPosPrev - camPosCur, in world blocks.
uniform vec3 uCamDelta;
uniform int uIterations;
// Max allowed reprojection residual (in UV) before the pixel is
// treated as disoccluded / non-converged.
uniform float uResidualTol;

in vec2 vUv;
out vec4 fragColor;

// Reproject the history pixel at srcUv into current-frame UV.
// Returns false when the point ends up behind the current camera.
bool projectToCurrent(vec2 srcUv, out vec2 projUv) {
    float d = texture(uDepth, srcUv).r;
    vec4 rel = uInvVpPrev * vec4(srcUv * 2.0 - 1.0, d * 2.0 - 1.0, 1.0);
    vec3 relPos = rel.xyz / rel.w;
    vec3 relCur = relPos + uCamDelta;
    vec4 cp = uVpCur * vec4(relCur, 1.0);
    if (cp.w <= 0.0001) {
        projUv = vec2(0.0);
        return false;
    }
    projUv = (cp.xy / cp.w) * 0.5 + 0.5;
    return true;
}

void main() {
    vec2 srcUv = vUv;
    vec2 projUv = vUv;
    bool ok = true;
    // Fixed-point iteration: find srcUv whose reprojection lands on
    // this output pixel.
    for (int i = 0; i < 4; i++) {
        if (i >= uIterations) break;
        if (!projectToCurrent(srcUv, projUv)) {
            ok = false;
            break;
        }
        srcUv += (vUv - projUv);
    }
    if (ok) {
        if (!projectToCurrent(srcUv, projUv)) ok = false;
    }
    float residual = length(projUv - vUv);
    bool inBounds = srcUv == clamp(srcUv, vec2(0.0), vec2(1.0));
    vec3 warped = texture(uColor, clamp(srcUv, vec2(0.0), vec2(1.0))).rgb;
    vec3 plain = texture(uColor, vUv).rgb;
    // Non-converged or out-of-history pixels (disocclusions, fast
    // motion) fall back to the unwarped history pixel: one frame
    // stale, but free of smearing.
    vec3 col = (ok && inBounds && residual <= uResidualTol) ? warped : plain;
    fragColor = vec4(col, 1.0);
}
