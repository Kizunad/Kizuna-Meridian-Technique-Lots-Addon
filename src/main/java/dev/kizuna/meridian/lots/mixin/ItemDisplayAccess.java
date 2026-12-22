package dev.kizuna.meridian.lots.mixin;

import net.minecraft.world.entity.Display;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** 神龛前插的香用物品展示实体显示；原版的设物品是私有的。 */
@Mixin(Display.ItemDisplay.class)
public interface ItemDisplayAccess {
    @Invoker("setItemStack")
    void lots$setItemStack(ItemStack stack);
}
