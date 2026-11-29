package com.ludwici.cobblewatchcore.weather;

import com.google.gson.JsonElement;
import com.mojang.serialization.JsonOps;
import com.ourstory.osweather.climate.ClimateProfile;
import com.ourstory.osweather.simulation.CellKey;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.resources.RegistryOps;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.core.Holder;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.biome.Biome;

import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Map;

public final class CellClimate {

    private static final int SAMPLE_HEIGHT = 80;
    private static final int MAX_CACHED_CELLS = 16384;
    private static final int MAX_CACHED_LOCAL_NODES = 32768;
    private static final int LOCAL_GRID = 4;
    private static final int LOCAL_SAMPLE_STEP = 8;
    private static final int[] LOCAL_SAMPLE_WEIGHTS = {1, 2, 3, 2, 1};
    private static final Map<Long, LocalClimate> LOCAL_CLIMATES = new LinkedHashMap<>(256, 0.75F, true);
    private static final Map<CellKey, ClimateProfile> CELLS = new LinkedHashMap<>(256, 0.75F, true);
    private static final Map<ClimateProfile, CellProperties> PROPERTIES = new IdentityHashMap<>();
    private static final Map<Biome, BiomeProperties> BIOMES = new IdentityHashMap<>();
    private static final int[] SAMPLE_OFFSETS = {-48, -24, 0, 24, 48};
    private static final TagKey<Biome> DESERT = tag("c:is_desert");
    private static final TagKey<Biome> BADLANDS = tag("minecraft:is_badlands");
    private static final TagKey<Biome> COMMON_BADLANDS = tag("c:is_badlands");
    private static final TagKey<Biome> SWAMP = tag("c:is_swamp");
    private static final TagKey<Biome> BEACH = tag("minecraft:is_beach");
    private static final TagKey<Biome> OCEAN = tag("minecraft:is_ocean");
    private static final TagKey<Biome> RIVER = tag("minecraft:is_river");
    private static final TagKey<Biome> JUNGLE = tag("minecraft:is_jungle");
    private static volatile MinecraftServer server;

    private CellClimate() {
    }

    public static void register() {
        ServerLifecycleEvents.SERVER_STARTING.register(value -> {
            CELLS.clear();
            PROPERTIES.clear();
            BIOMES.clear();
            LOCAL_CLIMATES.clear();
            server = value;
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(value -> {
            server = null;
            CELLS.clear();
            PROPERTIES.clear();
            BIOMES.clear();
            LOCAL_CLIMATES.clear();
        });
    }

    public static ClimateProfile sample(CellKey key, ClimateProfile fallback) {
        MinecraftServer current = server;
        if (current == null || !current.isSameThread()) {
            return fallback;
        }
        ServerLevel level = current.overworld();
        if (level == null) {
            return fallback;
        }
        ClimateProfile cached = CELLS.get(key);
        if (cached != null) {
            return cached;
        }
        int centerX = key.x() * 128 + 64;
        int centerZ = key.z() * 128 + 64;
        float temperature = 0.0F;
        float downfall = 0.0F;
        float forestWeight = 0.0F;
        int sandy = 0;
        int cold = 0;
        int count = 0;
        for (int dx : SAMPLE_OFFSETS) {
            for (int dz : SAMPLE_OFFSETS) {
                Holder<Biome> biome = level.getUncachedNoiseBiome(centerX + dx, SAMPLE_HEIGHT / 4, centerZ + dz);
                BiomeProperties properties = biomeProperties(level, biome);
                temperature += properties.temperature();
                downfall += properties.downfall();
                forestWeight += ForestClimate.weight(biome);
                if (properties.sandy()) {
                    sandy++;
                }
                if (properties.cold()) {
                    cold++;
                }
                count++;
            }
        }
        ClimateProfile result = ClimateProfile.classify(temperature / count, downfall / count, SAMPLE_HEIGHT);
        long seed = level.getSeed() ^ ((long) key.x() * 0x9E3779B97F4A7C15L) ^ ((long) key.z() * 0xD1B54A32D192ED03L);
        PROPERTIES.put(result, new CellProperties(new ForestClimate(forestWeight / count, seed), (float) sandy / count, (float) cold / count));
        CELLS.put(key, result);
        if (CELLS.size() > MAX_CACHED_CELLS) {
            PROPERTIES.remove(CELLS.remove(CELLS.keySet().iterator().next()));
        }
        return result;
    }

    public static ForestClimate forest(ClimateProfile climate) {
        MinecraftServer current = server;
        if (current == null || !current.isSameThread()) {
            return ForestClimate.OPEN;
        }
        CellProperties properties = PROPERTIES.get(climate);
        return properties == null ? ForestClimate.OPEN : properties.forest();
    }

    public static float sandCoverage(ClimateProfile climate) {
        MinecraftServer current = server;
        if (current == null || !current.isSameThread()) {
            return climate.arid() ? 1.0F : 0.0F;
        }
        CellProperties properties = PROPERTIES.get(climate);
        return properties == null ? (climate.arid() ? 1.0F : 0.0F) : properties.sandCoverage();
    }

    public static float coldCoverage(ClimateProfile climate) {
        MinecraftServer current = server;
        if (current == null || !current.isSameThread()) {
            return climate.cold() ? 1.0F : 0.0F;
        }
        CellProperties properties = PROPERTIES.get(climate);
        return properties == null ? (climate.cold() ? 1.0F : 0.0F) : properties.coldCoverage();
    }

    public static float localSand(double x, double z) {
        return localCoverage(x, z, true);
    }

    public static float localCold(double x, double z) {
        return localCoverage(x, z, false);
    }

    private static float localCoverage(double x, double z, boolean sand) {
        MinecraftServer current = server;
        if (current == null || !current.isSameThread() || current.overworld() == null) {
            return -1.0F;
        }
        ServerLevel level = current.overworld();
        int qx = (int) Math.floor(x / 4.0);
        int qz = (int) Math.floor(z / 4.0);
        int gx = Math.floorDiv(qx, LOCAL_GRID) * LOCAL_GRID;
        int gz = Math.floorDiv(qz, LOCAL_GRID) * LOCAL_GRID;
        float fx = (float) ((x / 4.0 - gx) / LOCAL_GRID);
        float fz = (float) ((z / 4.0 - gz) / LOCAL_GRID);
        float coverage = 0.0F;
        for (int dx = 0; dx <= 1; dx++) {
            for (int dz = 0; dz <= 1; dz++) {
                LocalClimate node = localClimate(level, gx + dx * LOCAL_GRID, gz + dz * LOCAL_GRID);
                float spatial = (dx == 0 ? 1.0F - fx : fx) * (dz == 0 ? 1.0F - fz : fz);
                coverage += spatial * (sand ? node.sand() : node.cold());
            }
        }
        return coverage;
    }

    private static LocalClimate localClimate(ServerLevel level, int qx, int qz) {
        long key = ((long) qx << 32) | (qz & 0xFFFFFFFFL);
        LocalClimate cached = LOCAL_CLIMATES.get(key);
        if (cached != null) {
            return cached;
        }
        int total = 0;
        int sandLand = 0;
        int coldLand = 0;
        int sand = 0;
        int cold = 0;
        for (int ix = 0; ix < LOCAL_SAMPLE_WEIGHTS.length; ix++) {
            for (int iz = 0; iz < LOCAL_SAMPLE_WEIGHTS.length; iz++) {
                int dx = (ix - 2) * LOCAL_SAMPLE_STEP;
                int dz = (iz - 2) * LOCAL_SAMPLE_STEP;
                int weight = LOCAL_SAMPLE_WEIGHTS[ix] * LOCAL_SAMPLE_WEIGHTS[iz];
                BiomeProperties properties = biomeProperties(level, level.getUncachedNoiseBiome(qx + dx, SAMPLE_HEIGHT / 4, qz + dz));
                total += weight;
                if (!properties.river()) {
                    sandLand += weight;
                }
                if (!properties.river() || properties.cold()) {
                    coldLand += weight;
                }
                if (properties.sandy()) {
                    sand += weight;
                }
                if (properties.cold()) {
                    cold += weight;
                }
            }
        }
        float minimumLand = total / 3.0F;
        LocalClimate result = new LocalClimate(smoothCoverage(sand / Math.max(minimumLand, sandLand)), smoothCoverage(cold / Math.max(minimumLand, coldLand)));
        LOCAL_CLIMATES.put(key, result);
        if (LOCAL_CLIMATES.size() > MAX_CACHED_LOCAL_NODES) {
            LOCAL_CLIMATES.remove(LOCAL_CLIMATES.keySet().iterator().next());
        }
        return result;
    }

    private static float smoothCoverage(float ratio) {
        float value = Math.max(0.0F, Math.min(1.0F, (ratio - 0.15F) / 0.60F));
        return value * value * (3.0F - 2.0F * value);
    }

    private static BiomeProperties biomeProperties(ServerLevel level, Holder<Biome> holder) {
        return BIOMES.computeIfAbsent(holder.value(), biome -> {
            String path = holder.unwrapKey().map(key -> key.location().getPath()).orElse("");
            boolean river = holder.is(RIVER) || path.equals("river") || path.endsWith("_river");
            boolean wet = holder.is(SWAMP) || holder.is(JUNGLE) || holder.is(OCEAN) || river || path.contains("swamp") || path.contains("mangrove") || path.contains("marsh") || path.contains("bayou") || path.contains("fen") || path.contains("bog") || path.contains("rainforest") || path.contains("river") || path.contains("ocean");
            boolean coast = holder.is(BEACH) || path.contains("beach") || path.contains("shore");
            boolean sandy = !wet && !coast && (holder.is(DESERT) || holder.is(BADLANDS) || holder.is(COMMON_BADLANDS) || path.equals("desert") || path.endsWith("_desert") || path.contains("badlands"));
            float temperature = biome.getBaseTemperature();
            float downfall = readDownfall(level, biome);
            if (wet) {
                downfall = Math.max(downfall, 0.90F);
            } else if (coast) {
                downfall = Math.max(downfall, 0.45F);
            } else if (sandy) {
                downfall = Math.min(downfall, 0.05F);
            }
            return new BiomeProperties(temperature, downfall, sandy, temperature <= 0.15F && biome.hasPrecipitation(), river);
        });
    }

    private static TagKey<Biome> tag(String id) {
        return TagKey.create(Registries.BIOME, ResourceLocation.parse(id));
    }

    private record CellProperties(ForestClimate forest, float sandCoverage, float coldCoverage) {
    }

    private record LocalClimate(float sand, float cold) {
    }

    private record BiomeProperties(float temperature, float downfall, boolean sandy, boolean cold, boolean river) {
    }

    public static float fogTimeWeight() {
        MinecraftServer current = server;
        if (current == null || !current.isSameThread() || current.overworld() == null) {
            return 1.0F;
        }
        long time = Math.floorMod(current.overworld().getDayTime(), 24000L);
        return time >= 13000L || time < 2000L ? 1.15F : 1.0F;
    }

    private static float readDownfall(ServerLevel level, Biome biome) {
        if (!biome.hasPrecipitation()) {
            return 0.04F;
        }
        return Biome.NETWORK_CODEC.encodeStart(RegistryOps.create(JsonOps.INSTANCE, level.registryAccess()), biome)
                .result()
                .filter(JsonElement::isJsonObject)
                .map(value -> value.getAsJsonObject().get("downfall"))
                .filter(value -> value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber())
                .map(JsonElement::getAsFloat)
                .orElse(0.55F);
    }
}
