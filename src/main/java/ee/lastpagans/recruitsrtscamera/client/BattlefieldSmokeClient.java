package ee.lastpagans.recruitsrtscamera.client;

import ee.lastpagans.recruitsrtscamera.RecruitsRTSCameraMod;
import ee.lastpagans.recruitsrtscamera.config.RTSClientConfig;
import ee.lastpagans.recruitsrtscamera.registry.RTSParticles;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/** Bounded client aggregation of nearby black-powder fire into finite haze regions. */
@Mod.EventBusSubscriber(modid = RecruitsRTSCameraMod.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE,
        value = Dist.CLIENT)
public final class BattlefieldSmokeClient {
    private static final Minecraft MC = Minecraft.getInstance();
    private static final int REGION_SIZE = 8;
    private static final int MAX_REGIONS = 96;
    private static final Map<Cell, Region> REGIONS = new HashMap<>();
    private static ClientLevel previousLevel;
    private static long tick;

    private BattlefieldSmokeClient() { }

    /** Called by native muzzle-smoke providers; many shots in one area share one region. */
    public static void record(double x, double y, double z) {
        ClientLevel level = MC.level;
        if (level == null || RTSClientConfig.BATTLEFIELD_SMOKE_ACCUMULATION.get() <= 0.0D) return;
        if (previousLevel != level) reset(level);
        Cell cell = new Cell(floorCell(x), floorCell(y * 0.5D), floorCell(z));
        Region region = REGIONS.get(cell);
        if (region == null) {
            if (REGIONS.size() >= MAX_REGIONS) evictOldest();
            region = new Region(x, y, z, tick);
            REGIONS.put(cell, region);
        }
        region.samples++;
        double weight = 1.0D / Math.min(12, region.samples);
        region.x += (x - region.x) * weight;
        region.y += (y - region.y) * weight;
        region.z += (z - region.z) * weight;
        region.energy = Math.min(24.0D, region.energy
                + RTSClientConfig.BATTLEFIELD_SMOKE_ACCUMULATION.get() * 0.12D);
        region.lastShot = tick;
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        ClientLevel level = MC.level;
        if (level == null) {
            reset(null);
            return;
        }
        if (previousLevel != level) reset(level);
        if (MC.isPaused()) return;
        tick++;
        int lifetime = Math.max(20,
                (int) Math.round(RTSClientConfig.BATTLEFIELD_SMOKE_LIFETIME_SECONDS.get() * 20.0D));
        int emissionWindow = Math.min(200, Math.max(40, lifetime / 3));
        Iterator<Region> iterator = REGIONS.values().iterator();
        while (iterator.hasNext()) {
            Region region = iterator.next();
            long quiet = tick - region.lastShot;
            if (quiet > lifetime || (quiet > emissionWindow && region.energy < 0.05D)) {
                iterator.remove();
                continue;
            }
            if (quiet > emissionWindow || region.energy < 0.05D || tick < region.nextPulse) continue;
            double density = RTSClientConfig.BATTLEFIELD_SMOKE_DENSITY.get();
            int count = Math.min(4, Math.max(0,
                    (int) Math.floor(density * (0.35D + Math.sqrt(region.energy) * 0.28D))));
            region.nextPulse = tick + Math.max(3, 8 - count);
            for (int i = 0; i < count; i++) {
                if (BattlefieldHazeParticle.activeCount()
                        >= RTSClientConfig.BATTLEFIELD_SMOKE_PARTICLE_LIMIT.get()) break;
                spawn(level, region);
                region.energy = Math.max(0.0D, region.energy - 0.18D);
            }
        }
    }

    private static void spawn(ClientLevel level, Region region) {
        double x = region.x + (level.random.nextDouble() - 0.5D) * 6.5D;
        double z = region.z + (level.random.nextDouble() - 0.5D) * 6.5D;
        int ground = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                net.minecraft.util.Mth.floor(x), net.minecraft.util.Mth.floor(z));
        double y = Math.max(ground + 0.20D, Math.min(region.y, ground + 1.4D))
                + 0.15D + level.random.nextDouble() * 0.7D;
        double drift = RTSClientConfig.BATTLEFIELD_SMOKE_DRIFT_SPEED.get() * 0.010D;
        double vx = LivingWindClientCompat.windX() * drift + (level.random.nextDouble() - 0.5D) * 0.0015D;
        double vz = LivingWindClientCompat.windZ() * drift + (level.random.nextDouble() - 0.5D) * 0.0015D;
        level.addParticle(RTSParticles.BATTLEFIELD_HAZE.get(), x, y, z, vx, 0.00025D, vz);
    }

    private static int floorCell(double coordinate) {
        return net.minecraft.util.Mth.floor(coordinate / REGION_SIZE);
    }

    private static void evictOldest() {
        Cell oldest = null;
        long oldestTick = Long.MAX_VALUE;
        for (Map.Entry<Cell, Region> entry : REGIONS.entrySet()) {
            if (entry.getValue().lastShot < oldestTick) {
                oldest = entry.getKey();
                oldestTick = entry.getValue().lastShot;
            }
        }
        if (oldest != null) REGIONS.remove(oldest);
    }

    private static void reset(ClientLevel level) {
        REGIONS.clear();
        previousLevel = level;
        tick = 0L;
        BattlefieldHazeParticle.resetCounter();
    }

    private record Cell(int x, int y, int z) { }

    private static final class Region {
        double x;
        double y;
        double z;
        double energy;
        int samples;
        long lastShot;
        long nextPulse;

        Region(double x, double y, double z, long now) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.lastShot = now;
        }
    }
}
