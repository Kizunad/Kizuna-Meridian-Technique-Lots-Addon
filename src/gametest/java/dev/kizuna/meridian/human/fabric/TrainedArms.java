package dev.kizuna.meridian.human.fabric;

import dev.kizuna.meridian.core.BodySnapshot;
import dev.kizuna.meridian.core.TissueCapabilities;
import dev.kizuna.meridian.human.protocol.pb.HumanGrowthMessages.GrowthSource;
import dev.kizuna.meridian.human.protocol.pb.HumanGrowthMessages.GrowthTarget;
import dev.kizuna.meridian.human.protocol.pb.HumanGrowthMessages.MuscleGrowth;
import dev.kizuna.meridian.human.protocol.pb.HumanGrowthMessages.MuscleStat;
import dev.kizuna.meridian.human.server.HumanGrowth;
import dev.kizuna.meridian.protocol.BodyProtobuf;
import dev.kizuna.meridian.protocol.pb.MeridianMessages.BodyCommand;
import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;

/** 把两臂肌肉的爆发练到成长账的上限，走人体宿主正式记账的入口。 */
public final class TrainedArms {
    private static final String ARM = "human:arm_muscle";
    private static final int MILLIS_PER_TICK = 50;
    /** 比上限大，多出来的由成长账自己截掉。 */
    private static final double MORE_THAN_ENOUGH = 10;

    private TrainedArms() { }

    /** 练满，返回练完以后两臂爆发是基准的几倍。 */
    public static double train(ServerPlayer player) {
        var body = HumanTechniqueHost.state().find(player.getUUID());
        body.settle(player.level().getServer().overworld().getGameTime() * MILLIS_PER_TICK);
        for (var tissue : body.snapshot().structure().tissues()) {
            if (tissue.tags().stream().noneMatch(tag -> tag.value().equals(ARM))) {
                continue;
            }
            var target = GrowthTarget.newBuilder().setMuscle(MuscleGrowth.newBuilder()
                    .setTissueId(tissue.id().value()).setStat(MuscleStat.MUSCLE_BURST)).build();
            var grant = HumanGrowth.grant(BodyProtobuf.toMessage(body.snapshot()), target,
                    GrowthSource.GROWTH_SOURCE_TRAINING, "meridian_technique_lots_test:training", MORE_THAN_ENOUGH);
            body.submitRecovery(UUID.randomUUID().toString(), BodyCommand.newBuilder()
                    .setBodyId(body.snapshot().id().value()).setExpectedRevision(body.snapshot().revision())
                    .setSetAddonProgress(grant.command()).build());
        }
        return ratio(body.snapshot());
    }

    private static double ratio(BodySnapshot body) {
        double base = 0;
        double now = 0;
        for (var tissue : body.structure().tissues()) {
            if (tissue.tags().stream().anyMatch(tag -> tag.value().equals(ARM))) {
                base += tissue.capacity().burstWatts();
                now += TissueCapabilities.available(body, tissue.id()).burstWatts();
            }
        }
        return now / base;
    }
}
