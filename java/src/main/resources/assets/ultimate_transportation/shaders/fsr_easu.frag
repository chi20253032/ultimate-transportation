#version 330 core
// =====================================================================
// FSR 1 EASU (Edge-Adaptive Spatial Upsampling) — GLSL port of AMD's
// FidelityFX Super Resolution 1, ffx_fsr1.h (FsrEasuF, 32-bit float
// path), from GPUOpen-Effects/FidelityFX-FSR.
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
// Port notes (deliberate, documented deviations from the header):
//  - The header fetches the 12 taps with three textureGather calls
//    (GLSL 4.00). This port targets GLSL 3.30 (the game's OpenGL 3.3
//    context), so each tap is fetched individually with texelFetch at
//    exactly the texel offsets the gather layout and the FsrEasuTapF
//    call sites define. The filter math is transcribed verbatim.
//  - Tap offsets are applied in GL texel space. EASU is symmetric
//    under image flips (the direction vector is derived from the
//    image itself and rotates the taps consistently), so operating in
//    framebuffer orientation yields the identical filter.
//  - The A-library low-precision approximations (APrxLoRcpF1,
//    APrxLoRsqF1) are replaced by exact arithmetic with an epsilon
//    guard where the approximation's finiteness at 0 was load-bearing
//    (zero gradient). Results differ from the reference by less than
//    the approximation error of the reference itself.
// =====================================================================
uniform sampler2D uInput;
// FsrEasuCon output (con0): xy = inputViewport/output size,
// zw = 0.5*inputViewport/output - 0.5. (con1..con3 only position the
// gather footprints in the reference; texelFetch does not need them.)
uniform vec4 uCon0;
uniform ivec2 uInputSize;

in vec2 vUv;
out vec4 fragColor;

float utRcp(float x) { return 1.0 / max(x, 1e-8); }

// Tap fetch with clamp-to-edge (the reference relies on the sampler's
// clamp mode for its gather footprint; texelFetch does not clamp).
vec3 utTap(ivec2 p) {
    ivec2 c = clamp(p, ivec2(0), uInputSize - ivec2(1));
    return texelFetch(uInput, c, 0).rgb;
}

float utAlpha(ivec2 p) {
    ivec2 c = clamp(p, ivec2(0), uInputSize - ivec2(1));
    return texelFetch(uInput, c, 0).a;
}

// Simplest multi-channel approximate luma (luma times 2), as in the
// reference: L = B*0.5 + (R*0.5 + G).
float utLuma(vec3 c) { return c.b * 0.5 + (c.r * 0.5 + c.g); }

// FsrEasuTapF, transcribed.
void easuTap(inout vec3 aC, inout float aW, vec2 off, vec2 dir, vec2 len,
             float lob, float clp, vec3 c) {
    vec2 v;
    v.x = off.x * dir.x + off.y * dir.y;
    v.y = off.x * (-dir.y) + off.y * dir.x;
    v *= len;
    float d2 = v.x * v.x + v.y * v.y;
    d2 = min(d2, clp);
    float wB = (2.0 / 5.0) * d2 - 1.0;
    float wA = lob * d2 - 1.0;
    wB *= wB;
    wA *= wA;
    wB = (25.0 / 16.0) * wB - (25.0 / 16.0 - 1.0);
    float w = wB * wA;
    aC += c * w;
    aW += w;
}

// FsrEasuSetF, transcribed. (biS/biT/biU/biV select the bilinear weight.)
void easuSet(inout vec2 dir, inout float len, vec2 pp,
             bool biS, bool biT, bool biU, bool biV,
             float lA, float lB, float lC, float lD, float lE) {
    float w = 0.0;
    if (biS) w = (1.0 - pp.x) * (1.0 - pp.y);
    if (biT) w = pp.x * (1.0 - pp.y);
    if (biU) w = (1.0 - pp.x) * pp.y;
    if (biV) w = pp.x * pp.y;
    // Direction is the '+' diff; length from gradient reversal.
    float dc = lD - lC;
    float cb = lC - lB;
    float lenX = max(abs(dc), abs(cb));
    lenX = utRcp(lenX);
    float dirX = lD - lB;
    dir.x += dirX * w;
    lenX = clamp(abs(dirX) * lenX, 0.0, 1.0);
    lenX *= lenX;
    len += lenX * w;
    float ec = lE - lC;
    float ca = lC - lA;
    float lenY = max(abs(ec), abs(ca));
    lenY = utRcp(lenY);
    float dirY = lE - lA;
    dir.y += dirY * w;
    lenY = clamp(abs(dirY) * lenY, 0.0, 1.0);
    lenY *= lenY;
    len += lenY * w;
}

void main() {
    ivec2 ip = ivec2(gl_FragCoord.xy);
    // Get position of 'f' (FsrEasuF).
    vec2 pp = vec2(ip) * uCon0.xy + uCon0.zw;
    vec2 fp = floor(pp);
    pp -= fp;
    ivec2 f = ivec2(fp);

    // 12-tap kernel.
    //    b c
    //  e f g h
    //  i j k l
    //    n o
    vec3 bC = utTap(f + ivec2( 0, -1));
    vec3 cC = utTap(f + ivec2( 1, -1));
    vec3 eC = utTap(f + ivec2(-1,  0));
    vec3 fC = utTap(f + ivec2( 0,  0));
    vec3 gC = utTap(f + ivec2( 1,  0));
    vec3 hC = utTap(f + ivec2( 2,  0));
    vec3 iC = utTap(f + ivec2(-1,  1));
    vec3 jC = utTap(f + ivec2( 0,  1));
    vec3 kC = utTap(f + ivec2( 1,  1));
    vec3 lC = utTap(f + ivec2( 2,  1));
    vec3 nC = utTap(f + ivec2( 0,  2));
    vec3 oC = utTap(f + ivec2( 1,  2));

    float bL = utLuma(bC);
    float cL = utLuma(cC);
    float eL = utLuma(eC);
    float fL = utLuma(fC);
    float gL = utLuma(gC);
    float hL = utLuma(hC);
    float iL = utLuma(iC);
    float jL = utLuma(jC);
    float kL = utLuma(kC);
    float lL = utLuma(lC);
    float nL = utLuma(nC);
    float oL = utLuma(oC);

    // Accumulate direction and length for bilinear interpolation.
    vec2 dir = vec2(0.0);
    float len = 0.0;
    easuSet(dir, len, pp, true,  false, false, false, bL, eL, fL, gL, jL);
    easuSet(dir, len, pp, false, true,  false, false, cL, fL, gL, hL, kL);
    easuSet(dir, len, pp, false, false, true,  false, fL, iL, jL, kL, nL);
    easuSet(dir, len, pp, false, false, false, true,  gL, jL, kL, lL, oL);

    // Normalize with approximation, and cleanup close to zero.
    vec2 dir2 = dir * dir;
    float dirR = dir2.x + dir2.y;
    bool zro = dirR < (1.0 / 32768.0);
    dirR = inversesqrt(max(dirR, 1e-12));
    dirR = zro ? 1.0 : dirR;
    dir.x = zro ? 1.0 : dir.x;
    dir *= dirR;
    // Transform from {0 to 2} to {0 to 1} range, and shape with square.
    len = len * 0.5;
    len *= len;
    // Stretch kernel {1.0 vert|horz, to sqrt(2.0) on diagonal}.
    float stretch = (dir.x * dir.x + dir.y * dir.y)
            * utRcp(max(abs(dir.x), abs(dir.y)));
    // Anisotropic length after rotation.
    vec2 len2 = vec2(1.0 + (stretch - 1.0) * len, 1.0 - 0.5 * len);
    // Based on the amount of 'edge', the window shifts from
    // +/-{sqrt(2.0) to slightly beyond 2.0}.
    float lob = 0.5 + ((1.0 / 4.0 - 0.04) - 0.5) * len;
    // Set distance^2 clipping point to the end of the adjustable window.
    float clp = utRcp(lob);

    // Accumulation mixed with min/max of 4 nearest (f, g, j, k).
    vec3 min4 = min(min(fC, gC), min(jC, kC));
    vec3 max4 = max(max(fC, gC), max(jC, kC));
    vec3 aC = vec3(0.0);
    float aW = 0.0;
    easuTap(aC, aW, vec2( 0.0, -1.0) - pp, dir, len2, lob, clp, bC); // b
    easuTap(aC, aW, vec2( 1.0, -1.0) - pp, dir, len2, lob, clp, cC); // c
    easuTap(aC, aW, vec2(-1.0,  1.0) - pp, dir, len2, lob, clp, iC); // i
    easuTap(aC, aW, vec2( 0.0,  1.0) - pp, dir, len2, lob, clp, jC); // j
    easuTap(aC, aW, vec2( 0.0,  0.0) - pp, dir, len2, lob, clp, fC); // f
    easuTap(aC, aW, vec2(-1.0,  0.0) - pp, dir, len2, lob, clp, eC); // e
    easuTap(aC, aW, vec2( 1.0,  1.0) - pp, dir, len2, lob, clp, kC); // k
    easuTap(aC, aW, vec2( 2.0,  1.0) - pp, dir, len2, lob, clp, lC); // l
    easuTap(aC, aW, vec2( 2.0,  0.0) - pp, dir, len2, lob, clp, hC); // h
    easuTap(aC, aW, vec2( 1.0,  0.0) - pp, dir, len2, lob, clp, gC); // g
    easuTap(aC, aW, vec2( 1.0,  2.0) - pp, dir, len2, lob, clp, oC); // o
    easuTap(aC, aW, vec2( 0.0,  2.0) - pp, dir, len2, lob, clp, nC); // n

    // Normalize and dering.
    vec3 pix = min(max4, max(min4, aC * utRcp(aW)));
    // EASU filters RGB only in the reference; alpha passes through
    // from the center tap (framebuffer alpha is 1 in practice).
    fragColor = vec4(pix, utAlpha(f));
}
