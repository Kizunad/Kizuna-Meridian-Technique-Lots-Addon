package dev.kizuna.meridian.lots;

import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** 上香时手里那支香：只是给人看的，不进物品栏。服务端记在玩家身上，同步给所有看得见他的人。 */
public final class HeldIncense {
    /** 还捏在手里，没插。 */
    public static final int IN_HAND = 0;
    /** {@link #IN_HAND}，或者插下去的那支香的实体编号；没在上香就没有。 */
    public static final AttachmentType<Integer> STATE = AttachmentRegistry.create(LotsMod.id("held_incense"),
            builder -> builder.syncWith(ByteBufCodecs.VAR_INT, AttachmentSyncPredicate.all()));

    private HeldIncense() { }

    /** 两端初始化时各调一次，附件类型才登记得上。 */
    static void register() {
        if (STATE == null) {
            throw new IllegalStateException("手里的香没有登记");
        }
    }

    /** 香的样子，手里的和插下的是同一个模型。 */
    public static ItemStack look() {
        ItemStack look = new ItemStack(Items.STICK);
        look.set(DataComponents.ITEM_MODEL, LotsMod.id("incense"));
        return look;
    }
}
