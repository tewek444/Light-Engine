package me.tewek.lightengine.client.voxy;

/**
 * Source-level patch for Voxy's terrain vertex shader
 * ({@code voxy:lod/gl46/quads3.vert}).
 *
 * <p>Voxy's non-shader-pack path samples the vanilla lightmap once per quad
 * ({@code getLighting(lighting)} in {@code makeRemainingAttributes}). We keep
 * that pipeline (flat per-quad lighting, vertex/fragment formats untouched)
 * and only replace the single lightmap read with a Light Engine colored read:
 * {@code V} (block+sky) and {@code S} (sky only) come from the live vanilla
 * lightmap texture, the hue/frac pair is evaluated from the emitter grid SSBO
 * using the same model as {@code ChromaTint}, and the result is combined with
 * the same post-gamma formula as {@code LightmapModel.sampleColored}.</p>
 *
 * <p>GLSL and CPU hash/grid layout must stay in sync with
 * {@link VoxyGpuGrid}.</p>
 */
final class VoxyShaderPatch {
    private VoxyShaderPatch() {
    }

    private static final String CALL_SITE = "vec4 tinting = getLighting(lighting);";
    private static final String CALL_REPLACEMENT =
            "vec4 tinting = leVoxyLighting(lighting, model, quad, lodLevel, face);";
    private static final String ANCHOR = "uvec3 makeRemainingAttributes(";

    /**
     * Injects the helper block before {@code makeRemainingAttributes} and
     * redirects its lightmap read. Returns {@code src} unchanged when the
     * anchors are not found (unknown Voxy shader version).
     */
    static String patch(String src) {
        if (src == null) {
            return null;
        }
        if (src.indexOf(CALL_SITE) < 0 || src.indexOf(ANCHOR) < 0) {
            return src;
        }
        String replaced = src.replace(CALL_SITE, CALL_REPLACEMENT);
        int insertAt = replaced.indexOf(ANCHOR);
        if (insertAt < 0) {
            return src;
        }
        return replaced.substring(0, insertAt) + HELPER_GLSL + "\n" + replaced.substring(insertAt);
    }

    static boolean hasAnchors(String src) {
        return src != null && src.indexOf(CALL_SITE) >= 0 && src.indexOf(ANCHOR) >= 0;
    }

    /**
     * Appended to the vertex shader source before {@code makeRemainingAttributes}.
     * Buffer words (see {@link VoxyGpuGrid}):
     * <pre>
     * [0] magic (0x4C4531 when enabled)   [1] cell slot mask
     * [2] slot count                      [3] strength (float bits)
     * [4] entries offset (words)          [5] emitters offset (words)
     * [6] emitter count                   [7] reserved
     * cells:  4 words each [keyLo, keyHi, start, count]; count==0 means empty
     * entries: 1 word each [emitter index]
     * emitter: 8 words [x, y, z, radius, lr, lg, lb, 0] (rgb = linear float bits)
     * </pre>
     */
    private static final String HELPER_GLSL =
            """
            #ifndef PATCHED_SHADER
            layout(std430, binding = 6) readonly buffer LeVoxyChroma {
                uint leChroma[];
            };
            uint leVoxyHash(uint lo, uint hi) {
                uint h = (lo * 0x9E3779B1u) ^ (hi * 0x85EBCA77u);
                h ^= h >> 16;
                h *= 0x7feb352du;
                h ^= h >> 15;
                h *= 0x846ca68bu;
                h ^= h >> 16;
                return h;
            }
            vec4 leVoxyLighting(uint lighting, BlockModel model, Quad rawQuad, uint lodLevel, uint face) {
                vec4 vanilla = getLighting(lighting);
                uint strengthBits = leChroma[3];
                if (leChroma[0] != 0x4C4531u || strengthBits == 0u || (lighting & 0xF0u) == 0u) {
                    return vanilla;
                }
                float actual = float((lighting >> 4) & 0xFu);
                float strength = uintBitsToFloat(strengthBits);
                uvec2 sPos = positionBuffer[gl_BaseInstance];
                ivec3 originCell = getLoDPosition(sPos) << int(lodLevel);
                float lodScale = float(1u << lodLevel);
                uint axis = face >> 1;
                uint faceData = model.faceData[face];
                vec4 faceSize = getFaceSize(faceData);
                float depthOffset = extractFaceIndentation(faceData);
                vec3 quadStart = extractPos(rawQuad) + swizzelDataAxis(axis, vec3(faceSize.xz, mix(depthOffset, 1.0 - depthOffset, float(face & 1u))));
                ivec2 quadSize = extractSize(rawQuad);
                vec3 addin = vec3(faceSize.yw + vec2(quadSize) - 1.0, 0.0);
                vec3 localCenter = (quadStart + 0.5 * swizzelDataAxis(axis, addin)) * lodScale;
                if (axis == 0u) {
                    localCenter.x += (face & 1u) == 1u ? 0.5 * lodScale : -0.5 * lodScale;
                } else if (axis == 1u) {
                    localCenter.y += (face & 1u) == 1u ? 0.5 * lodScale : -0.5 * lodScale;
                } else {
                    localCenter.z += (face & 1u) == 1u ? 0.5 * lodScale : -0.5 * lodScale;
                }
                ivec3 qCell = originCell + ivec3(floor(localCenter / 32.0));
                uint c0 = uint(qCell.x) & 0x1FFFFFu;
                uint c1 = uint(qCell.y) & 0x1FFFFFu;
                uint c2 = uint(qCell.z) & 0x1FFFFFu;
                uint keyLo = c0 | (c1 << 21);
                uint keyHi = (c1 >> 11) | (c2 << 10);
                uint mask = leChroma[1];
                uint slot = leVoxyHash(keyLo, keyHi) & mask;
                uint foundStart = 0u;
                uint foundCount = 0u;
                for (int i = 0; i < 64; i++) {
                    uint base = 8u + slot * 4u;
                    uint cnt = leChroma[base + 3u];
                    if (cnt == 0u) {
                        break;
                    }
                    if (leChroma[base] == keyLo && leChroma[base + 1u] == keyHi) {
                        foundStart = leChroma[base + 2u];
                        foundCount = cnt;
                        break;
                    }
                    slot = (slot + 1u) & mask;
                }
                if (foundCount == 0u) {
                    return vanilla;
                }
                uint entriesOff = leChroma[4];
                uint emittersOff = leChroma[5];
                ivec3 baseWorld = originCell << 5;
                vec3 acc = vec3(0.0);
                float sumW = 0.0;
                float maxEff = 0.0;
                float cap = actual + 1.5;
                for (uint i = 0u; i < foundCount; i++) {
                    uint eIdx = leChroma[entriesOff + foundStart + i];
                    uint eb = emittersOff + eIdx * 8u;
                    int ex = int(leChroma[eb]) - baseWorld.x;
                    int ey = int(leChroma[eb + 1u]) - baseWorld.y;
                    int ez = int(leChroma[eb + 2u]) - baseWorld.z;
                    int er = int(leChroma[eb + 3u]);
                    vec3 diff = vec3(float(ex), float(ey), float(ez)) - localCenter;
                    float d = abs(diff.x) + abs(diff.y) + abs(diff.z);
                    float lvl = float(er) + 2.0 - d;
                    if (lvl <= 0.0) {
                        continue;
                    }
                    float eff = min(lvl, cap);
                    float w = eff * eff;
                    acc += vec3(uintBitsToFloat(leChroma[eb + 4u]), uintBitsToFloat(leChroma[eb + 5u]), uintBitsToFloat(leChroma[eb + 6u])) * w;
                    sumW += w;
                    maxEff = max(maxEff, eff);
                }
                if (sumW <= 0.0) {
                    return vanilla;
                }
                vec3 lin = clamp(acc / sumW, 0.0, 1.0);
                vec3 srgb = mix(lin * 12.92, 1.055 * pow(lin, vec3(1.0 / 2.4)) - 0.055, step(vec3(0.0031308), lin));
                float peak = max(srgb.r, max(srgb.g, srgb.b));
                if (peak <= 1e-4) {
                    return vanilla;
                }
                vec3 hue = srgb / peak;
                float frac = min(1.0, (maxEff + 1.5) / actual) * strength;
                if (frac <= 0.0) {
                    return vanilla;
                }
                vec4 skyOnly = getLighting(lighting & 0x0Fu);
                vec3 delta = max(vanilla.rgb - skyOnly.rgb, vec3(0.0));
                float peakDelta = max(delta.r, max(delta.g, delta.b));
                vec3 target = skyOnly.rgb + delta * (1.0 - frac) + vec3(peakDelta) * hue * frac;
                return vec4(clamp(target, 0.0, 1.0), vanilla.a);
            }
            #endif
            """;
}
