package me.tewek.lightengine.mixin.voxy;

import me.tewek.lightengine.client.voxy.VoxyCompat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Binds Light Engine's emitter-grid SSBO (binding 6) right after Voxy's
 * section renderer sets up its per-pass buffers (atlas, lightmap, depth),
 * so the patched terrain vertex shader always has fresh grid data bound.
 * Zero-argument injector handler: no Voxy types in the signature.
 */
@Pseudo
@Mixin(targets = "me.cortex.voxy.client.core.rendering.section.backend.mdic.MDICSectionRenderer", remap = false)
public abstract class VoxySectionRendererMixin {
    @Inject(method = "bindRenderingBuffers", at = @At("TAIL"), remap = false, require = 0)
    private void lightengine$voxyBind(CallbackInfo ci) {
        try {
            VoxyCompat.bind();
        } catch (Throwable ignored) {
        }
    }
}
