package dev.ut.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.ut.vehicle.VehicleDefinition;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelSubmitContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Component;

/** The words on the front and on the sides of trains, trams and buses. */
final class DestinationSigns {
    private static final int AMBER = 0xFFFFB43C, FULL_BRIGHT = 15728880;

    private DestinationSigns() {
    }

    /** Draws the words where this vehicle has its signs; the matrices are at the vehicle, front towards +Z. */
    static void draw(LevelSubmitContext context, PoseStack matrices, VehicleDefinition def, String words) {
        double l = def.length() / 2, w = def.width() / 2;
        switch (def.id()) {
            case "ut:commuter_train_front", "ut:shinkansen_front" -> sign(context, matrices, words, 0, 2.93, l + 0.075, 0, 1.4, 0.24);
            case "ut:express_front" -> sign(context, matrices, words, 0, 3.12, l - 0.315, 0, 1.4, 0.22);
            case "ut:tram" -> sign(context, matrices, words, 0, 2.70, l + 0.075, 0, 1.2, 0.22);
            case "ut:city_bus" -> sign(context, matrices, words, 0, 2.62, l + 0.07, 0, 1.2, 0.22);
            default -> {
            }
        }
        double up = def.id().equals("ut:tram") ? 2.76 : def.id().equals("ut:city_bus") ? 2.62 : 2.85;
        for (int side = -1; side <= 1; side += 2) {
            sign(context, matrices, words, side * (w + 0.045), up, 0, side * 90, 1.7, 0.2);
        }
    }

    private static void sign(LevelSubmitContext context, PoseStack matrices, String words,
                             double x, double y, double z, float turn, double wide, double high) {
        Font font = Minecraft.getInstance().font;
        int width = Math.max(1, font.width(words));
        float scale = (float) Math.min(high / 9.0, wide / width);
        matrices.pushPose();
        matrices.translate(x, y, z);
        matrices.rotate(Axis.YP.rotationDegrees(turn));
        matrices.scale(scale, -scale, scale);
        context.submitNodeCollector().submitText(matrices, -width / 2f, -4f, Component.literal(words).getVisualOrderText(), false,
                Font.DisplayMode.NORMAL, FULL_BRIGHT, AMBER, turn == 0 ? 0 : 0xFF0B0D0F, 0);
        matrices.popPose();
    }
}
