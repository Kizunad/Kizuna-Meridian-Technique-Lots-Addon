package dev.kizuna.meridian.lots;

import java.util.List;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** 两条通道：服务端摆签让客户端开界面，客户端回选了哪一卷。 */
public final class LotsNetworking {
    private static final int MAX_ID = 256;
    private static final int MAX_LOTS = 8;

    private LotsNetworking() { }

    /**
     * 服务端 → 客户端：摆签。
     *
     * @param volumes 候选卷 ID
     * @param locked 还有签因为条件不够没出
     */
    public record Offer(List<String> volumes, boolean locked) implements CustomPacketPayload {
        public static final Type<Offer> TYPE = new Type<>(LotsMod.id("offer"));
        static final StreamCodec<RegistryFriendlyByteBuf, Offer> CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(MAX_ID).apply(ByteBufCodecs.list(MAX_LOTS)), Offer::volumes,
                ByteBufCodecs.BOOL, Offer::locked, Offer::new);

        @Override
        public Type<Offer> type() {
            return TYPE;
        }
    }

    /** 客户端 → 服务端：选定这一卷。算不算数由服务端核对。 */
    public record Choose(String volume) implements CustomPacketPayload {
        public static final Type<Choose> TYPE = new Type<>(LotsMod.id("choose"));
        static final StreamCodec<RegistryFriendlyByteBuf, Choose> CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(MAX_ID), Choose::volume, Choose::new);

        @Override
        public Type<Choose> type() {
            return TYPE;
        }
    }

    static void register(LotsService service) {
        PayloadTypeRegistry.clientboundPlay().register(Offer.TYPE, Offer.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Choose.TYPE, Choose.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(Choose.TYPE,
                (payload, context) -> service.choose(context.player(), payload.volume()));
    }
}
