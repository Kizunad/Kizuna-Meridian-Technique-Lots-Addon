package dev.kizuna.meridian.lots;

import dev.kizuna.meridian.lots.rules.LotsSettings;
import dev.kizuna.meridian.origin.fabric.Origins;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.resources.Identifier;

/** 抽签得功法：选定出身送一次，以后按在线时长攒次数，在土地庙神龛或签筒前抽。 */
public final class LotsMod implements ModInitializer {
    public static final String MOD_ID = "meridian_technique_lots";
    private static final String CONFIG = "meridian-technique-lots.toml";
    private static LotsService service;

    @Override
    public void onInitialize() {
        LotsStore.register();
        service = new LotsService(LotsSettings.load(FabricLoader.getInstance().getConfigDir().resolve(CONFIG)));
        LotsNetworking.register(service);
        LotTube.register();
        ShrineAltar.register(service);
        HeldIncense.register();
        LotsRite.register();
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> LotsRite.forget(handler.player.getUUID()));
        // 新玩家选定时送；老玩家进服、身体读到以后补。没选出身的不送，等他选。
        Origins.CHOSEN.register((player, origin) -> service.settled(player));
        Origins.READY.register((player, origin) -> {
            if (origin.isPresent()) {
                service.settled(player);
            }
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            service.tick(server);
            LotsRite.tick(server, service);
        });
        CommandRegistrationCallback.EVENT.register((dispatcher, context, selection) ->
                LotsCommand.register(dispatcher, service));
    }

    static LotsService service() {
        return service;
    }

    static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(MOD_ID, path);
    }
}
