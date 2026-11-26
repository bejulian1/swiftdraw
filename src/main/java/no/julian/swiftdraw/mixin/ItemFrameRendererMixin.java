package no.julian.swiftdraw.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import net.minecraft.client.renderer.entity.ItemFrameRenderer;
import net.minecraft.client.renderer.entity.state.ItemFrameRenderState;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.GlowItemFrame;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import no.julian.swiftdraw.diag.SwiftDrawStats;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemFrameRenderer.class)
abstract class ItemFrameRendererMixin {
    private static final String EXTRACT = "extractRenderState(Lnet/minecraft/world/entity/decoration/ItemFrame;"
            + "Lnet/minecraft/client/renderer/entity/state/ItemFrameRenderState;F)V";

    @Unique private static final Identifier swiftdraw$VANILLA_MAP_MODEL = Identifier.withDefaultNamespace("filled_map");

    @Shadow @Final private ItemModelResolver itemModelResolver;

    @WrapOperation(method = EXTRACT,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/item/ItemModelResolver;"
                    + "updateForNonLiving(Lnet/minecraft/client/renderer/item/ItemStackRenderState;"
                    + "Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemDisplayContext;"
                    + "Lnet/minecraft/world/entity/Entity;)V"), require = 1, allow = 1)
    private void swiftdraw$deferMapModel(ItemModelResolver resolver, ItemStackRenderState item, ItemStack stack,
            ItemDisplayContext context, Entity entity, Operation<Void> original,
            ItemFrame frame, ItemFrameRenderState state, float partialTick, @Local ItemStack extractedStack, @Share("mapModel") LocalRef<Operation<Void>> pending) {
        if (entity == frame && item == state.item && stack == extractedStack
                && resolver == itemModelResolver && context == ItemDisplayContext.FIXED
                && swiftdraw$canDefer(frame, stack)) {
            pending.set(original);
            return;
        }
        original.call(resolver, item, stack, context, entity);
        SwiftDrawStats.recordMapItemModelResolved();
    }

    @Unique
    private static boolean swiftdraw$canDefer(ItemFrame frame, ItemStack stack) {
        if ((frame.getClass() != ItemFrame.class && frame.getClass() != GlowItemFrame.class)
                || !stack.is(Items.FILLED_MAP)) return false;
        var model = stack.get(DataComponents.ITEM_MODEL);
        if (model != null && !swiftdraw$VANILLA_MAP_MODEL.equals(model)) return false;
        // The vanilla frame implementations read this component directly. Defer without
        // calling Level.getMapData here so vanilla queries both getFramedMapId and getMapData once.
        return stack.get(DataComponents.MAP_ID) != null;
    }

    // At the merge point, vanilla has decided which map data and render path to use.
    @Inject(method = EXTRACT, at = @At(value = "FIELD",
            target = "Lnet/minecraft/client/renderer/entity/state/ItemFrameRenderState;isInvisible:Z",
            opcode = Opcodes.GETFIELD), allow = 1)
    private void swiftdraw$finishMapModel(ItemFrame frame, ItemFrameRenderState state, float partialTick, CallbackInfo ci,
            @Local ItemStack stack, @Share("mapModel") LocalRef<Operation<Void>> pending) {
        Operation<Void> original = pending.get();
        if (original == null) return;
        if (state.mapId != null) {
            state.item.clear();
            SwiftDrawStats.recordMapItemModelSkipped();
        } else {
            original.call(itemModelResolver, state.item, stack, ItemDisplayContext.FIXED, frame);
            SwiftDrawStats.recordMapItemModelResolved();
        }
    }
}
