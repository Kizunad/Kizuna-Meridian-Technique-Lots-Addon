package dev.kizuna.meridian.lots.client;

import dev.kizuna.meridian.lots.LotsNetworking;
import dev.kizuna.meridian.origin.fabric.client.OriginActions;
import dev.kizuna.meridian.origin.fabric.client.OriginLots;
import dev.kizuna.meridian.origin.protocol.pb.OriginMessages.OriginCard;
import dev.kizuna.meridian.origin.protocol.pb.OriginMessages.OriginOffer;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

/** 客户端入口：收到摆签就借出身的签筒界面摆出来，选定了报给服务端。 */
public final class LotsClient implements ClientModInitializer {
    private static final OriginActions ACTIONS = new OriginActions(
            volume -> ClientPlayNetworking.send(new LotsNetworking.Choose(volume)), batch -> { });

    @Override
    public void onInitializeClient() {
        ClientPlayNetworking.registerGlobalReceiver(LotsNetworking.Offer.TYPE, (payload, context) -> {
            var offer = OriginOffer.newBuilder();
            for (String volume : payload.volumes()) {
                // 图标就是这一卷的卷轴。
                offer.addCards(OriginCard.newBuilder().setId(volume).setIcon(volume + "_scroll"));
            }
            if (offer.getCardsCount() > 0) {
                VolumeWording.INSTANCE.locked(payload.locked());
                OriginLots.open(offer.build(), ACTIONS, VolumeWording.INSTANCE);
            }
        });
    }
}
