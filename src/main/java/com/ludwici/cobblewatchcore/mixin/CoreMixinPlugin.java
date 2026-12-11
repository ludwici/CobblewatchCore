package com.ludwici.cobblewatchcore.mixin;

import net.fabricmc.loader.api.FabricLoader;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

public final class CoreMixinPlugin implements IMixinConfigPlugin {

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (mixinClassName.startsWith("com.ludwici.cobblewatchcore.mixin.weather.")) {
            return FabricLoader.getInstance().isModLoaded("osweather");
        }
        if (mixinClassName.startsWith("com.ludwici.cobblewatchcore.mixin.rustlingspots.")) {
            return FabricLoader.getInstance().isModLoaded("rustlingspots");
        }
        if (mixinClassName.startsWith("com.ludwici.cobblewatchcore.mixin.lagcleaner.")) {
            return FabricLoader.getInstance().isModLoaded("lagcleaner");
        }
        if (mixinClassName.equals("com.ludwici.cobblewatchcore.mixin.client.ClientPacketListenerMixin")) {
            return FabricLoader.getInstance().getModContainer("loot_journal").flatMap(mod -> mod.findPath("dev/obscuria/loot_journal/api/LootJournalClientApi.class")).isPresent();
        }
        return true;
    }

    @Override
    public void onLoad(String mixinPackage) {
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
    }

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }
}
