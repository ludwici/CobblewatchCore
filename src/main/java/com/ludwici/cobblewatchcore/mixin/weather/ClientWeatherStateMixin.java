package com.ludwici.cobblewatchcore.mixin.weather;

import com.ourstory.osweather.api.weather.AtmosphereSnapshot;
import com.ourstory.osweather.client.ClientWeatherState;
import com.ourstory.osweather.network.WeatherSyncData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = ClientWeatherState.class, remap = false)
public abstract class ClientWeatherStateMixin {

    @Shadow
    private static AtmosphereSnapshot from;

    @Shadow
    private static AtmosphereSnapshot to;

    @Shadow
    private static int transitionTicks;

    @Inject(method = "accept(Lcom/ourstory/osweather/network/WeatherSyncData;)V", at = @At("RETURN"), require = 1)
    private static void cobblewatch$limitExtremeWeatherTransition(WeatherSyncData data, CallbackInfo ci) {
        if (!data.active()) {
            return;
        }
        boolean sandChange = Math.abs(from.sandstorm() - to.sandstorm()) > 0.12F;
        boolean blizzardChange = (from.weatherId().endsWith(":blizzard") || to.weatherId().endsWith(":blizzard"))
                && Math.abs(from.precipitation() * from.snow() - to.precipitation() * to.snow()) > 0.12F;
        if (sandChange || blizzardChange) {
            transitionTicks = Math.min(transitionTicks, 120);
        }
    }
}
