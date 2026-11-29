package com.ludwici.cobblewatchcore.mixin.weather;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.ourstory.osweather.platform.OSWeatherCommands;
import net.minecraft.commands.CommandSourceStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(value = OSWeatherCommands.class, remap = false)
public abstract class OSWeatherCommandsMixin {

    @ModifyArg(method = "register", at = @At(value = "INVOKE", target = "Lcom/mojang/brigadier/CommandDispatcher;register(Lcom/mojang/brigadier/builder/LiteralArgumentBuilder;)Lcom/mojang/brigadier/tree/LiteralCommandNode;"), index = 0, require = 1)
    private static LiteralArgumentBuilder<CommandSourceStack> cobblewatch$restrictWeatherCommands(LiteralArgumentBuilder<CommandSourceStack> builder) {
        return builder.requires(source -> source.hasPermission(2));
    }
}
