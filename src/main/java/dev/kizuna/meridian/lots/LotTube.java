package dev.kizuna.meridian.lots;

import java.util.List;
import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/** 签筒：竹子做的，摆在哪里都能抽签，右键打开。 */
public final class LotTube extends Block {
    private static final String NAME = "lot_tube";
    private static final VoxelShape SHAPE = Block.box(5, 0, 5, 11, 14, 11);
    private static final float STRENGTH = 0.6F;
    /** 原版「功能方块」栏。 */
    private static final ResourceKey<CreativeModeTab> FUNCTIONAL = ResourceKey.create(Registries.CREATIVE_MODE_TAB,
            Identifier.withDefaultNamespace("functional_blocks"));
    private static LotTube block;

    private LotTube(BlockBehaviour.Properties properties) {
        super(properties);
    }

    static void register() {
        var id = LotsMod.id(NAME);
        block = Registry.register(BuiltInRegistries.BLOCK, id, new LotTube(BlockBehaviour.Properties.of()
                .mapColor(MapColor.COLOR_YELLOW).strength(STRENGTH).sound(SoundType.BAMBOO_WOOD).noOcclusion()
                .ignitedByLava().setId(ResourceKey.create(Registries.BLOCK, id))));
        Item item = Registry.register(BuiltInRegistries.ITEM, id, new BlockItem(block, new Item.Properties()
                .setId(ResourceKey.create(Registries.ITEM, id)).useBlockDescriptionPrefix()
                .component(DataComponents.LORE, new ItemLore(List.of(Component.translatable(
                        "block." + LotsMod.MOD_ID + "." + NAME + ".tooltip").withStyle(
                        style -> style.withItalic(false).withColor(ChatFormatting.GRAY)))))));
        CreativeModeTabEvents.modifyOutputEvent(FUNCTIONAL)
                .register(entries -> entries.accept(item));
    }

    static LotTube block() {
        return block;
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player,
                                               BlockHitResult hit) {
        // 次数和摆哪几支都由服务端定；客户端只挥手。
        if (player instanceof ServerPlayer server) {
            LotsMod.service().open(server);
        }
        return InteractionResult.SUCCESS;
    }
}
