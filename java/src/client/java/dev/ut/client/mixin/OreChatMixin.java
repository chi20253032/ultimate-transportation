package dev.ut.client.mixin;

import dev.ut.client.oreui.OreUi;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * OreUI chat screen (session 3, Team U): a flat dark bar with a green
 * top accent is drawn behind the chat input field; the message list
 * (ChatHud), the input field itself (already outlined green on focus
 * by the text-field mixin) and all chat behaviour stay vanilla. The
 * field is located among the screen's children (it is added as a
 * drawable child), so no field-name access is needed.
 */
@Mixin(ChatScreen.class)
public class OreChatMixin {
    @Inject(method = "render(Lnet/minecraft/client/gui/GuiGraphics;IIF)V", at = @At("HEAD"))
    private void ut$oreChatBar(GuiGraphics context, int mouseX, int mouseY, float delta,
                               CallbackInfo ci) {
        if (!OreUi.enabled()) return;
        Screen self = (Screen) (Object) this;
        for (GuiEventListener child : self.children()) {
            if (child instanceof EditBox field) {
                int x = field.getX() - 2;
                int y = field.getY() - 2;
                int w = field.getWidth() + 4;
                int h = field.getHeight() + 4;
                context.fill(x, y, x + w, y + h, 0xCC101010);
                context.fill(x, y, x + w, y + 1, OreUi.ACCENT);
                return;
            }
        }
    }
}
