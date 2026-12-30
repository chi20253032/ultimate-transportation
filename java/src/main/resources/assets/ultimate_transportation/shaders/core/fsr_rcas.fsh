#version 330
#extension GL_ARB_separate_shader_objects : require
// =====================================================================
// FSR 1 RCAS (Robust Contrast-Adaptive Sharpening) — GLSL port of
// AMD's FidelityFX Super Resolution 1, ffx_fsr1.h (FsrRcasF, 32-bit
// float path, FSR_RCAS_DENOISE off — the reference default), from
// GPUOpen-Effects/FidelityFX-FSR.
//
// Copyright (c) 2021 Advanced Micro Devices, Inc. All rights reserved.
// Permission is hereby granted, free of charge, to any person obtaining
// a copy of this software and associated documentation files (the
// "Software"), to deal in the Software without restriction, including
// without limitation the rights to use, copy, modify, merge, publish,
// distribute, sublicense, and/or sell copies of the Software, and to
// permit persons to whom the Software is furnished to do so, subject
// to the following conditions:
// The above copyright notice and this permission notice shall be
// included in all copies or substantial portions of the Software.
// THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND,
// EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF
// MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND
// NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR COPYRIGHT
// HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY,
// WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
// OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER
// DEALINGS IN THE SOFTWARE.
//
// Port notes:
//  - Loads use texelFetch with clamp-to-edge instead of the
//    reference's FsrRcasLoadF callback; the filter math is verbatim.
//  - The reference's high-precision reciprocals in the hit-min/hit-max
//    limiters can divide by exactly 0 in flat all-black / all-white
//    neighbourhoods (0 * Inf). This port clamps the denominators''
//    magnitude to >= 1e-6, preserving sign; the affected pixels get
//    lobe 0 (no sharpening) instead of an undefined value.
//  - Alpha uses the FSR_RCAS_PASSTHROUGH_ALPHA behaviour (center tap).
// =====================================================================
uniform sampler2D InSampler;

layout(location = 0) in vec2 texCoord;

layout(location = 0) out vec4 fragColor;
// This is set at the limit of providing unnatural results for
// sharpening (FSR_RCAS_LIMIT in the reference).
const float RCAS_LIMIT = 0.25 - (1.0 / 16.0);

vec4 utLoad(ivec2 p) {
    ivec2 c = clamp(p, ivec2(0), textureSize(InSampler, 0) - ivec2(1));
    return texelFetch(InSampler, c, 0);
}

// Luma times 2, as in the reference.
float utLuma(vec3 c) { return c.b * 0.5 + (c.r * 0.5 + c.g); }

// Reciprocal with a sign-preserving guard against an exact-zero
// denominator (see port notes).
vec3 utRcpGuard(vec3 x) {
    vec3 sgn = mix(vec3(1.0), vec3(-1.0), lessThan(x, vec3(0.0)));
    vec3 denom = mix(x, sgn * 1e-6, lessThan(abs(x), vec3(1e-6)));
    return 1.0 / denom;
}

void main() {
    ivec2 ip = ivec2(gl_FragCoord.xy);
    // Algorithm uses minimal 3x3 pixel neighborhood.
    //    b
    //  d e f
    //    h
    vec4 bq = utLoad(ip + ivec2( 0, -1));
    vec4 dq = utLoad(ip + ivec2(-1,  0));
    vec4 eq = utLoad(ip);
    vec4 fq = utLoad(ip + ivec2( 1,  0));
    vec4 hq = utLoad(ip + ivec2( 0,  1));
    vec3 b = bq.rgb;
    vec3 d = dq.rgb;
    vec3 e = eq.rgb;
    vec3 f = fq.rgb;
    vec3 h = hq.rgb;

    // Min and max of ring.
    vec3 mn4 = min(min(b, d), min(f, h));
    vec3 mx4 = max(max(b, d), max(f, h));
    // Immediate constants for peak range: peakC = (1.0, -1.0 * 4.0).
    // Limiters, these need to be high precision RCPs (reference).
    vec3 hitMin = min(mn4, e) * utRcpGuard(4.0 * mx4);
    vec3 hitMax = (vec3(1.0) - max(mx4, e)) * utRcpGuard(4.0 * mn4 - 4.0);
    vec3 lobe3 = max(-hitMin, hitMax);
    float lobe = max(-RCAS_LIMIT,
            min(max(max(lobe3.r, lobe3.g), lobe3.b), 0.0)) * SHARPNESS;
    // Resolve (APrxMedRcpF1 in the reference; 4*lobe+1 is in
    // [0.25, 1] by construction, so an exact reciprocal is safe).
    float rcpL = 1.0 / (4.0 * lobe + 1.0);
    vec3 pix = (lobe * b + lobe * d + lobe * h + lobe * f + e) * rcpL;
    fragColor = vec4(pix, eq.a);
}
