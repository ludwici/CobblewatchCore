package com.ludwici.cobblewatchcore.mixin.weather;

import com.ourstory.osweather.simulation.AtmosphericState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

@Mixin(value = AtmosphericState.class, remap = false)
public abstract class AtmosphericStateMixin {

    @ModifyConstant(method = "stepToward", constant = @Constant(floatValue = 2400.0F), require = 1)
    private float cobblewatch$weatherResponseTime(float original) {
        return 1800.0F;
    }
}
