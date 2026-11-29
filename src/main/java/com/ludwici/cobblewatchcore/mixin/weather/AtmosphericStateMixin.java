package com.ludwici.cobblewatchcore.mixin.weather;

import com.ludwici.cobblewatchcore.weather.InitialWeather;
import com.ourstory.osweather.climate.ClimateProfile;
import com.ourstory.osweather.simulation.AtmosphericState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = AtmosphericState.class, remap = false)
public abstract class AtmosphericStateMixin {

    @ModifyConstant(method = "stepToward", constant = @Constant(floatValue = 2400.0F), require = 1)
    private float cobblewatch$weatherResponseTime(float original) {
        return 1800.0F;
    }

    @Inject(method = "initial", at = @At("RETURN"))
    private static void cobblewatch$initializeWeather(ClimateProfile climate, long cellSeed, long tick, CallbackInfoReturnable<AtmosphericState> cir) {
        InitialWeather.initialize(cir.getReturnValue(), climate, cellSeed);
    }
}
