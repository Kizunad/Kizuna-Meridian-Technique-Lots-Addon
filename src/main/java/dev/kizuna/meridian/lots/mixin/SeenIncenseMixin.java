package dev.kizuna.meridian.lots.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.kizuna.meridian.lots.client.IncenseHand;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 自己第一人称手里的香画在哪，记下来给插下的那支起步；别的物品只比一次引用就过。 */
@Mixin(ItemStackRenderState.class)
abstract class SeenIncenseMixin {
    @Inject(method = "submit", at = @At("HEAD"))
    private void meridianLots$seen(PoseStack matrices, SubmitNodeCollector collector, int light, int overlay,
                                   int outlineColor, CallbackInfo info) {
        IncenseHand.seen((ItemStackRenderState) (Object) this, matrices);
    }
}
