package dev.kizuna.meridian.lots;

import dev.kizuna.meridian.core.Anatomy;
import dev.kizuna.meridian.core.BodySnapshot;
import dev.kizuna.meridian.core.TissueCapabilities;
import dev.kizuna.meridian.protocol.BodyProtobuf;
import dev.kizuna.meridian.protocol.pb.BodyMessages;
import dev.kizuna.meridian.server.BodyHealthHost;
import java.util.Optional;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.server.level.ServerPlayer;

/** 求签动作的快慢：两臂肌肉此刻的爆发比基准，训练、疲劳、伤势都已算进去；读不到身体按常速。 */
final class LotsArms {
    private static final String ARM = "human:arm_muscle";
    static final float SLOWEST = 0.6F;
    /** 动画仓只收 (0, 1]，报快了整段动作抛异常：练得再强也按剪辑原速放，不加快。 */
    static final float FASTEST = 1;

    private LotsArms() { }

    static float rate(ServerPlayer player) {
        Optional<BodyMessages.BodySnapshot> message = read(player);
        if (message.isEmpty()) {
            return 1;
        }
        BodySnapshot body = BodyProtobuf.fromMessage(message.get());
        double base = 0;
        double now = 0;
        for (Anatomy.TissueDefinition tissue : body.structure().tissues()) {
            if (tissue.tags().stream().noneMatch(tag -> tag.value().equals(ARM))) {
                continue;
            }
            base += tissue.capacity().burstWatts();
            now += TissueCapabilities.available(body, tissue.id()).burstWatts();
        }
        return clamp(base <= 0 ? 1 : now / base);
    }

    static float clamp(double ratio) {
        if (Double.isNaN(ratio)) {
            return 1;
        }
        return (float) Math.max(SLOWEST, Math.min(FASTEST, ratio));
    }

    private static Optional<BodyMessages.BodySnapshot> read(ServerPlayer player) {
        for (BodyHealthHost host : FabricLoader.getInstance()
                .getEntrypoints("meridian_health_host", BodyHealthHost.class)) {
            try {
                Optional<BodyMessages.BodySnapshot> body = host.inspect(player.getStringUUID());
                if (body.isPresent()) {
                    return body;
                }
            } catch (BodyHealthHost.Rejected refused) {
                // 这个宿主这一刻不给，问下一个。
            }
        }
        return Optional.empty();
    }
}
