package com.ludwici.cobblewatchcore.weather;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.ourstory.osweather.OSWeather;
import com.ourstory.osweather.api.weather.AtmosphereSnapshot;
import com.ourstory.osweather.api.weather.WeatherContext;
import com.ourstory.osweather.platform.MinecraftWeatherService;
import com.ourstory.osweather.scenario.AtmosphereTendency;
import com.ourstory.osweather.scenario.ScenarioCatalog;
import com.ourstory.osweather.scenario.WeatherScenario;
import com.ourstory.osweather.simulation.AtmosphericCell;
import com.ourstory.osweather.simulation.AtmosphericState;
import com.ourstory.osweather.simulation.CellKey;
import com.ourstory.osweather.simulation.ScenarioSelector;
import com.ourstory.osweather.simulation.WeatherEngine;
import com.ourstory.osweather.simulation.WeatherResolver;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;

import java.util.Locale;

public final class WeatherTestCommands {

    private WeatherTestCommands() {
    }

    public static void register() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registry, environment) -> dispatcher.register(
                Commands.literal("cwweather").requires(source -> source.hasPermission(2))
                        .then(Commands.literal("status").executes(context -> status(context.getSource())))
                        .then(Commands.literal("verify").executes(context -> verify(context.getSource())))
                        .then(Commands.literal("next")
                                .executes(context -> change(context.getSource(), null, 0))
                                .then(Commands.argument("radius", IntegerArgumentType.integer(0, 2))
                                        .executes(context -> change(context.getSource(), null, IntegerArgumentType.getInteger(context, "radius")))))
                        .then(Commands.literal("scenario")
                                .then(Commands.argument("id", StringArgumentType.word())
                                        .suggests((context, builder) -> SharedSuggestionProvider.suggest(ScenarioCatalog.all().stream().map(scenario -> shortId(scenario.id())), builder))
                                        .executes(context -> scenario(context.getSource(), StringArgumentType.getString(context, "id"), 0))
                                        .then(Commands.argument("radius", IntegerArgumentType.integer(0, 2))
                                                .executes(context -> scenario(context.getSource(), StringArgumentType.getString(context, "id"), IntegerArgumentType.getInteger(context, "radius"))))))));
    }

    private static String shortId(String id) {
        return id.substring(id.indexOf(':') + 1);
    }

    private static MinecraftWeatherService service(CommandSourceStack source, ServerPlayer player) {
        if (player.level().dimension() != Level.OVERWORLD) {
            source.sendFailure(Component.literal("Regional weather tests require the Overworld."));
            return null;
        }
        MinecraftWeatherService service = MinecraftWeatherService.get(source.getServer());
        if (service == null || service.controller() == null) {
            source.sendFailure(Component.literal("OS Weather simulation is not available."));
            return null;
        }
        return service;
    }

    private static int scenario(CommandSourceStack source, String id, int radius) throws CommandSyntaxException {
        WeatherScenario selected = ScenarioCatalog.all().stream()
                .filter(candidate -> shortId(candidate.id()).equals(id))
                .findFirst().orElse(null);
        if (selected == null) {
            source.sendFailure(Component.literal("Unknown scenario: " + id));
            return 0;
        }
        return change(source, selected, radius);
    }

    private static int change(CommandSourceStack source, WeatherScenario selected, int radius) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        MinecraftWeatherService service = service(source, player);
        if (service == null) {
            return 0;
        }
        WeatherEngine engine = service.controller().engine();
        CellKey center = CellKey.fromBlock(player.getX(), player.getZ());
        long tick = player.level().getGameTime();
        int changed = 0;
        int missing = 0;
        int incompatible = 0;
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                CellKey key = new CellKey(center.x() + dx, center.z() + dz);
                AtmosphericCell cell = engine.cells().get(key);
                if (cell == null) {
                    missing++;
                    continue;
                }
                cell.climate = CellClimate.sample(key, cell.climate);
                if (selected == null) {
                    cell.state.scenarioRemaining = 0L;
                } else {
                    if (selected.climateWeight(cell.climate) <= 0.0F) {
                        incompatible++;
                        continue;
                    }
                    applyScenario(cell, selected, player.serverLevel().getSeed(), tick);
                }
                changed++;
            }
        }
        if (changed == 0) {
            source.sendFailure(Component.literal("No cells changed. Missing: " + missing + ", incompatible climate: " + incompatible + ". Wait for weather initialization or choose another region."));
            return 0;
        }
        if (selected != null) {
            service.syncAllNow();
        }
        String action = selected == null ? "Natural selection on the next simulation step (up to 400 ticks)" : selected.id();
        int count = changed;
        int missingCount = missing;
        int skippedCount = incompatible;
        source.sendSuccess(() -> Component.literal(action + ": " + count + " cell(s), missing " + missingCount + ", incompatible " + skippedCount + ". No personal override was applied."), false);
        return changed;
    }

    private static void applyScenario(AtmosphericCell cell, WeatherScenario scenario, long worldSeed, long tick) {
        AtmosphericState state = cell.state;
        AtmosphereTendency tendency = scenario.tendency();
        long seed = worldSeed ^ cell.key.stableHash() ^ (tick * 0x9E3779B97F4A7C15L);
        double angle = AtmosphericState.noise(seed ^ 0xBF58476D1CE4E5B9L) * Math.PI * 2.0;
        state.scenarioId = scenario.id();
        state.scenarioRemaining = ScenarioSelector.duration(scenario, seed);
        state.temperatureC = cell.climate.baselineTemperatureC() + tendency.temperatureDelta();
        state.humidity = tendency.humidityTarget();
        state.pressureHpa = tendency.pressureTarget();
        state.windX = (float) (Math.cos(angle) * tendency.windTarget());
        state.windZ = (float) (Math.sin(angle) * tendency.windTarget());
        state.cloudMoisture = tendency.cloudMoistureTarget();
        state.instability = tendency.instabilityTarget();
        state.lastUpdatedTick = tick;
    }

    private static int status(CommandSourceStack source) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        MinecraftWeatherService service = service(source, player);
        if (service == null) {
            return 0;
        }
        WeatherEngine engine = service.controller().engine();
        CellKey key = CellKey.fromBlock(player.getX(), player.getZ());
        AtmosphericCell cell = engine.cells().get(key);
        if (cell == null) {
            source.sendFailure(Component.literal("Weather cell is not initialized yet."));
            return 0;
        }
        long tick = player.level().getGameTime();
        AtmosphereSnapshot raw = WeatherResolver.resolve(cell.state, cell.climate, tick);
        AtmosphereSnapshot blended = engine.query(player.getX(), player.getZ(), tick, cell.climate);
        int x = key.x() * 512 + 256;
        int z = key.z() * 512 + 256;
        source.sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
                "Cell %d,%d | center %d,%d | %s / %s | forest x%.2f | remaining %d ticks",
                key.x(), key.z(), x, z, cell.climate.thermal(), cell.climate.moisture(), CellClimate.forest(cell.climate).weight(), cell.state.scenarioRemaining)), false);
        source.sendSuccess(() -> Component.literal("Player biome: " + player.serverLevel().getBiome(player.blockPosition()).unwrapKey().map(value -> value.location().toString()).orElse("unknown")), false);
        source.sendSuccess(() -> Component.literal(String.format(Locale.ROOT, "Position %.2f, %.2f, %.2f | local sand mask=%.2f | local cold mask=%.2f | tick=%d", player.getX(), player.getY(), player.getZ(), CellClimate.localSand(player.getX(), player.getZ()), CellClimate.localCold(player.getX(), player.getZ()), tick)), false);
        WeatherScenario sandstorm = ScenarioCatalog.all().stream().filter(value -> shortId(value.id()).equals("sandstorm")).findFirst().orElse(null);
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                CellKey neighbor = new CellKey(key.x() + dx, key.z() + dz);
                AtmosphericCell nearby = engine.cells().get(neighbor);
                if (nearby == null) {
                    source.sendSuccess(() -> Component.literal("Cell " + neighbor.x() + "," + neighbor.z() + ": missing"), false);
                    continue;
                }
                int bx = neighbor.x() * 512 + 256;
                int bz = neighbor.z() * 512 + 256;
                String biome = player.serverLevel().getUncachedNoiseBiome(bx / 4, 20, bz / 4).unwrapKey().map(value -> value.location().toString()).orElse("unknown");
                float weight = sandstorm == null ? 0.0F : sandstorm.climateWeight(nearby.climate);
                AtmosphereSnapshot snapshot = WeatherResolver.resolve(nearby.state, nearby.climate, tick);
                source.sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
                        "Cell %d,%d | center %s | %s/%s | sand coverage=%.2f | cold coverage=%.2f | sandstorm weight=%.2f | %s",
                        neighbor.x(), neighbor.z(), biome, nearby.climate.thermal(), nearby.climate.moisture(), CellClimate.sandCoverage(nearby.climate), CellClimate.coldCoverage(nearby.climate), weight, format(snapshot))), false);
            }
        }
        source.sendSuccess(() -> Component.literal("Cell: " + format(raw)), false);
        source.sendSuccess(() -> Component.literal("Server regional result (before personal overrides): " + format(blended)), false);
        return 1;
    }

    private static int verify(CommandSourceStack source) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        if (service(source, player) == null) {
            return 0;
        }
        double x = player.getX();
        double y = player.getY();
        double z = player.getZ();
        long tick = player.level().getGameTime();
        WeatherContext reference = new WeatherContext("minecraft:overworld", player.getUUID(), x, y, z, tick);
        AtmosphereSnapshot visual = OSWeather.api().visualWeather(reference);
        AtmosphereSnapshot gameplay = OSWeather.api().gameplayWeather(reference);
        int checked = 0;
        int mismatches = 0;
        for (ServerPlayer other : source.getServer().getPlayerList().getPlayers()) {
            if (other.level().dimension() != Level.OVERWORLD || other.getUUID().equals(player.getUUID())) {
                continue;
            }
            WeatherContext context = new WeatherContext("minecraft:overworld", other.getUUID(), x, y, z, tick);
            boolean visualEqual = visual.equals(OSWeather.api().visualWeather(context));
            boolean gameplayEqual = gameplay.equals(OSWeather.api().gameplayWeather(context));
            checked++;
            if (!visualEqual || !gameplayEqual) {
                mismatches++;
            }
            source.sendSuccess(() -> Component.literal(other.getGameProfile().getName() + " at identical query position: visual=" + visualEqual + ", gameplay=" + gameplayEqual), false);
        }
        if (checked == 0) {
            source.sendFailure(Component.literal("A second online Overworld player is required for a player-context comparison."));
            return 0;
        }
        int count = checked;
        int failures = mismatches;
        source.sendSuccess(() -> Component.literal("Same-position, same-tick API comparison: " + (count - failures) + "/" + count + " matched. Reference: " + format(visual)), false);
        return failures == 0 ? checked : 0;
    }

    private static String format(AtmosphereSnapshot snapshot) {
        return String.format(Locale.ROOT, "%s | %s | rain=%.2f snow=%.2f thunder=%.2f fog=%.2f sand=%.2f cloud=%.2f wind=%.2f",
                shortId(snapshot.weatherId()), shortId(snapshot.scenarioId()), snapshot.precipitation(), snapshot.snow(), snapshot.thunder(), snapshot.fog(), snapshot.sandstorm(), snapshot.cloudCover(), snapshot.windSpeed());
    }
}
