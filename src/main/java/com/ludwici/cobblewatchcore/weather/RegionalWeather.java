package com.ludwici.cobblewatchcore.weather;

import com.ourstory.osweather.api.weather.AtmosphereSnapshot;
import com.ourstory.osweather.climate.ClimateProfile;
import com.ourstory.osweather.simulation.AtmosphericCell;
import com.ourstory.osweather.simulation.CellKey;
import com.ourstory.osweather.simulation.WeatherEngine;

public final class RegionalWeather {

    private static final float MIN_REGIONAL_WEIGHT = 0.20F;
    private static final int CELL_SIZE = 512;

    private RegionalWeather() {
    }

    @FunctionalInterface
    public interface SnapshotSampler {
        AtmosphereSnapshot sample(CellKey key, long tick, ClimateProfile fallback);
    }

    public static AtmosphereSnapshot adjust(WeatherEngine engine, double x, double z, long tick, ClimateProfile fallback, AtmosphereSnapshot original, SnapshotSampler sampler) {
        float localSand = CellClimate.localSand(x, z);
        float localCold = CellClimate.localCold(x, z);
        if (localSand < 0.0F || localCold < 0.0F) {
            return original;
        }

        double gridX = x / CELL_SIZE - 0.5;
        double gridZ = z / CELL_SIZE - 0.5;
        int ix = (int) Math.floor(gridX);
        int iz = (int) Math.floor(gridZ);
        float fx = smooth((float) (gridX - ix));
        float fz = smooth((float) (gridZ - iz));

        float sandWeight = 0.0F;
        float sandSum = 0.0F;
        float coldWeight = 0.0F;
        float blizzardRain = 0.0F;
        float blizzardSnow = 0.0F;
        float ordinaryRain = 0.0F;
        float ordinarySnow = 0.0F;
        boolean hasBlizzard = false;
        float strongestSand = 0.0F;
        float strongestBlizzard = 0.0F;
        float strongestNormal = -1.0F;
        AtmosphereSnapshot sandSource = null;
        AtmosphereSnapshot blizzardSource = null;
        AtmosphereSnapshot normalSource = null;

        for (int dx = 0; dx <= 1; dx++) {
            for (int dz = 0; dz <= 1; dz++) {
                float spatial = (dx == 0 ? 1.0F - fx : fx) * (dz == 0 ? 1.0F - fz : fz);
                if (spatial <= 0.0F) {
                    continue;
                }
                CellKey key = new CellKey(ix + dx, iz + dz);
                AtmosphericCell cell = engine.cells().get(key);
                ClimateProfile climate = CellClimate.sample(key, cell == null ? fallback : cell.climate);
                AtmosphereSnapshot raw = sampler.sample(key, tick, climate);
                float sandy = spatial * Math.min(1.0F, CellClimate.sandCoverage(climate) * 4.0F);
                float cold = spatial * Math.min(1.0F, CellClimate.coldCoverage(climate) * 4.0F);

                sandWeight += sandy;
                sandSum += sandy * raw.sandstorm();
                coldWeight += cold;
                float sandStrength = sandy * raw.sandstorm();
                if (sandStrength > strongestSand) {
                    strongestSand = sandStrength;
                    sandSource = raw;
                }
                if (isBlizzard(raw)) {
                    hasBlizzard = true;
                    blizzardRain += cold * raw.precipitation();
                    blizzardSnow += cold * raw.precipitation() * raw.snow();
                    float strength = cold * raw.precipitation() * raw.snow();
                    if (strength > strongestBlizzard) {
                        strongestBlizzard = strength;
                        blizzardSource = raw;
                    }
                } else {
                    ordinaryRain += spatial * raw.precipitation();
                    ordinarySnow += spatial * raw.precipitation() * raw.snow();
                }
                if (spatial > strongestNormal && !isSand(raw) && !isBlizzard(raw)) {
                    strongestNormal = spatial;
                    normalSource = raw;
                }
            }
        }

        float sand = localSand * clamp(sandSum / Math.max(MIN_REGIONAL_WEIGHT, sandWeight));
        hasBlizzard = hasBlizzard || isBlizzard(original);
        float precipitation = original.precipitation();
        float snow = original.snow();
        float blizzardIntensity = 0.0F;
        if (hasBlizzard) {
            float factor = localCold / Math.max(MIN_REGIONAL_WEIGHT, coldWeight);
            float stormPrecipitation = clamp(blizzardRain * factor);
            blizzardIntensity = Math.min(stormPrecipitation, blizzardSnow * factor);
            float total = ordinaryRain + stormPrecipitation;
            precipitation = clamp(total);
            snow = total > 0.001F ? clamp((ordinarySnow + blizzardIntensity) / total) : 0.0F;
        }

        boolean sandstorm = sand > 0.35F && sandSource != null;
        boolean blizzard = !sandstorm && localCold > 0.35F && blizzardSource != null && blizzardIntensity > 0.12F && snow > 0.45F;
        float windX = original.windX();
        float windZ = original.windZ();
        float fog = original.fog();
        if (sandSource != null && sand > 0.0F) {
            windX = lerp(windX, sandSource.windX(), sand);
            windZ = lerp(windZ, sandSource.windZ(), sand);
            fog = lerp(fog, sandSource.fog(), sand);
        }
        if (blizzardSource != null && blizzardIntensity > 0.0F) {
            windX = lerp(windX, blizzardSource.windX(), blizzardIntensity);
            windZ = lerp(windZ, blizzardSource.windZ(), blizzardIntensity);
        }
        fog *= 1.0F - 0.65F * localSand;
        float thunder = original.thunder();
        String weather = weatherId(sandstorm, blizzard, precipitation, snow, thunder, fog, original.cloudCover());
        String scenario = original.scenarioId();
        if (sandstorm) {
            scenario = sandSource.scenarioId();
        } else if (blizzard) {
            scenario = blizzardSource.scenarioId();
        } else if (isSand(original) || isBlizzard(original)) {
            scenario = normalSource == null ? "osweather:clear_stable" : normalSource.scenarioId();
        }

        float visibility = clamp(1.0F - fog * 0.62F - sand * 0.82F - blizzardIntensity * 0.52F - precipitation * 0.08F);
        return new AtmosphereSnapshot(weather, scenario, original.temperatureC(), original.humidity(), original.pressureHpa(), windX, windZ, original.cloudCover(), precipitation, thunder, fog, sand, snow, visibility, tick);
    }

    static String weatherId(boolean sandstorm, boolean blizzard, float precipitation, float snow, float thunder, float fog, float clouds) {
        if (sandstorm) {
            return "osweather:sandstorm";
        }
        if (blizzard) {
            return "osweather:blizzard";
        }
        if (precipitation > 0.12F && snow > 0.5F) {
            return precipitation > 0.72F ? "osweather:heavy_snow" : precipitation > 0.38F ? "osweather:snow" : "osweather:light_snow";
        }
        if (thunder > 0.38F) {
            return "osweather:thunderstorm";
        }
        if (precipitation > 0.12F) {
            return precipitation > 0.72F ? "osweather:heavy_rain" : precipitation > 0.38F ? "osweather:rain" : "osweather:light_rain";
        }
        if (fog > 0.45F) {
            return "osweather:fog";
        }
        return clouds > 0.78F ? "osweather:overcast" : clouds > 0.48F ? "osweather:cloudy" : clouds > 0.22F ? "osweather:few_clouds" : "osweather:clear";
    }

    private static boolean isSand(AtmosphereSnapshot snapshot) {
        return snapshot.scenarioId().contains("sandstorm") || snapshot.scenarioId().contains("dusty") || snapshot.weatherId().contains("sandstorm");
    }

    private static boolean isBlizzard(AtmosphereSnapshot snapshot) {
        return snapshot.scenarioId().contains("blizzard") || snapshot.weatherId().contains("blizzard");
    }

    private static float smooth(float value) {
        return value * value * (3.0F - 2.0F * value);
    }

    private static float lerp(float from, float to, float weight) {
        return from + (to - from) * weight;
    }

    private static float clamp(float value) {
        return Math.max(0.0F, Math.min(1.0F, value));
    }
}
