package com.ludwici.cobblewatchcore.weather;

import com.ourstory.osweather.api.weather.AtmosphereSnapshot;
import com.ourstory.osweather.simulation.AtmosphericCell;
import com.ourstory.osweather.simulation.CellKey;
import com.ourstory.osweather.simulation.WeatherEngine;
import com.ourstory.osweather.simulation.WeatherResolver;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Constructor;
import java.lang.reflect.RecordComponent;
import java.util.Arrays;

public final class RegionalWeather {

    private static final Logger LOGGER = LoggerFactory.getLogger("CobblewatchCore/Weather");
    private static final float MIN_REGIONAL_WEIGHT = 0.20F;
    private static final float EXTREME_THRESHOLD = 0.48F;
    private static final int CELL_SIZE = 512;
    private static final SnapshotCopy SNAPSHOTS = SnapshotCopy.create();

    private RegionalWeather() {
    }

    public static AtmosphereSnapshot adjust(WeatherEngine engine, double x, double z, long tick, AtmosphereSnapshot original) {
        float localSand = CellClimate.localSand(x, z);
        float localCold = CellClimate.localCold(x, z);
        if (localSand < 0.0F || localCold < 0.0F || SNAPSHOTS == null) {
            return original;
        }

        CellKey center = CellKey.fromBlock(x, z);
        float sandWeight = 0.0F;
        float sandSum = 0.0F;
        float snowWeight = 0.0F;
        float snowSum = 0.0F;
        float strongestSand = 0.0F;
        float strongestBlizzard = 0.0F;
        float strongestNormal = -1.0F;
        AtmosphereSnapshot sandSource = null;
        AtmosphereSnapshot blizzardSource = null;
        AtmosphereSnapshot normalSource = null;

        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                CellKey key = new CellKey(center.x() + dx, center.z() + dz);
                AtmosphericCell cell = engine.cells().get(key);
                float spatial = spatialWeight(x, key.x()) * spatialWeight(z, key.z());
                if (cell == null || spatial <= 0.0F) {
                    continue;
                }

                var climate = CellClimate.sample(key, cell.climate);
                AtmosphereSnapshot raw = WeatherResolver.resolve(cell.state, climate, tick);
                float sandy = spatial * Math.min(1.0F, CellClimate.sandCoverage(climate) * 4.0F);
                float cold = spatial * Math.min(1.0F, CellClimate.coldCoverage(climate) * 4.0F);
                sandWeight += sandy;
                sandSum += sandy * raw.sandstorm();
                snowWeight += cold;
                snowSum += cold * raw.snow();

                float sandStrength = sandy * raw.sandstorm();
                if (sandStrength > strongestSand && isSand(raw)) {
                    strongestSand = sandStrength;
                    sandSource = raw;
                }
                float blizzardStrength = cold * raw.snow();
                if (blizzardStrength > strongestBlizzard && isBlizzard(raw)) {
                    strongestBlizzard = blizzardStrength;
                    blizzardSource = raw;
                }
                if (spatial > strongestNormal && !isSand(raw) && !isBlizzard(raw)) {
                    strongestNormal = spatial;
                    normalSource = raw;
                }
            }
        }

        float sand = localSand * clamp(sandSum / Math.max(MIN_REGIONAL_WEIGHT, sandWeight));
        boolean blizzard = isBlizzard(original) || blizzardSource != null;
        float snow = blizzard ? localCold * clamp(snowSum / Math.max(MIN_REGIONAL_WEIGHT, snowWeight)) : original.snow();

        String weather = original.weatherId();
        String scenario = original.scenarioId();
        AtmosphereSnapshot extreme = null;
        float intensity = 0.0F;
        if (sand >= EXTREME_THRESHOLD && sandSource != null) {
            extreme = sandSource;
            intensity = sand;
        } else if (blizzard && snow >= EXTREME_THRESHOLD && blizzardSource != null) {
            extreme = blizzardSource;
            intensity = snow;
        }
        if (extreme != null) {
            weather = extreme.weatherId();
            scenario = extreme.scenarioId();
        } else if (isSand(original) || isBlizzard(original)) {
            AtmosphereSnapshot replacement = normalSource == null ? AtmosphereSnapshot.CLEAR : normalSource;
            weather = replacement.weatherId();
            scenario = replacement.scenarioId();
        }
        if (weather.equals(original.weatherId()) && scenario.equals(original.scenarioId()) && Math.abs(sand - original.sandstorm()) < 0.001F && Math.abs(snow - original.snow()) < 0.001F && extreme == null) {
            return original;
        }
        return SNAPSHOTS.copy(original, weather, scenario, sand, snow, extreme, intensity);
    }

    private static float spatialWeight(double position, int cell) {
        return (float) Math.max(0.0, 1.0 - Math.abs(position - (cell * (double) CELL_SIZE + CELL_SIZE / 2.0)) / CELL_SIZE);
    }

    private static boolean isSand(AtmosphereSnapshot snapshot) {
        return snapshot.weatherId().contains("sandstorm");
    }

    private static boolean isBlizzard(AtmosphereSnapshot snapshot) {
        return snapshot.weatherId().contains("blizzard");
    }

    private static float clamp(float value) {
        return Math.max(0.0F, Math.min(1.0F, value));
    }

    private static final class SnapshotCopy {

        private final RecordComponent[] components;
        private final Constructor<AtmosphereSnapshot> constructor;
        private boolean failed;

        private SnapshotCopy(RecordComponent[] components, Constructor<AtmosphereSnapshot> constructor) {
            this.components = components;
            this.constructor = constructor;
        }

        private static SnapshotCopy create() {
            try {
                RecordComponent[] components = AtmosphereSnapshot.class.getRecordComponents();
                if (components == null) {
                    throw new IllegalStateException("AtmosphereSnapshot is not a record");
                }
                for (String required : new String[]{"weatherId", "scenarioId", "sandstorm", "snow"}) {
                    if (Arrays.stream(components).noneMatch(component -> component.getName().equals(required))) {
                        throw new IllegalStateException("Missing snapshot component " + required);
                    }
                }
                Class<?>[] types = Arrays.stream(components).map(RecordComponent::getType).toArray(Class<?>[]::new);
                return new SnapshotCopy(components, AtmosphereSnapshot.class.getConstructor(types));
            } catch (ReflectiveOperationException | RuntimeException error) {
                LOGGER.error("Cannot install the regional OS Weather snapshot filter; native blending remains active", error);
                return null;
            }
        }

        private AtmosphereSnapshot copy(AtmosphereSnapshot original, String weather, String scenario, float sand, float snow, AtmosphereSnapshot extreme, float intensity) {
            if (failed) {
                return original;
            }
            try {
                Object[] values = new Object[components.length];
                for (int i = 0; i < components.length; i++) {
                    RecordComponent component = components[i];
                    Object value = component.getAccessor().invoke(original);
                    switch (component.getName()) {
                        case "weatherId" -> value = weather;
                        case "scenarioId" -> value = scenario;
                        case "sandstorm" -> value = sand;
                        case "snow" -> value = snow;
                        case "windX", "windZ", "fog" -> {
                            if (extreme != null && value instanceof Float from) {
                                Object other = component.getAccessor().invoke(extreme);
                                if (other instanceof Float to) {
                                    value = from + (to - from) * intensity;
                                }
                            }
                        }
                        default -> {
                        }
                    }
                    values[i] = value;
                }
                return constructor.newInstance(values);
            } catch (ReflectiveOperationException | RuntimeException error) {
                failed = true;
                LOGGER.error("Regional OS Weather snapshot filter failed; native blending remains active", error);
                return original;
            }
        }
    }
}
