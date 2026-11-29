package com.ludwici.cobblewatchcore.weather;

import com.ourstory.osweather.climate.ClimateProfile;
import com.ourstory.osweather.scenario.AtmosphereTendency;
import com.ourstory.osweather.scenario.ScenarioFamily;
import com.ourstory.osweather.scenario.ScenarioCatalog;
import com.ourstory.osweather.simulation.AtmosphericState;
import com.ourstory.osweather.scenario.WeatherScenario;

public final class WeatherBalance {

    private WeatherBalance() {
    }

    public static float weight(WeatherScenario scenario, ClimateProfile climate, float original) {
        String id = scenario.id();
        if (scenario.family() == ScenarioFamily.DRY && scenario.tendency().sandBias() > 0.0F) {
            float coverage = CellClimate.sandCoverage(climate);
            if (coverage <= 0.0F) {
                return 0.0F;
            }
            float multiplier = id.contains("sandstorm") ? 12.0F : id.contains("dusty") ? 4.5F : 0.85F;
            float base = original > 0.0F ? original : 0.12F;
            return base * multiplier * coverage;
        }
        if (id.contains("blizzard")) {
            float coverage = CellClimate.coldCoverage(climate);
            if (coverage <= 0.0F) {
                return 0.0F;
            }
            if (original <= 0.0F) {
                original = scenario.coldWeight();
            }
            return original * 3.0F * coverage;
        }
        if (climate.arid() && scenario.family() == ScenarioFamily.COLD) {
            return 0.0F;
        }
        if (original <= 0.0F) {
            return 0.0F;
        }
        return original * switch (scenario.family()) {
            case STABLE -> climate.arid() ? 0.95F : 1.05F;
            case HUMID -> climate.arid() ? 0.25F : hasRainBias(scenario) ? (scenario.extreme() ? (climate.humid() ? 0.85F : 0.55F) : (climate.humid() ? 0.60F : 0.40F)) : 0.95F;
            case STORM -> scenario.extreme() ? (climate.arid() ? 0.4F : 2.5F) : (climate.arid() ? 0.15F : 0.50F);
            case COLD -> climate.cold() ? (id.contains("blizzard") ? 3.0F : 2.0F) : 0.7F;
            case DRY -> id.contains("sandstorm") ? 12.0F : id.contains("dusty") ? 4.5F : 0.85F;
            case FOG -> id.contains("dissipation") ? 0.8F : (climate.humid() ? 2.2F : climate.arid() ? 0.4F : 1.5F) * forestFogWeight(climate) * CellClimate.fogTimeWeight();
            case TRANSITION -> 0.8F;
        };
    }

    private static float forestFogWeight(ClimateProfile climate) {
        float weight = CellClimate.forest(climate).weight();
        return weight * (1.0F + 0.25F * Math.min(1.0F, Math.max(0.0F, (weight - 1.0F) / 0.4F)));
    }

    private static boolean hasRainBias(WeatherScenario scenario) {
        return scenario.tendency().precipitationBias() >= 0.18F * 0.85F;
    }

    public static float transitionWeight(WeatherScenario candidate, AtmosphericState state, float original) {
        if (original <= 0.0F || candidate.extreme()) {
            return original;
        }

        if (candidate.id().equals(state.scenarioId)) {
            return original * 0.45F;
        }

        ScenarioFamily current = ScenarioCatalog.get(state.scenarioId).family();
        if (candidate.family() == current) {
            return switch (current) {
                case STABLE, HUMID, DRY, TRANSITION -> original * 0.65F;
                default -> original;
            };
        }
        return original;
    }

    public static long duration(WeatherScenario scenario, long original) {
        double factor = switch (scenario.family()) {
            case STABLE -> 0.55;
            case HUMID -> hasRainBias(scenario) ? (scenario.extreme() ? 0.50 : 0.45) : 0.75;
            case STORM -> scenario.extreme() ? 1.0 : 0.65;
            case DRY -> scenario.tendency().sandBias() > 0.0F ? 0.9 : 0.45;
            case FOG -> 0.95;
            default -> scenario.extreme() ? 1.0 : 0.8;
        };
        long duration = Math.max(1200L, Math.round(original * factor));
        return scenario.family() == ScenarioFamily.STABLE ? Math.min(duration, 9600L) : duration;
    }

    public static AtmosphereTendency tendency(WeatherScenario scenario, AtmosphereTendency original) {
        ScenarioFamily family = scenario.family();
        float humidity = original.humidityTarget();
        float clouds = original.cloudMoistureTarget();
        float rain = original.precipitationBias();
        float fog = original.fogBias();
        float sand = original.sandBias();
        float pressure = original.pressureTarget();
        boolean extremeStorm = family == ScenarioFamily.STORM && scenario.extreme();
        if ((family == ScenarioFamily.COLD || extremeStorm) && rain >= 0.18F) {
            humidity = clamp(humidity + 0.06F);
            clouds = clamp(clouds + 0.08F);
            rain = clamp(rain + 0.10F);
            pressure -= 1.5F;
        }
        if ((family == ScenarioFamily.HUMID || (family == ScenarioFamily.STORM && !extremeStorm)) && rain >= 0.18F) {
            rain = clamp(rain * 0.85F);
        }
        if (family == ScenarioFamily.FOG && fog >= 0.40F) {
            fog = clamp(fog + 0.10F);
        }
        if (family == ScenarioFamily.DRY && sand > 0.0F) {
            sand = clamp(sand + 0.16F);
        }
        if (scenario.id().endsWith(":cloudy_stable") || scenario.id().endsWith(":cloud_build_up")) {
            clouds = clamp(clouds + 0.12F);
        }
        if (humidity == original.humidityTarget() && clouds == original.cloudMoistureTarget() && rain == original.precipitationBias() && fog == original.fogBias() && sand == original.sandBias()) {
            return original;
        }
        return new AtmosphereTendency(humidity, pressure, original.windTarget(), clouds, original.instabilityTarget(), original.temperatureDelta(), rain, fog, sand);
    }

    private static float clamp(float value) {
        return Math.max(0.0F, Math.min(1.0F, value));
    }
}
