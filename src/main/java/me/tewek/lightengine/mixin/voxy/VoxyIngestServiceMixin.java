package me.tewek.lightengine.mixin.voxy;

import me.tewek.lightengine.client.voxy.VoxyIngestHook;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.concurrent.ConcurrentLinkedDeque;

/**
 * Feeds Voxy's chunk-section ingest into Light Engine's persistent emitter
 * store, so colored LOD light also covers chunks outside vanilla render
 * distance and refreshes when Voxy re-ingests changed sections.
 *
 * <p>Hooks the task pop at the head of Voxy's worker {@code processJob} and
 * hands the popped task to {@link VoxyIngestHook}, which resolves the private
 * nested record reflectively. Voxy's ingest service can run on several
 * worker threads at once, so the exact popped task is inspected (no queue
 * peeking). Only JDK types ({@link ConcurrentLinkedDeque}, {@code Object})
 * appear in handler signatures, so Light Engine never links Voxy classes.</p>
 */
@Pseudo
@Mixin(targets = "me.cortex.voxy.common.world.service.VoxelIngestService", remap = false)
public abstract class VoxyIngestServiceMixin {
    @Redirect(method = "processJob",
            at = @At(value = "INVOKE",
                    target = "Ljava/util/concurrent/ConcurrentLinkedDeque;pop()Ljava/lang/Object;"),
            remap = false, require = 0)
    private Object lightengine$voxyIngest(ConcurrentLinkedDeque<?> queue) {
        Object task = queue.pop();
        try {
            VoxyIngestHook.onTask(task);
        } catch (Throwable ignored) {
        }
        return task;
    }
}
