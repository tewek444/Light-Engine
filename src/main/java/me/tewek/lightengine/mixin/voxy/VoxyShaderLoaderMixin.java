package me.tewek.lightengine.mixin.voxy;

import me.tewek.lightengine.client.voxy.VoxyCompat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Voxy colored-LOD compat (client only, optional).
 *
 * <p>Voxy's non-shader-pack terrain pipeline samples the vanilla lightmap
 * once per quad in its vertex shader; Light Engine's colored light never
 * reaches it. This pseudo-mixin intercepts Voxy's shader source loader and,
 * for the terrain quad vertex shader only, replaces that lightmap read with
 * a colored solve evaluated from the emitter-grid SSBO (see
 * {@code me.tewek.lightengine.client.voxy.VoxyShaderPatch}).</p>
 *
 * <p>Pseudo-mixin with only JDK types in the handler signature so absent
 * Voxy or NeoForge reobfuscation can never fail class loading.</p>
 */
@Pseudo
@Mixin(targets = "me.cortex.voxy.client.core.gl.shader.ShaderLoader", remap = false)
public abstract class VoxyShaderLoaderMixin {
    static {
        try {
            me.tewek.lightengine.LightEngine.LOGGER.info(
                    "LightEngine VoxyShaderLoaderMixin active (Voxy colored LOD lighting)");
        } catch (Throwable ignored) {
        }
    }

    @Inject(method = "parse", at = @At("RETURN"), cancellable = true, remap = false, require = 0)
    private static void lightengine$voxyShader(String id, CallbackInfoReturnable<String> cir) {
        try {
            cir.setReturnValue(VoxyCompat.patchVertexShader(id, cir.getReturnValue()));
        } catch (Throwable ignored) {
        }
    }
}
