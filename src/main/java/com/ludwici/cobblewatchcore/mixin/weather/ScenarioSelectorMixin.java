package com.ludwici.cobblewatchcore.mixin.weather;

import com.ludwici.cobblewatchcore.weather.WeatherBalance;
import com.ourstory.osweather.scenario.WeatherScenario;
import com.ourstory.osweather.climate.ClimateProfile;
import com.ourstory.osweather.simulation.AtmosphericState;
import com.ourstory.osweather.simulation.ScenarioSelector;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = ScenarioSelector.class, remap = false)
public abstract class ScenarioSelectorMixin {

    @Redirect(method = "choose", at = @At(value = "INVOKE", target = "Lcom/ourstory/osweather/scenario/WeatherScenario;climateWeight(Lcom/ourstory/osweather/climate/ClimateProfile;)F"), require = 1)
    private static float cobblewatch$balanceTransition(WeatherScenario candidate, ClimateProfile climate, ClimateProfile requestedClimate, AtmosphericState state, long seed) {
        return WeatherBalance.transitionWeight(candidate, state, candidate.climateWeight(climate));
    }

    @Inject(method = "duration", at = @At("RETURN"), cancellable = true)
    private static void cobblewatch$balanceDuration(WeatherScenario scenario, long seed, CallbackInfoReturnable<Long> cir) {
        cir.setReturnValue(WeatherBalance.duration(scenario, cir.getReturnValue()));
    }
}
