package me.tewek.lightengine.client.voxy;

import me.tewek.lightengine.LightEngine;

/**
 * Entry points called from the soft Voxy mixins. Kept free of any direct
 * reference to Voxy classes: all integration happens through mixins on
 * Voxy's own class/method names plus the shader source rewrite in
 * {@link VoxyShaderPatch}.
 */
public final class VoxyCompat {
    private VoxyCompat() {
    }

    private static volatile boolean disabled;
    private static volatile boolean shaderPatched;
    private static volatile boolean anchorsMissingLogged;
    private static volatile boolean loggedBind;

    /**
     * Called at the return of Voxy's {@code ShaderLoader.parse(String)}.
     * Returns the (possibly) patched source.
     */
    public static String patchVertexShader(String id, String source) {
        if (disabled || id == null || source == null) {
            return source;
        }
        if (!"voxy:lod/gl46/quads3.vert".equals(id)) {
            return source;
        }
        try {
            if (!VoxyShaderPatch.hasAnchors(source)) {
                if (!anchorsMissingLogged) {
                    anchorsMissingLogged = true;
                    LightEngine.LOGGER.info("Voxy vertex shader layout not recognized; colored light on LODs stays vanilla");
                }
                return source;
            }
            String patched = VoxyShaderPatch.patch(source);
            if (patched != source) {
                if (!shaderPatched) {
                    shaderPatched = true;
                    LightEngine.LOGGER.info("Voxy colored-light compatibility active (LOD hue in vertex shader)");
                }
                VoxyEmitterStore.markActive();
                try {
                    // ShaderLoader.parse runs on the render thread with the GL
                    // context current; bind once here as a safety net even if
                    // the bind-point injector did not land.
                    VoxyGpuGrid.bind();
                } catch (Throwable ignored) {
                }
                return patched;
            }
        } catch (Throwable t) {
            disabled = true;
            LightEngine.LOGGER.warn("Voxy colored-light shader patch failed; disabling it for this session", t);
        }
        return source;
    }

    /** Called at the tail of Voxy's per-pass render buffer setup. */
    public static void bind() {
        if (!disabled) {
            if (!loggedBind) {
                loggedBind = true;
                LightEngine.LOGGER.info("Voxy LOD render hook active (per-frame light grid binding)");
            }
            VoxyGpuGrid.bind();
        }
    }

    public static void dropLevel(Object levelKey) {
        VoxyEmitterStore.drop(levelKey);
        VoxyGpuGrid.invalidate();
    }

    public static boolean isShaderPatched() {
        return shaderPatched;
    }
}
