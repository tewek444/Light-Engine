package me.tewek.lightengine.client.voxy;

import me.tewek.lightengine.LightEngine;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunkSection;

import java.lang.reflect.Field;

/**
 * Bridge called from the soft mixin on Voxy's {@code VoxelIngestService} to
 * feed newly ingested 16^3 sections into {@link VoxyEmitterStore}.
 *
 * <p>Runs right after Voxy's ingest worker pops a task, with that exact task
 * object. The task is Voxy's private {@code IngestSection} record, kept as
 * {@code Object} so Light Engine has no compile/runtime reference to Voxy
 * classes; its fields are read via reflection, resolved once.</p>
 */
public final class VoxyIngestHook {
    private VoxyIngestHook() {
    }

    private static volatile boolean disabled;
    private static volatile boolean resolved;
    private static volatile boolean loggedActive;
    private static volatile Field fieldCx;
    private static volatile Field fieldCy;
    private static volatile Field fieldCz;
    private static volatile Field fieldSection;

    /** @param task the {@code VoxelIngestService.IngestSection} popped by the worker */
    public static void onTask(Object task) {
        if (disabled || task == null) {
            return;
        }
        try {
            if (!resolved) {
                resolve(task.getClass());
            }
            Field fSection = fieldSection;
            Field fCx = fieldCx;
            Field fCy = fieldCy;
            Field fCz = fieldCz;
            if (fSection == null || fCx == null || fCy == null || fCz == null) {
                return;
            }
            Object rawSection = fSection.get(task);
            if (!(rawSection instanceof LevelChunkSection section)) {
                return;
            }
            int cx = fCx.getInt(task);
            int cy = fCy.getInt(task);
            int cz = fCz.getInt(task);
            Minecraft mc = Minecraft.getInstance();
            Level level = mc == null ? null : mc.level;
            if (level == null || !level.isClientSide()) {
                return;
            }
            VoxyEmitterStore.markActive();
            if (!loggedActive) {
                loggedActive = true;
                LightEngine.LOGGER.info("Voxy LOD ingest hook active (chunk-section emitter scan)");
            }
            VoxyEmitterStore.scanSection(level, cx, cy, cz, section);
        } catch (Throwable t) {
            disabled = true;
            LightEngine.LOGGER.warn("Voxy colored-light ingest hook failed; disabling it for this session", t);
        }
    }

    private static synchronized void resolve(Class<?> taskClass) {
        if (resolved) {
            return;
        }
        resolved = true;
        try {
            fieldCx = findField(taskClass, "cx");
            fieldCy = findField(taskClass, "cy");
            fieldCz = findField(taskClass, "cz");
            fieldSection = findField(taskClass, "section");
            if (fieldCx == null || fieldCy == null || fieldCz == null || fieldSection == null) {
                fieldCx = null;
                fieldCy = null;
                fieldCz = null;
                fieldSection = null;
                LightEngine.LOGGER.info("Voxy ingest task layout not recognized ({}); LOD colored light uses scanned chunks only",
                        taskClass.getName());
            }
        } catch (Throwable t) {
            fieldCx = null;
            fieldCy = null;
            fieldCz = null;
            fieldSection = null;
            LightEngine.LOGGER.info("Voxy ingest task layout not recognized; LOD colored light uses scanned chunks only");
        }
    }

    private static Field findField(Class<?> cls, String name) {
        for (Class<?> c = cls; c != null && c != Object.class; c = c.getSuperclass()) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                return f;
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // try the next name / superclass
            }
        }
        return null;
    }
}
