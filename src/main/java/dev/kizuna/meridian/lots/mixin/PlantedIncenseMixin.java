package dev.kizuna.meridian.lots.mixin;

import dev.kizuna.meridian.lots.client.IncenseHand;
import net.minecraft.client.renderer.entity.DisplayRenderer;
import net.minecraft.client.renderer.entity.state.ItemDisplayEntityRenderState;
import net.minecraft.world.entity.Display;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 自己第一人称刚插下的香，从手那里推进炉里。 */
@Mixin(DisplayRenderer.ItemDisplayRenderer.class)
abstract class PlantedIncenseMixin {
    @Inject(method = "extractRenderState(Lnet/minecraft/world/entity/Display$ItemDisplay;"
            + "Lnet/minecraft/client/renderer/entity/state/ItemDisplayEntityRenderState;F)V", at = @At("TAIL"))
    private void meridianLots$push(Display.ItemDisplay stick, ItemDisplayEntityRenderState state, float partialTick,
                                   CallbackInfo info) {
        IncenseHand.push(stick, state, partialTick);
    }
}
