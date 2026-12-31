package com.kingyashi.powerascension;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.networking.v1.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

public class PowerAscension implements ModInitializer {
    @Override
    public void onInitialize() {
        Progress.register();
        PayloadTypeRegistry.configurationS2C().register(Net.Hello.TYPE, Net.Hello.CODEC);
        PayloadTypeRegistry.playS2C().register(Net.Menu.TYPE, Net.Menu.CODEC);
        PayloadTypeRegistry.playC2S().register(Net.Cast.TYPE, Net.Cast.CODEC);

        ServerConfigurationConnectionEvents.CONFIGURE.register((handler, server) -> {
            if (!ServerConfigurationNetworking.canSend(handler, Net.Hello.TYPE)) {
                handler.disconnect(Component.literal("POWERSMPSMOD REQUIRED!\n\nInstall the powersmpsmod Fabric mod (matching version)\n"
                        + "Minecraft 1.21.11 | Mod ID: powersmpsmod\n\nCreated by KingYashi."));
            }
        });

        ServerPlayNetworking.registerGlobalReceiver(Net.Cast.TYPE,
                (payload, context) -> Powers.cast(context.player(), payload.slot()));

        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (source.getEntity() instanceof ServerPlayer p)
                Progress.advance(p, "kill:" + BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).getPath());
        });

        PlayerBlockBreakEvents.AFTER.register((world, player, pos, state, blockEntity) -> {
            if (player instanceof ServerPlayer p && !p.isCreative())
                Progress.advance(p, "mine:" + BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath().replace("deepslate_", ""));
        });

        ServerTickEvents.END_SERVER_TICK.register(server -> {
            long tick = server.getTickCount();
            Custom.tick();
            if (tick % 4 != 0) return;
            for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                if (p.isSpectator() || p.isInvisible()) continue;
                int id = Progress.power(p);
                if (id < 0) continue;
                Powers.aura(p, id, tick);
                if (tick % 40 == 0) p.displayClientMessage(Component.literal(Progress.describe(id, Progress.get(p))), true);
            }
        });

        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            Progress.claim(handler.player);
            PaCommands.openMenu(handler.player);
        });
        PaCommands.register();
        Bosses.register();
    }
}
