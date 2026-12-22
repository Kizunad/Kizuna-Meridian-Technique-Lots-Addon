package dev.kizuna.meridian.lots.mixin;

import dev.kizuna.meridian.lots.client.IncenseHand;
import net.minecraft.client.renderer.entity.state.ArmedEntityRenderState;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 上香时把香填进渲染状态的主手；动画仓在这之后才取手持物。 */
@Mixin(ArmedEntityRenderState.class)
abstract class HeldIncenseMixin {
    @Inject(method = "extractArmedEntityRenderState", at = @At("TAIL"))
    private static void meridianLots$incense(LivingEntity entity, ArmedEntityRenderState state,
                                             ItemModelResolver resolver, float partialTick, CallbackInfo info) {
        IncenseHand.fill(entity, state, resolver);
    }
}
