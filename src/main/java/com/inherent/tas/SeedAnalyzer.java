package com.inherent.tas;

import net.minecraft.block.BlockEndPortalFrame;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.WorldServer;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;
import net.minecraft.world.gen.ChunkProviderServer;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Analyzes the world seed on the integrated server:
 *  1. finds the nearest stronghold to the world spawn;
 *  2. rejects the seed if the stronghold is too far;
 *  3. generates the chunks around the stronghold and looks for the end portal frames;
 *  4. the seed is suitable only if all 12 frames hold an eye of ender.
 *
 * The work is split into small steps (one per client tick) so the game does not freeze.
 */
public class SeedAnalyzer {
    /** Radius (in chunks) around the stronghold start that is scanned for the portal. */
    public static final int SCAN_RADIUS = 9;
    private static final int CHUNKS_PER_STEP = 8;

    public static class Result {
        public boolean ok;
        public String reason = "";
        public long seed;
        public BlockPos spawn;
        public BlockPos stronghold;
        public BlockPos portal;
        public int frames;
        public int eyes;
        public double distance;
    }

    private final MinecraftServer server;
    private final int maxDistance;
    private volatile boolean pending;
    private volatile Result result;

    private int phase;
    private WorldServer world;
    private long seed;
    private BlockPos spawn;
    private BlockPos stronghold;
    private double distance;
    private final List<ChunkPos> genList = new ArrayList<>();
    private final List<ChunkPos> scanList = new ArrayList<>();
    private int idx;
    private int frames;
    private int eyes;
    private long sumX, sumY, sumZ;

    /** @param maxDistance maximum horizontal distance spawn -> stronghold (blocks) */
    public SeedAnalyzer(MinecraftServer server, int maxDistance) {
        this.server = server;
        this.maxDistance = maxDistance;
    }

    public Result getResult() {
        return result;
    }

    /** Called every client tick while the analysis is running. */
    public void tick() {
        if (result != null || pending) return;
        pending = true;
        server.addScheduledTask(new Runnable() {
            @Override
            public void run() {
                try {
                    step();
                } catch (Throwable t) {
                    t.printStackTrace();
                    fail("ошибка анализа: " + t);
                } finally {
                    pending = false;
                }
            }
        });
    }

    private void step() {
        if (result != null) return;
        switch (phase) {
            case 0:
                init();
                break;
            case 1:
                generate();
                break;
            case 2:
                scan();
                break;
            default:
                break;
        }
    }

    private void init() {
        world = server.getWorld(0);
        seed = world.getSeed();
        spawn = world.getSpawnPoint();

        if (!world.getWorldInfo().isMapFeaturesEnabled()) {
            fail("в мире выключена генерация структур, крепостей нет");
            return;
        }
        if (!(world.getChunkProvider() instanceof ChunkProviderServer)) {
            fail("не удалось получить генератор мира");
            return;
        }
        BlockPos p = ((ChunkProviderServer) world.getChunkProvider())
                .getNearestStructurePos(world, "Stronghold", spawn, false);
        if (p == null) {
            fail("в этом мире нет крепости (нестандартный тип мира?)");
            return;
        }
        stronghold = p;
        double dx = stronghold.getX() - spawn.getX();
        double dz = stronghold.getZ() - spawn.getZ();
        distance = Math.sqrt(dx * dx + dz * dz);
        if (distance > maxDistance) {
            fail(String.format("крепость слишком далеко: %d блоков от спавна (максимум %d)",
                    (int) distance, maxDistance));
            return;
        }

        final int cx = stronghold.getX() >> 4;
        final int cz = stronghold.getZ() >> 4;
        int r = SCAN_RADIUS;
        for (int x = -r - 1; x <= r + 1; x++) {
            for (int z = -r - 1; z <= r + 1; z++) {
                genList.add(new ChunkPos(cx + x, cz + z));
                if (Math.abs(x) <= r && Math.abs(z) <= r) {
                    scanList.add(new ChunkPos(cx + x, cz + z));
                }
            }
        }
        Comparator<ChunkPos> byDist = new Comparator<ChunkPos>() {
            @Override
            public int compare(ChunkPos a, ChunkPos b) {
                int da = (a.x - cx) * (a.x - cx) + (a.z - cz) * (a.z - cz);
                int db = (b.x - cx) * (b.x - cx) + (b.z - cz) * (b.z - cz);
                return Integer.compare(da, db);
            }
        };
        genList.sort(byDist);
        idx = 0;
        phase = 1;
    }

    private void generate() {
        int n = 0;
        while (idx < genList.size() && n < CHUNKS_PER_STEP) {
            ChunkPos cp = genList.get(idx++);
            world.getChunkFromChunkCoords(cp.x, cp.z);
            n++;
        }
        if (idx >= genList.size()) {
            idx = 0;
            phase = 2;
        }
    }

    private void scan() {
        int n = 0;
        while (idx < scanList.size() && n < 16) {
            ChunkPos cp = scanList.get(idx++);
            scanChunk(world.getChunkFromChunkCoords(cp.x, cp.z), cp);
            n++;
        }
        if (idx >= scanList.size()) {
            finish();
        }
    }

    private void scanChunk(Chunk chunk, ChunkPos cp) {
        ExtendedBlockStorage[] storages = chunk.getBlockStorageArray();
        for (int s = 0; s < storages.length; s++) {
            ExtendedBlockStorage st = storages[s];
            if (st == null || st.isEmpty()) continue;
            int baseY = st.getYLocation();
            if (baseY > 80) continue;
            for (int x = 0; x < 16; x++) {
                for (int y = 0; y < 16; y++) {
                    for (int z = 0; z < 16; z++) {
                        IBlockState state = st.get(x, y, z);
                        if (state.getBlock() == Blocks.END_PORTAL_FRAME) {
                            frames++;
                            if (state.getValue(BlockEndPortalFrame.EYE)) eyes++;
                            sumX += cp.x * 16 + x;
                            sumY += baseY + y;
                            sumZ += cp.z * 16 + z;
                        }
                    }
                }
            }
        }
    }

    private void finish() {
        Result r = new Result();
        r.seed = seed;
        r.spawn = spawn;
        r.stronghold = stronghold;
        r.distance = distance;
        r.frames = frames;
        r.eyes = eyes;
        if (frames > 0) {
            r.portal = new BlockPos(sumX / frames, sumY / frames, sumZ / frames);
        }
        if (frames == 0) {
            r.ok = false;
            r.reason = "портал в ближайшей крепости не найден";
        } else if (frames < 12) {
            r.ok = false;
            r.reason = "портал неполный: найдено только " + frames + " рамок из 12";
        } else if (eyes < frames) {
            r.ok = false;
            r.reason = "портал неполный: глаз Эндера " + eyes + "/" + frames;
        } else {
            r.ok = true;
            r.reason = "портал заполнен " + eyes + "/" + frames + ", крепость в "
                    + (int) distance + " блоках от спавна";
        }
        result = r;
    }

    private void fail(String reason) {
        Result r = new Result();
        r.ok = false;
        r.reason = reason;
        r.seed = seed;
        r.spawn = spawn;
        r.stronghold = stronghold;
        r.distance = distance;
        result = r;
    }
}
