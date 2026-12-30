package dev.ut.client.mixin;

import dev.ut.client.oreui.OreDeathScreen;
import dev.ut.client.oreui.OrePauseScreen;
import dev.ut.client.oreui.OreReflect;
import dev.ut.client.oreui.OreTitleScreen;
import dev.ut.client.oreui.OreUi;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.DeathScreen;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * OreUI screen swap (session 3, Team U): while OreUI is enabled, the
 * three screens that define the game's look — title, pause (ESC menu)
 * and death — are replaced by OreUI screens that perform the same
 * vanilla actions. Everything else keeps its vanilla screen class and
 * is restyled by the widget/background mixins instead. When OreUI is
 * disabled this injection is a no-op.
 *
 * The vanilla screens' state (death message / hardcore flag, the
 * pause menu's showMenu flag) is read reflectively via OreReflect —
 * see that class for why @Accessor is not used in this project.
 */
@Mixin(Minecraft.class)
public class OreScreenSwapMixin {
    @Inject(method = "setScreen(Lnet/minecraft/client/gui/screens/Screen;)V",
            at = @At("HEAD"), cancellable = true)
    private void ut$oreSwap(Screen screen, CallbackInfo ci) {
        if (!OreUi.enabled() || screen == null) return;
        Minecraft client = (Minecraft) (Object) this;
        Screen replacement = null;
        if (screen instanceof TitleScreen && !(screen instanceof OreTitleScreen)) {
            replacement = new OreTitleScreen();
        } else if (screen instanceof DeathScreen && !(screen instanceof OreDeathScreen)) {
            Component message = OreReflect.getObject(screen, DeathScreen.class,
                    "message", "field_2450");
            boolean hardcore = OreReflect.getBoolean(screen, DeathScreen.class,
                    "isHardcore", "field_18974");
            replacement = new OreDeathScreen(message, hardcore);
        } else if (screen instanceof PauseScreen
                && OreReflect.getBoolean(screen, PauseScreen.class,
                        "showMenu", "field_19319")) {
            replacement = new OrePauseScreen();
        }
        if (replacement != null) {
            client.setScreen(replacement);
            ci.cancel();
        }
    }
}
