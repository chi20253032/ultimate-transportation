package dev.ut.client.mixin;

import dev.ut.client.oreui.OreDeathScreen;
import dev.ut.client.oreui.OrePauseScreen;
import dev.ut.client.oreui.OreReflect;
import dev.ut.client.oreui.OreTitleScreen;
import dev.ut.client.oreui.OreUi;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.DeathScreen;
import net.minecraft.client.gui.screen.GameMenuScreen;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.TitleScreen;
import net.minecraft.text.Text;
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
@Mixin(MinecraftClient.class)
public class OreScreenSwapMixin {
    @Inject(method = "setScreen(Lnet/minecraft/client/gui/screen/Screen;)V",
            at = @At("HEAD"), cancellable = true)
    private void ut$oreSwap(Screen screen, CallbackInfo ci) {
        if (!OreUi.enabled() || screen == null) return;
        MinecraftClient client = (MinecraftClient) (Object) this;
        Screen replacement = null;
        if (screen instanceof TitleScreen && !(screen instanceof OreTitleScreen)) {
            replacement = new OreTitleScreen();
        } else if (screen instanceof DeathScreen && !(screen instanceof OreDeathScreen)) {
            Text message = OreReflect.getObject(screen, DeathScreen.class,
                    "message", "field_2450");
            boolean hardcore = OreReflect.getBoolean(screen, DeathScreen.class,
                    "isHardcore", "field_18974");
            replacement = new OreDeathScreen(message, hardcore);
        } else if (screen instanceof GameMenuScreen
                && OreReflect.getBoolean(screen, GameMenuScreen.class,
                        "showMenu", "field_19319")) {
            replacement = new OrePauseScreen();
        }
        if (replacement != null) {
            client.setScreen(replacement);
            ci.cancel();
        }
    }
}
