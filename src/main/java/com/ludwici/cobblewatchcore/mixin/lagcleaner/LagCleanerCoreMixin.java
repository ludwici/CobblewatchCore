package com.ludwici.cobblewatchcore.mixin.lagcleaner;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Pseudo
@Mixin(targets = "dev.playerbase.mods.lagcleaner.LagCleanerCore", remap = false)
public abstract class LagCleanerCoreMixin {

    @Shadow private boolean broadcast;
    @Shadow private String prefix;
    @Shadow private Style style;
    @Shadow private int intervalSeconds;

    @Unique private static final Pattern cobblewatch$warningPattern = Pattern.compile("Dropped items will be removed in ([0-9]+) s\\.");
    @Unique private static final Pattern cobblewatch$clearedPattern = Pattern.compile("Removed ([0-9]+) dropped item\\(s\\)\\.");

    @Inject(method = "say", at = @At("HEAD"), cancellable = true)
    private void cobblewatch$localizeBroadcast(MinecraftServer server, String message, CallbackInfo ci) {
        if (!broadcast) {
            return;
        }

        Matcher warning = cobblewatch$warningPattern.matcher(message);
        Matcher cleared = cobblewatch$clearedPattern.matcher(message);
        Component translated;

        if (warning.matches()) {
            translated = Component.translatableWithFallback("message.cobblewatch-core.lagcleaner.warning", "Dropped items will be removed in %s s.", warning.group(1));
        } else if (cleared.matches()) {
            translated = Component.translatableWithFallback("message.cobblewatch-core.lagcleaner.cleared", "Removed %s dropped item(s).", cleared.group(1));
        } else {
            return;
        }

        Component notification = Component.literal(prefix.isEmpty() ? "" : prefix + " ").append(translated).setStyle(style);
        server.getPlayerList().broadcastSystemMessage(notification, false);
        ci.cancel();
    }

    @Inject(method = "lambda$registerCommands$1", at = @At("RETURN"), cancellable = true)
    private void cobblewatch$localizeManualSweep(int removed, CallbackInfoReturnable<Component> cir) {
        cir.setReturnValue(Component.translatableWithFallback("message.cobblewatch-core.lagcleaner.manual", "Removed %1$s dropped item(s); next automatic sweep in %2$s min.", removed, intervalSeconds / 60).setStyle(style));
    }
}
