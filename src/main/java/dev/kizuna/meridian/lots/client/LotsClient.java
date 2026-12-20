package dev.kizuna.meridian.lots.client;

import dev.kizuna.meridian.lots.LotsNetworking;
import dev.kizuna.meridian.origin.fabric.client.OriginActions;
import dev.kizuna.meridian.origin.fabric.client.OriginLots;
import dev.kizuna.meridian.origin.protocol.pb.OriginMessages.OriginCard;
import dev.kizuna.meridian.origin.protocol.pb.OriginMessages.OriginOffer;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

/**
 * 客户端入口：收到摆签就借出身的签筒界面摆出来，选定了报给服务端。
 * 别的界面开着时（出身还在盖印、授的卷正摊开着）先等着，玩家合上再摆，不把它顶掉。
 */
public final class LotsClient implements ClientModInitializer {
    private static final OriginActions ACTIONS = new OriginActions(
            volume -> ClientPlayNetworking.send(new LotsNetworking.Choose(volume)), batch -> { });
    /** 等着摆的签，后到的换掉先到的；没有是 null。 */
    private static LotsNetworking.Offer waiting;
    /** 上一回摆出来的那块界面：它还开着时新到的签直接换上。 */
    private static Screen shown;

    @Override
    public void onInitializeClient() {
        ClientPlayNetworking.registerGlobalReceiver(LotsNetworking.Offer.TYPE, (payload, context) -> {
            if (!payload.volumes().isEmpty()) {
                waiting = payload;
            }
        });
        ClientTickEvents.END_CLIENT_TICK.register(LotsClient::tick);
    }

    private static void tick(Minecraft client) {
        if (client.level == null) {
            // 退出世界时还没摆的作废，不带进下一个世界。
            waiting = null;
            shown = null;
            return;
        }
        Screen open = client.gui.screen();
        if (open != shown) {
            shown = null;
        }
        if (waiting == null || open != null && open != shown) {
            return;
        }
        LotsNetworking.Offer lots = waiting;
        waiting = null;
        var offer = OriginOffer.newBuilder();
        for (String volume : lots.volumes()) {
            // 图标就是这一卷的卷轴。
            offer.addCards(OriginCard.newBuilder().setId(volume).setIcon(volume + "_scroll"));
        }
        VolumeWording.INSTANCE.locked(lots.locked());
        OriginLots.open(offer.build(), ACTIONS, VolumeWording.INSTANCE);
        shown = client.gui.screen();
    }
}
