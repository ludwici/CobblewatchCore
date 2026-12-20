package com.ludwici.cobblewatchcore.mixin.weather;

import com.ludwici.cobblewatchcore.weather.CellClimate;
import com.ludwici.cobblewatchcore.weather.RegionalWeather;
import com.ourstory.osweather.api.weather.AtmosphereSnapshot;
import com.ourstory.osweather.climate.ClimateProfile;
import com.ourstory.osweather.scenario.ScenarioCatalog;
import com.ourstory.osweather.scenario.ScenarioFamily;
import com.ourstory.osweather.simulation.AtmosphericCell;
import com.ourstory.osweather.simulation.CellKey;
import com.ourstory.osweather.simulation.ClimateAnchor;
import com.ourstory.osweather.simulation.WeatherEngine;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = WeatherEngine.class, remap = false)
public abstract class WeatherEngineMixin {

    @Shadow
    private AtmosphereSnapshot snap(CellKey key, long tick, ClimateProfile fallback) {
        throw new AssertionError();
    }

    @Redirect(method = {"lambda$update$0{0,1}", "lambda$update$1{0,1}", "lambda$prepareNeighborhood$0{0,1}"}, at = @At(value = "INVOKE", target = "Lcom/ourstory/osweather/simulation/ClimateAnchor;climate()Lcom/ourstory/osweather/climate/ClimateProfile;"), require = 2)
    private ClimateProfile cobblewatch$sampleNewCell(ClimateAnchor receiver, ClimateAnchor anchor, long tick, CellKey key) {
        return CellClimate.sample(key, receiver.climate());
    }

    @Redirect(method = "update", at = @At(value = "FIELD", target = "Lcom/ourstory/osweather/simulation/AtmosphericCell;climate:Lcom/ourstory/osweather/climate/ClimateProfile;", opcode = Opcodes.PUTFIELD))
    private void cobblewatch$keepCellClimate(AtmosphericCell cell, ClimateProfile fallback) {
        cell.climate = CellClimate.sample(cell.key, fallback);
    }

    @ModifyVariable(method = "snap", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private ClimateProfile cobblewatch$sampleQueryCell(ClimateProfile fallback, CellKey key, long tick, ClimateProfile original) {
        return CellClimate.sample(key, fallback);
    }

    @Redirect(method = "snap", at = @At(value = "FIELD", target = "Lcom/ourstory/osweather/simulation/AtmosphericCell;climate:Lcom/ourstory/osweather/climate/ClimateProfile;", opcode = Opcodes.GETFIELD), require = 1)
    private ClimateProfile cobblewatch$sampleRestoredCell(AtmosphericCell cell) {
        return CellClimate.sample(cell.key, cell.climate);
    }

    @Inject(method = "query", at = @At("RETURN"), cancellable = true)
    private void cobblewatch$adjustLocalWeather(double x, double z, long tick, ClimateProfile fallback, CallbackInfoReturnable<AtmosphereSnapshot> cir) {
        cir.setReturnValue(RegionalWeather.adjust((WeatherEngine) (Object) this, x, z, tick, fallback, cir.getReturnValue(), this::snap));
    }

    @Inject(method = "stepCell", at = @At("HEAD"))
    private void cobblewatch$updateExistingCell(AtmosphericCell cell, long tick, int delta, CallbackInfo ci) {
        cell.climate = CellClimate.sample(cell.key, cell.climate);
        var scenario = ScenarioCatalog.get(cell.state.scenarioId);
        if ((scenario.family() == ScenarioFamily.DRY && scenario.tendency().sandBias() > 0.0F && CellClimate.sandCoverage(cell.climate) <= 0.0F) || (scenario.id().contains("blizzard") && CellClimate.coldCoverage(cell.climate) <= 0.0F)) {
            cell.state.scenarioRemaining = 0L;
        }
        if (scenario.family() == ScenarioFamily.STABLE) {
            cell.state.scenarioRemaining = Math.min(cell.state.scenarioRemaining, 9600L);
        }
    }
}
