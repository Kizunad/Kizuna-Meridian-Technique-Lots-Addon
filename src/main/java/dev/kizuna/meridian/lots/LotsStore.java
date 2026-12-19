package dev.kizuna.meridian.lots;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.kizuna.meridian.lots.rules.LotsRecord;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.server.level.ServerPlayer;

/** 抽签账存在玩家身上，跟着玩家存档走，死后保留；没有这一份就是还没抽过。 */
final class LotsStore {
    private static final Codec<LotsRecord> CODEC = RecordCodecBuilder.create(fields -> fields.group(
            Codec.BOOL.fieldOf("gifted").forGetter(LotsRecord::gifted),
            Codec.intRange(0, Integer.MAX_VALUE).fieldOf("charges").forGetter(LotsRecord::charges),
            Codec.LONG.fieldOf("since").forGetter(LotsRecord::since),
            Codec.STRING.listOf().fieldOf("offered").forGetter(LotsRecord::offered),
            Codec.STRING.optionalFieldOf("pending").forGetter(LotsRecord::pending))
            .apply(fields, LotsRecord::new));
    private static final AttachmentType<LotsRecord> TYPE = AttachmentRegistry.create(LotsMod.id("record"),
            builder -> builder.persistent(CODEC).copyOnDeath());

    private LotsStore() { }

    static void register() {
        // 让附件类型在注册表冻结前登记。
        if (TYPE == null) {
            throw new IllegalStateException("抽签账附件没有登记");
        }
    }

    static LotsRecord read(ServerPlayer player) {
        return player.getAttachedOrElse(TYPE, LotsRecord.EMPTY);
    }

    static void write(ServerPlayer player, LotsRecord record) {
        player.setAttached(TYPE, record);
    }
}
