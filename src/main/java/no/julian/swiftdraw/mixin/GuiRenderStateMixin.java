package no.julian.swiftdraw.mixin;

import java.util.List;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import net.minecraft.client.renderer.state.gui.ScreenArea;
import no.julian.swiftdraw.config.SwiftDrawConfig;
import no.julian.swiftdraw.diag.SwiftDrawStats;
import no.julian.swiftdraw.gui.GuiRenderAccel;
import no.julian.swiftdraw.gui.GuiRenderAccel.Kind;
import no.julian.swiftdraw.gui.GuiRenderAccel.NodeLists;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(GuiRenderState.class)
abstract class GuiRenderStateMixin {
    private static final String NAVIGATE = "navigateToAboveHighestElementWithIntersectingBounds(Lnet/minecraft/client/gui/navigation/ScreenRectangle;)V";
    private static final String NODE = "Lnet/minecraft/client/renderer/state/gui/GuiRenderState$Node;";
    private static final String LIST = ":Ljava/util/List;";

    @Redirect(method = NAVIGATE, at = @At(value = "FIELD", target = NODE + "elementStates" + LIST))
    private List<?> swiftdraw$elements(@Coerce Object node, ScreenRectangle query) {
        return ((NodeLists) node).swiftdraw$scanList(Kind.ELEMENT, query);
    }

    @Redirect(method = NAVIGATE, at = @At(value = "FIELD", target = NODE + "itemStates" + LIST))
    private List<?> swiftdraw$items(@Coerce Object node, ScreenRectangle query) {
        return ((NodeLists) node).swiftdraw$scanList(Kind.ITEM, query);
    }

    @Redirect(method = NAVIGATE, at = @At(value = "FIELD", target = NODE + "textStates" + LIST))
    private List<?> swiftdraw$text(@Coerce Object node, ScreenRectangle query) {
        return ((NodeLists) node).swiftdraw$scanList(Kind.TEXT, query);
    }

    @Redirect(method = NAVIGATE, at = @At(value = "FIELD", target = NODE + "picturesInPictureStates" + LIST))
    private List<?> swiftdraw$pictures(@Coerce Object node, ScreenRectangle query) {
        return ((NodeLists) node).swiftdraw$scanList(Kind.PICTURE, query);
    }

    @Inject(method = "findAppropriateNode(Lnet/minecraft/client/renderer/state/gui/ScreenArea;)Z",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/state/gui/GuiRenderState;up()V"))
    private void swiftdraw$countEnclosed(CallbackInfoReturnable<Boolean> ci) {
        SwiftDrawStats.recordGuiLayerShortcut();
    }
}

@Mixin(targets = "net.minecraft.client.renderer.state.gui.GuiRenderState$Node")
abstract class GuiNodeBoundsMixin implements NodeLists {
    @Shadow public List<?> elementStates;
    @Shadow public List<?> itemStates;
    @Shadow public List<?> textStates;
    @Shadow public List<?> picturesInPictureStates;

    // reset() drops the strata; every retained node owns precisely its own bounds.
    @Unique private final GuiRenderAccel.Bounds swiftdraw$bounds = new GuiRenderAccel.Bounds();

    @Redirect(method = {
            "addGuiElement(Lnet/minecraft/client/renderer/state/gui/GuiElementRenderState;)V",
            "addItem(Lnet/minecraft/client/renderer/state/gui/GuiItemRenderState;)V",
            "addText(Lnet/minecraft/client/renderer/state/gui/GuiTextRenderState;)V",
            "addPicturesInPictureState(Lnet/minecraft/client/renderer/state/gui/pip/PictureInPictureRenderState;)V"
    }, at = @At(value = "INVOKE", target = "Ljava/util/List;add(Ljava/lang/Object;)Z"), require = 4, allow = 4)
    private boolean swiftdraw$add(List<Object> destination, Object value) {
        swiftdraw$bounds.includeArea((ScreenArea) value);
        return destination.add(value);
    }

    @Override
    public List<?> swiftdraw$scanList(Kind kind, ScreenRectangle query) {
        List<?> list = switch (kind) {
            case ELEMENT -> elementStates;
            case ITEM -> itemStates;
            case TEXT -> textStates;
            case PICTURE -> picturesInPictureStates;
        };
        if (list != null && SwiftDrawConfig.get().guiLayerBoundsAccel && !swiftdraw$bounds.intersects(query)) {
            SwiftDrawStats.recordGuiLayerScanSkipped();
            return null;  // hasIntersection explicitly returns false for null.
        }
        return list;
    }
}
