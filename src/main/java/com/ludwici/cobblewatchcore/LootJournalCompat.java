package com.ludwici.cobblewatchcore;

import dev.obscuria.loot_journal.api.LootJournalClientApi;
import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;

public class LootJournalCompat {
    public static void handleSetSlotPacket(ClientboundContainerSetSlotPacket packet) {
        if (packet.getContainerId() != -2) {
            return;
        }
        var player = Minecraft.getInstance().player;
        if (player == null) {
            return;
        }
        LootJournalClientApi.notifyItemPicked(player, packet.getItem());
    }
}
