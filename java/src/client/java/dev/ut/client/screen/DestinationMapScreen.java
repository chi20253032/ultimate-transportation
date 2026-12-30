package dev.ut.client.screen;

import dev.ut.client.input.Keys;
import dev.ut.network.DestinationListPayload;
import dev.ut.network.DriveGoPayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;
import java.util.List;

/**
 * Autopilot destination picker: a top-down schematic map drawn from the
 * server-sent destination list. The vehicle is the white marker in the
 * centre; parking blocks are cyan dots, stations yellow dots. Hovering
 * a destination draws the precomputed route to it as a polyline (item
 * 12): green when the planner found the destination reachable, red when
 * it did not (clicking still asks the server, which answers with the
 * refusal reason). When the menu is opened during a drive, the current
 * route is drawn in light blue. Clicking a dot sends a drive request to
 * the server (which re-validates driver, vehicle and key, and replans
 * authoritatively before departing). This is a schematic, not a world
 * map: positions are exact, the background is not terrain.
 */
public class DestinationMapScreen extends Screen {
    private final DestinationListPayload payload;
    private DestinationListPayload.Entry hovered;

    public DestinationMapScreen(DestinationListPayload payload) {
        super(Component.literal("自動運転の行き先"));
        this.payload = payload;
    }

    @Override
    protected void init() {
        addRenderableWidget(Button.builder(Component.literal("閉じる"), b -> onClose())
                .bounds(this.width / 2 - 50, this.height - 32, 100, 20).build());
    }

    /**
     * Half-extent of the map in world metres. Fits all destinations and
     * routes, but is capped so a far-away structure (found up to ~800 m
     * out) does not shrink the local routes — the ones a driver actually
     * checks before departing — into a few pixels. Destinations beyond
     * the cap are drawn clamped to the panel edge.
     */
    private double range() {
        double r = 60.0;
        for (DestinationListPayload.Entry e : payload.destinations()) {
            r = Math.max(r, Math.abs(e.x() - payload.originX()));
            r = Math.max(r, Math.abs(e.z() - payload.originZ()));
            for (DestinationListPayload.RoutePoint p : e.route()) {
                r = Math.max(r, Math.abs(p.x() - payload.originX()));
                r = Math.max(r, Math.abs(p.z() - payload.originZ()));
            }
        }
        for (DestinationListPayload.RoutePoint p : payload.activeRoute()) {
            r = Math.max(r, Math.abs(p.x() - payload.originX()));
            r = Math.max(r, Math.abs(p.z() - payload.originZ()));
        }
        return Math.min(r * 1.15, 320.0);
    }

    /** Clamp a pixel position into the map panel (for off-range points). */
    private int clampPxX(int px) {
        return Math.max(mapX0() + 2, Math.min(mapX0() + mapSize() - 2, px));
    }

    private int clampPxY(int py) {
        return Math.max(mapY0() + 2, Math.min(mapY0() + mapSize() - 2, py));
    }

    private int mapSize() {
        return Math.min(this.width - 40, this.height - 110);
    }

    private int mapX0() {
        return (this.width - mapSize()) / 2;
    }

    private int mapY0() {
        return 44;
    }

    private int toPxX(double worldX) {
        return mapX0() + (int) ((worldX - payload.originX()) / range() * (mapSize() / 2.0) + mapSize() / 2.0);
    }

    private int toPxY(double worldZ) {
        return mapY0() + (int) ((worldZ - payload.originZ()) / range() * (mapSize() / 2.0) + mapSize() / 2.0);
    }

    /** Draw a polyline through world points, starting at the vehicle marker. */
    private void drawRoute(GuiGraphicsExtractor context, List<DestinationListPayload.RoutePoint> route,
                           int color, boolean fromOrigin) {
        if (route.isEmpty()) return;
        int prevX = toPxX(payload.originX()), prevY = toPxY(payload.originZ());
        if (!fromOrigin) {
            prevX = toPxX(route.get(0).x());
            prevY = toPxY(route.get(0).z());
        }
        for (DestinationListPayload.RoutePoint p : route) {
            int px = clampPxX(toPxX(p.x())), py = clampPxY(toPxY(p.z()));
            drawSegment(context, prevX, prevY, px, py, color);
            prevX = px;
            prevY = py;
        }
    }

    private void drawSegment(GuiGraphicsExtractor context, int x1, int y1, int x2, int y2, int color) {
        int steps = Math.max(Math.abs(x2 - x1), Math.abs(y2 - y1));
        if (steps == 0) {
            context.fill(x1 - 1, y1 - 1, x1 + 1, y1 + 1, color);
            return;
        }
        for (int i = 0; i <= steps; i++) {
            int px = x1 + (x2 - x1) * i / steps;
            int py = y1 + (y2 - y1) * i / steps;
            context.fill(px - 1, py - 1, px + 1, py + 1, color);
        }
    }

    /** The words have to be readable in front of a bright windscreen too. */
    @Override
    public void extractBackground(GuiGraphicsExtractor context) {
        super.extractBackground(context);
        context.fill(0, 0, this.width, this.height, 0x90101418);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor context) {
        int mouseX = context.mouseX(), mouseY = context.mouseY();
        float delta = context.partialTicks();
        super.extractRenderState(context);
        int cx = this.width / 2;
        context.centeredText(this.font, this.title, cx, 14, 0xFFFFFFFF);
        context.centeredText(this.font,
                Component.literal("上が北　白 自分の車　水色 駐車場　黄 そのほか　緑の線 行き方　青の線 走行中"),
                cx, 28, 0xFFB0B0B0);
        int x0 = mapX0(), y0 = mapY0(), size = mapSize();
        context.fill(x0, y0, x0 + size, y0 + size, 0xFF14202A);
        context.fill(x0, y0, x0 + size, y0 + 1, 0xFF4A6B84);
        context.fill(x0, y0 + size - 1, x0 + size, y0 + size, 0xFF4A6B84);
        context.fill(x0, y0, x0 + 1, y0 + size, 0xFF4A6B84);
        context.fill(x0 + size - 1, y0, x0 + size, y0 + size, 0xFF4A6B84);
        // The route of the drive already in progress, if any.
        if (payload.activeRoute().size() >= 1) {
            drawRoute(context, payload.activeRoute(), 0xFF7FD4FF, true);
        }
        // Vehicle marker at the centre.
        int vx = toPxX(payload.originX()), vy = toPxY(payload.originZ());
        context.fill(vx - 3, vy - 3, vx + 4, vy + 4, 0xFFFFFFFF);
        hovered = null;
        for (DestinationListPayload.Entry e : payload.destinations()) {
            int px = clampPxX(toPxX(e.x())), py = clampPxY(toPxY(e.z()));
            int color = e.parking() ? 0xFF35C8DC : 0xFFF2C230;
            context.fill(px - 3, py - 3, px + 4, py + 4, color);
            if (Math.abs(mouseX - px) <= 5 && Math.abs(mouseY - py) <= 5) {
                hovered = e;
                context.fill(px - 5, py - 5, px + 6, py + 6, 0x55FFFFFF);
            }
        }
        // The hovered destination's precomputed route, on top of the dots.
        if (hovered != null && hovered.routeKnown() && !hovered.route().isEmpty()) {
            drawRoute(context, hovered.route(),
                    hovered.reachable() ? 0xFF50E080 : 0xFFE05050, true);
            if (!hovered.reachable()) {
                int px = clampPxX(toPxX(hovered.x())), py = clampPxY(toPxY(hovered.z()));
                drawSegment(context, px - 5, py - 5, px + 5, py + 5, 0xFFE05050);
                drawSegment(context, px - 5, py + 5, px + 5, py - 5, 0xFFE05050);
            }
        }
        int infoY = y0 + size + 8;
        if (hovered != null) {
            String text;
            if (hovered.routeKnown() && !hovered.reachable()) {
                text = hovered.label() + " — 到達できません（クリックで理由を表示）";
            } else if (hovered.routeKnown()) {
                text = hovered.label() + " — クリックで自動運転開始";
            } else {
                text = hovered.label() + " — クリックで自動運転開始";
            }
            context.centeredText(this.font,
                    Component.literal(text), cx, infoY, 0xFFFFFFFF);
        } else if (payload.destinations().isEmpty()) {
            context.centeredText(this.font,
                    Component.literal("目的地がありません（駐車ブロックを置くか /ut drive point を使用）"),
                    cx, infoY, 0xFFFF8080);
        } else {
            context.centeredText(this.font,
                    Component.literal("目的地の点にカーソルを合わせてクリック（ルートが線で表示されます）"),
                    cx, infoY, 0xFFB0B0B0);
        }
    }

    @Override
    public boolean mouseClicked(net.minecraft.client.input.MouseButtonEvent click, boolean doubled) {
        if (Keys.button(click.button()) == 0 && hovered != null) {
            DestinationListPayload.Entry e = hovered;
            ClientPlayNetworking.send(new DriveGoPayload(
                    e.label(), e.x(), e.y(), e.z(), e.parking(), e.heightSensitive()));
            onClose();
            return true;
        }
        return super.mouseClicked(click, doubled);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /** Kept for symmetry with other screens; the map is schematic. */
    public List<DestinationListPayload.Entry> destinations() {
        return payload.destinations();
    }

    public Vec3 origin() {
        return new Vec3(payload.originX(), 0, payload.originZ());
    }
}
