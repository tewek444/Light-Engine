package me.tewek.lightengine.client.voxy;

import me.tewek.lightengine.Compat;
import me.tewek.lightengine.Config;
import me.tewek.lightengine.LightEngine;
import me.tewek.lightengine.LightProfileRegistry;
import me.tewek.lightengine.lightfield.ChromaTint;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.Level;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL30C;
import org.lwjgl.opengl.GL43;
import org.lwjgl.opengl.GL45C;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

/**
 * GPU emitter grid for Voxy colored LOD lighting.
 *
 * <p>Builds a sparse spatial hash over 32x32x32-block cells: each cell lists
 * every colored emitter whose {@code radius + margin} box touches the cell.
 * The flat word buffer is uploaded as an SSBO (binding 6) and read by the
 * patched Voxy vertex shader (see {@link VoxyShaderPatch}). The grid is
 * world-anchored, so moving the camera never requires a rebuild; only emitter
 * or header changes do.</p>
 *
 * <p>Layout, hash function and key packing must match the GLSL side.</p>
 */
final class VoxyGpuGrid {
    private VoxyGpuGrid() {
    }

    private static final int BINDING = 6;
    private static final int MAGIC = 0x4C4531;
    private static final int HEADER_WORDS = 8;
    private static final int CELL_WORDS = 4;
    private static final int EMITTER_WORDS = 8;
    private static final int CELL_SIZE = 32;
    private static final int MARGIN = 4;
    private static final int MAX_EMITTERS = 32768;
    private static final int MAX_SLOTS = 1 << 19;
    private static final long REBUILD_INTERVAL_NS = 150_000_000L;

    private static volatile boolean disabled;

    private static int bufferId;
    private static int[] words;
    private static long builtStamp = Long.MIN_VALUE;
    private static float builtStrength = -1.0F;
    private static boolean builtActive;
    private static long lastBuildNs;
    private static Object builtLevel;
    private static boolean cachedShaderActive;
    private static long lastShaderCheckNs;
    private static boolean loggedGridActive;

    private static final class Src {
        int x;
        int y;
        int z;
        int radius;
        float lr;
        float lg;
        float lb;
    }

    /** Called from Voxy's section renderer right before the terrain draw. */
    static synchronized void bind() {
        if (disabled) {
            return;
        }
        try {
            Minecraft mc = Minecraft.getInstance();
            Level level = mc == null ? null : mc.level;
            boolean changed = false;
            if (level != builtLevel) {
                builtLevel = level;
                changed = true;
            }
            if (level != null) {
                VoxyEmitterStore.ensureLevel(level);
            }
            long now = System.nanoTime();
            if (now - lastShaderCheckNs > 250_000_000L) {
                lastShaderCheckNs = now;
                cachedShaderActive = Compat.isShaderPipelineActive();
            }
            boolean active = level != null && computeActive();
            float strength = active ? Config.colorStrength() / 100.0F : 0.0F;
            long stamp = VoxyEmitterStore.stamp();
            boolean headerChanged = changed || active != builtActive || strength != builtStrength;
            boolean stampChanged = stamp != builtStamp;
            boolean need = bufferId == 0 || words == null || headerChanged
                    || (stampChanged && now - lastBuildNs >= REBUILD_INTERVAL_NS);
            if (need) {
                words = buildWords(strength, active ? stamp : Long.MIN_VALUE, level);
                builtStamp = stamp;
                builtActive = active;
                builtStrength = strength;
                lastBuildNs = now;
                if (words[0] == MAGIC && !loggedGridActive) {
                    loggedGridActive = true;
                    LightEngine.LOGGER.info("Voxy LOD colored grid active ({} emitters)", words[6]);
                }
                if (bufferId == 0) {
                    bufferId = GL45C.glCreateBuffers();
                }
                GL45C.glNamedBufferData(bufferId, words, GL15.GL_DYNAMIC_DRAW);
            }
            GL30C.glBindBufferBase(GL43.GL_SHADER_STORAGE_BUFFER, BINDING, bufferId);
        } catch (Throwable t) {
            disabled = true;
            LightEngine.LOGGER.warn("Voxy colored-light GPU grid failed; disabling Voxy LOD color", t);
        }
    }

    static synchronized void invalidate() {
        builtActive = false;
        builtStrength = -1.0F;
        builtStamp = Long.MIN_VALUE;
        lastBuildNs = 0L;
    }

    private static boolean computeActive() {
        if (!VoxyEmitterStore.isActive()) {
            return false;
        }
        if (!LightProfileRegistry.isEnabled() || LightProfileRegistry.isEmpty()) {
            return false;
        }
        if (cachedShaderActive) {
            return false;
        }
        return Config.colorStrength() > 0;
    }

    private static int[] disabledWords() {
        return new int[HEADER_WORDS];
    }

    private static int hash(int lo, int hi) {
        int h = (lo * 0x9E3779B1) ^ (hi * 0x85EBCA77);
        h ^= h >>> 16;
        h *= 0x7FEB352D;
        h ^= h >>> 15;
        h *= 0x846CA68B;
        h ^= h >>> 16;
        return h;
    }

    private static void addSrc(List<Src> out, int x, int y, int z, int radius,
                               float lr, float lg, float lb) {
        if (radius <= 0) {
            return;
        }
        Src s = new Src();
        s.x = x;
        s.y = y;
        s.z = z;
        s.radius = radius;
        s.lr = lr;
        s.lg = lg;
        s.lb = lb;
        out.add(s);
    }

    private static List<Src> collectEmitters(Level level, Minecraft mc) {
        List<Src> out = new ArrayList<>();
        try {
            for (ConcurrentHashMap<Long, VoxyEmitterStore.Entry> section : VoxyEmitterStore.sections()) {
                for (VoxyEmitterStore.Entry e : section.values()) {
                    if (e != null) {
                        addSrc(out, e.x(), e.y(), e.z(), e.radius(), e.lr(), e.lg(), e.lb());
                    }
                }
            }
        } catch (Exception ignored) {
        }
        try {
            List<ChromaTint.Snapshot> scaled = new ArrayList<>();
            ChromaTint.collectSnapshots(level, scaled);
            for (ChromaTint.Snapshot s : scaled) {
                addSrc(out, s.x(), s.y(), s.z(), s.radius(), s.lr(), s.lg(), s.lb());
            }
        } catch (Exception ignored) {
        }
        if (out.size() > MAX_EMITTERS) {
            double cx = 0.0;
            double cz = 0.0;
            if (mc != null && mc.player != null) {
                cx = mc.player.getX();
                cz = mc.player.getZ();
            }
            final double fx = cx;
            final double fz = cz;
            out.sort(Comparator.comparingDouble(s -> {
                double dx = s.x - fx;
                double dz = s.z - fz;
                return dx * dx + dz * dz;
            }));
            out = new ArrayList<>(out.subList(0, MAX_EMITTERS));
        }
        return out;
    }

    private static int[] buildWords(float strength, long stamp, Level level) {
        if (strength <= 0.0F) {
            return disabledWords();
        }
        Minecraft mc = Minecraft.getInstance();
        List<Src> emitters = collectEmitters(level, mc);
        if (emitters.isEmpty()) {
            return disabledWords();
        }

        // Primitive open-addressing map cellKey -> cellId, plus per-cell entry lists.
        int tableSize = 1024;
        while (tableSize < emitters.size() * 8 && tableSize < MAX_SLOTS) {
            tableSize <<= 1;
        }
        int[] table = new int[tableSize];
        long[] keys = new long[1024];
        int[] heads = new int[1024];
        int cellCount = 0;
        int maxCells = Math.min(MAX_SLOTS / 2, tableSize * 7 / 8);

        int[] entryEmitter = new int[4096];
        int[] entryNext = new int[4096];
        int entryCount = 0;
        boolean full = false;

        for (int ei = 0; ei < emitters.size() && !full; ei++) {
            Src e = emitters.get(ei);
            int r = e.radius + MARGIN;
            int x0 = Math.floorDiv(e.x - r, CELL_SIZE);
            int x1 = Math.floorDiv(e.x + r, CELL_SIZE);
            int y0 = Math.floorDiv(e.y - r, CELL_SIZE);
            int y1 = Math.floorDiv(e.y + r, CELL_SIZE);
            int z0 = Math.floorDiv(e.z - r, CELL_SIZE);
            int z1 = Math.floorDiv(e.z + r, CELL_SIZE);
            for (int cx = x0; cx <= x1 && !full; cx++) {
                for (int cy = y0; cy <= y1 && !full; cy++) {
                    for (int cz = z0; cz <= z1; cz++) {
                        int c0 = cx & 0x1FFFFF;
                        int c1 = cy & 0x1FFFFF;
                        int c2 = cz & 0x1FFFFF;
                        int keyLo = c0 | (c1 << 21);
                        int keyHi = (c1 >>> 11) | (c2 << 10);
                        long key = ((long) keyHi << 32) | (keyLo & 0xFFFFFFFFL);
                        int slot = hash(keyLo, keyHi) & (tableSize - 1);
                        int cellId = -1;
                        while (true) {
                            int v = table[slot];
                            if (v == 0) {
                                if (cellCount >= maxCells) {
                                    full = true;
                                    break;
                                }
                                if (cellCount == keys.length) {
                                    int n = keys.length * 2;
                                    keys = java.util.Arrays.copyOf(keys, n);
                                    heads = java.util.Arrays.copyOf(heads, n);
                                }
                                cellId = cellCount++;
                                keys[cellId] = key;
                                heads[cellId] = -1;
                                table[slot] = cellId + 1;
                                break;
                            }
                            if (keys[v - 1] == key) {
                                cellId = v - 1;
                                break;
                            }
                            slot = (slot + 1) & (tableSize - 1);
                        }
                        if (full) {
                            break;
                        }
                        if (entryCount == entryEmitter.length) {
                            int n = entryEmitter.length * 2;
                            entryEmitter = java.util.Arrays.copyOf(entryEmitter, n);
                            entryNext = java.util.Arrays.copyOf(entryNext, n);
                        }
                        entryEmitter[entryCount] = ei;
                        entryNext[entryCount] = heads[cellId];
                        heads[cellId] = entryCount;
                        entryCount++;
                    }
                }
            }
        }
        if (cellCount == 0) {
            return disabledWords();
        }

        int slotCount = 64;
        while (slotCount < cellCount * 2 && slotCount < MAX_SLOTS) {
            slotCount <<= 1;
        }
        int entriesOffset = HEADER_WORDS + slotCount * CELL_WORDS;
        int emittersOffset = entriesOffset + entryCount;
        int[] w = new int[emittersOffset + emitters.size() * EMITTER_WORDS];
        w[0] = MAGIC;
        w[1] = slotCount - 1;
        w[2] = slotCount;
        w[3] = Float.floatToRawIntBits(strength);
        w[4] = entriesOffset;
        w[5] = emittersOffset;
        w[6] = emitters.size();
        w[7] = 0;

        int mask = slotCount - 1;
        int cursor = 0;
        for (int c = 0; c < cellCount; c++) {
            long key = keys[c];
            int keyLo = (int) key;
            int keyHi = (int) (key >>> 32);
            int start = cursor;
            int cnt = 0;
            for (int en = heads[c]; en != -1; en = entryNext[en]) {
                w[entriesOffset + cursor++] = entryEmitter[en];
                cnt++;
            }
            int slot = hash(keyLo, keyHi) & mask;
            while (w[HEADER_WORDS + slot * CELL_WORDS + 3] != 0) {
                slot = (slot + 1) & mask;
            }
            int base = HEADER_WORDS + slot * CELL_WORDS;
            w[base] = keyLo;
            w[base + 1] = keyHi;
            w[base + 2] = start;
            w[base + 3] = cnt;
        }
        for (int ei = 0; ei < emitters.size(); ei++) {
            Src e = emitters.get(ei);
            int b = emittersOffset + ei * EMITTER_WORDS;
            w[b] = e.x;
            w[b + 1] = e.y;
            w[b + 2] = e.z;
            w[b + 3] = e.radius;
            w[b + 4] = Float.floatToRawIntBits(e.lr);
            w[b + 5] = Float.floatToRawIntBits(e.lg);
            w[b + 6] = Float.floatToRawIntBits(e.lb);
            w[b + 7] = 0;
        }
        return w;
    }
}
