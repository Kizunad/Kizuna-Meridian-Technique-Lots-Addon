package dev.kizuna.meridian.lots;

import dev.kizuna.meridian.story.api.JianghuSites;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.AbstractCandleBlock;

/** 土地庙神龛上的蜡烛：右键就是上香求签，不把烛火吹灭。庙的位置向剧情查，建筑一格不动。 */
final class ShrineAltar {
    private static final String SHRINE = "shrine";

    private ShrineAltar() { }

    static void register(LotsService service) {
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            if (!(player instanceof ServerPlayer server) || hand != InteractionHand.MAIN_HAND
                    || player.isSecondaryUseActive() || player.isSpectator()
                    || tending(player.getMainHandItem()) || !at(server.level(), hit.getBlockPos())) {
                return InteractionResult.PASS;
            }
            // 先上香，香插下去、拜完才摆签。
            LotsRite.begin(server, LotsRite.Kind.INCENSE, service);
            return InteractionResult.SUCCESS;
        });
    }

    /** 这一格是不是某座土地庙里的蜡烛。 */
    static boolean at(ServerLevel level, BlockPos pos) {
        // 江湖布局只铺在主世界；先看方块，绝大多数右键到这里就不用再查布局。
        if (level.dimension() != Level.OVERWORLD
                || !(level.getBlockState(pos).getBlock() instanceof AbstractCandleBlock)) {
            return false;
        }
        return JianghuSites.of(level).stream().flatMap(layout -> layout.waysides().stream())
                .anyMatch(piece -> piece.kind().equals(SHRINE) && !piece.abandoned() && piece.bounds().isInside(pos));
    }

    private static boolean tending(ItemStack held) {
        // 拿着火种是点烛，拿着蜡烛是添烛，照原版。
        return held.is(Items.FLINT_AND_STEEL) || held.is(Items.FIRE_CHARGE) || held.is(ItemTags.CANDLES);
    }
}
