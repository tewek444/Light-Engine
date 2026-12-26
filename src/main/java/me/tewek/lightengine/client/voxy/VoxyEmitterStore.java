package me.tewek.lightengine.client.voxy;

import me.tewek.lightengine.LightProfileRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Client-side colored-emitter registry for Voxy LODs.
 *
 * <p>Deliberately separate from {@code ChromaTint}: that map drops emitters
 * when a chunk unloads, which is fine for vanilla/Sodium meshes (they only
 * exist for loaded chunks) but kills color on distant LODs that Voxy keeps
 * rendering from its own store. This registry keeps emitters for the whole
 * session (cleared on level change) and is fed from two sources:</p>
 * <ul>
 *   <li>Voxy chunk-section ingest ({@link #scanSection}) — covers chunks
 *       Voxy actually stores, including ones outside vanilla render distance
 *       and re-ingests after block/light changes;</li>
 *   <li>live block changes in loaded chunks ({@link #onBlockChanged}) — so a
 *       placed/removed lamp is known before Voxy re-ingests the section.</li>
 * </ul>
 *
 * <p>Pure data, no GL/Voxy classes: safe to load on any side.</p>
 */
public final class VoxyEmitterStore {
    private VoxyEmitterStore() {
    }

    public record Entry(int x, int y, int z, int radius, float lr, float lg, float lb, BlockState state) {
    }

    private static final float[] SRGB_TO_LINEAR = new float[256];

    static {
        for (int i = 0; i < SRGB_TO_LINEAR.length; i++) {
            double value = i / 255.0;
            SRGB_TO_LINEAR[i] = (float) (value <= 0.04045
                    ? value / 12.92
                    : Math.pow((value + 0.055) / 1.055, 2.4));
        }
    }

    /** Set once a Voxy hook has actually fired; gates unrelated call sites. */
    private static volatile boolean active;

    private static volatile Level activeLevel;
    /** 16^3 chunk-section key -> (block pos key -> emitter). */
    private static final ConcurrentHashMap<Long, ConcurrentHashMap<Long, Entry>> BY_SECTION =
            new ConcurrentHashMap<>();
    private static final AtomicLong STAMP = new AtomicLong();

    public static boolean isActive() {
        return active;
    }

    public static void markActive() {
        active = true;
    }

    public static long stamp() {
        return STAMP.get();
    }

    /** Resets the store when a different level becomes the active one. */
    public static void ensureLevel(Level level) {
        if (level == null) {
            return;
        }
        Level current = activeLevel;
        if (current == level) {
            return;
        }
        synchronized (VoxyEmitterStore.class) {
            if (activeLevel != level) {
                BY_SECTION.clear();
                activeLevel = level;
                STAMP.incrementAndGet();
            }
        }
    }

    public static void drop(Object levelKey) {
        synchronized (VoxyEmitterStore.class) {
            if (levelKey == null || activeLevel == levelKey) {
                BY_SECTION.clear();
                activeLevel = null;
                STAMP.incrementAndGet();
            }
        }
    }

    /** Read-only live view of the section maps for the GPU grid builder. */
    static Iterable<ConcurrentHashMap<Long, Entry>> sections() {
        return BY_SECTION.values();
    }

    private static boolean isColoredEmitter(BlockState state) {
        if (state == null || state.isAir()) {
            return false;
        }
        try {
            return LightProfileRegistry.colorForState(state) >= 0 && state.getLightEmission() > 0;
        } catch (Exception ex) {
            return false;
        }
    }

    private static Entry entryFor(int x, int y, int z, BlockState state) {
        if (!isColoredEmitter(state)) {
            return null;
        }
        try {
            int color = LightProfileRegistry.colorForState(state);
            int radius = Math.min(state.getLightEmission(), LightProfileRegistry.EFFECTIVE_MAX_RADIUS);
            if (color < 0 || radius <= 0) {
                return null;
            }
            return new Entry(x, y, z, radius,
                    SRGB_TO_LINEAR[(color >> 16) & 0xFF],
                    SRGB_TO_LINEAR[(color >> 8) & 0xFF],
                    SRGB_TO_LINEAR[color & 0xFF], state);
        } catch (Exception ex) {
            return null;
        }
    }

    /**
     * Live block-change maintenance, called on the client thread from the
     * chunk block-change funnel.
     */
    public static void onBlockChanged(Level level, BlockPos pos, BlockState newState) {
        if (level == null || pos == null || !level.isClientSide()) {
            return;
        }
        ensureLevel(level);
        Entry fresh = entryFor(pos.getX(), pos.getY(), pos.getZ(), newState);
        long sectionKey = SectionPos.asLong(pos.getX() >> 4, pos.getY() >> 4, pos.getZ() >> 4);
        long posKey = pos.asLong();
        if (fresh != null) {
            ConcurrentHashMap<Long, Entry> section = BY_SECTION.computeIfAbsent(sectionKey,
                    k -> new ConcurrentHashMap<>());
            section.put(posKey, fresh);
            STAMP.incrementAndGet();
        } else {
            ConcurrentHashMap<Long, Entry> section = BY_SECTION.get(sectionKey);
            if (section != null && section.remove(posKey) != null) {
                if (section.isEmpty()) {
                    BY_SECTION.remove(sectionKey, section);
                }
                STAMP.incrementAndGet();
            }
        }
    }

    /** Replaces all emitters of one 16^3 chunk section (Voxy ingest). */
    public static void replaceSection(Level level, int sx, int sy, int sz, List<Entry> entries) {
        if (level == null) {
            return;
        }
        ensureLevel(level);
        long sectionKey = SectionPos.asLong(sx, sy, sz);
        if (entries == null || entries.isEmpty()) {
            if (BY_SECTION.remove(sectionKey) != null) {
                STAMP.incrementAndGet();
            }
            return;
        }
        ConcurrentHashMap<Long, Entry> fresh = new ConcurrentHashMap<>(Math.max(16, entries.size() * 2));
        for (Entry e : entries) {
            if (e != null) {
                fresh.put(BlockPos.asLong(e.x(), e.y(), e.z()), e);
            }
        }
        if (fresh.isEmpty()) {
            if (BY_SECTION.remove(sectionKey) != null) {
                STAMP.incrementAndGet();
            }
            return;
        }
        BY_SECTION.put(sectionKey, fresh);
        STAMP.incrementAndGet();
    }

    /**
     * Scans one 16^3 chunk section (Voxy ingest thread). A palette precheck
     * makes the common no-emitter section a single predicate walk.
     */
    public static void scanSection(Level level, int cx, int cy, int cz, LevelChunkSection section) {
        if (level == null || section == null) {
            return;
        }
        ensureLevel(level);
        List<Entry> found = new ArrayList<>();
        try {
            if (section.maybeHas(VoxyEmitterStore::isColoredEmitter)) {
                int baseX = cx << 4;
                int baseY = cy << 4;
                int baseZ = cz << 4;
                for (int y = 0; y < 16; y++) {
                    for (int z = 0; z < 16; z++) {
                        for (int x = 0; x < 16; x++) {
                            BlockState state = section.getBlockState(x, y, z);
                            if (state.isAir()) {
                                continue;
                            }
                            Entry e = entryFor(baseX + x, baseY + y, baseZ + z, state);
                            if (e != null) {
                                found.add(e);
                            }
                        }
                    }
                }
            }
        } catch (Exception ex) {
            return;
        }
        replaceSection(level, cx, cy, cz, found);
    }

    /**
     * Re-resolves every stored emitter against the current profile registry
     * (profile color/radius edits). Uses the stored BlockState, so it works
     * for emitters of unloaded chunks too.
     */
    public static void rescanProfiles(Level level) {
        if (level == null || level != activeLevel) {
            return;
        }
        boolean changed = false;
        for (Map.Entry<Long, ConcurrentHashMap<Long, Entry>> sectionEntry : BY_SECTION.entrySet()) {
            ConcurrentHashMap<Long, Entry> section = sectionEntry.getValue();
            for (Map.Entry<Long, Entry> ve : section.entrySet()) {
                Entry old = ve.getValue();
                Entry fresh = entryFor(old.x(), old.y(), old.z(), old.state());
                if (fresh == null) {
                    if (section.remove(ve.getKey(), old)) {
                        changed = true;
                    }
                } else if (fresh.radius() != old.radius()
                        || fresh.lr() != old.lr() || fresh.lg() != old.lg() || fresh.lb() != old.lb()) {
                    ve.setValue(fresh);
                    changed = true;
                }
            }
            if (section.isEmpty()) {
                BY_SECTION.remove(sectionEntry.getKey(), section);
            }
        }
        if (changed) {
            STAMP.incrementAndGet();
        }
    }
}
