package dev.ut.client.screen;

import dev.ut.client.ClientTracks;
import dev.ut.command.LineCommands;
import dev.ut.infra.OwnLine;
import dev.ut.network.TracksPayload;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * The players' lines: names, colour, trains and stations. Every button sends the /ut line command that does the
 * same, so the server decides, and answers in the chat.
 */
public final class LinesScreen extends Screen {
    private static final int ROW = 20, PITCH = 23;
    private static String selected = "";
    private static int kind, cars = 3, station, page;

    private int seen;
    private boolean sure;
    private int panelX, panelW, top;

    public LinesScreen() {
        super(Component.literal("自分の線路"));
    }

    private static String kindName(String kind) {
        return switch (kind) {
            case "commuter" -> "通勤電車";
            case "shinkansen" -> "新幹線";
            case "maglev" -> "リニア";
            case "tram" -> "路面電車";
            case "express" -> "展望特急";
            default -> kind;
        };
    }

    private TracksPayload.Line line() {
        List<TracksPayload.Line> own = ClientTracks.own();
        for (TracksPayload.Line line : own) if (line.id().equals(selected)) return line;
        return own.isEmpty() ? null : own.getFirst();
    }

    private void send(String command) {
        Minecraft client = Minecraft.getInstance();
        if (client.player != null) client.player.connection.sendCommand("ut line " + command);
    }

    private Button button(String text, int x, int y, int w, Runnable press) {
        return addRenderableWidget(Button.builder(Component.literal(text), b -> press.run()).bounds(x, y, w, ROW).build());
    }

    private EditBox field(String value, int x, int y, int w, String what) {
        EditBox box = new EditBox(font, x, y, w, ROW, Component.literal(what));
        box.setMaxLength(24);
        box.setValue(value);
        return addRenderableWidget(box);
    }

    @Override
    protected void init() {
        seen = ClientTracks.version();
        top = 30;
        button("閉じる", width - 66, 6, 60, this::onClose);
        List<TracksPayload.Line> own = ClientTracks.own();
        TracksPayload.Line line = line();
        if (line == null) return;
        selected = line.id();
        String number = line.id().substring(4);

        int listW = Math.min(150, width / 3), perPage = Math.max(1, (height - top - 34) / PITCH);
        int pages = (own.size() + perPage - 1) / perPage;
        page = Math.max(0, Math.min(pages - 1, page));
        for (int i = page * perPage; i < Math.min(own.size(), (page + 1) * perPage); i++) {
            TracksPayload.Line other = own.get(i);
            Button b = button(other.name(), 18, top + (i - page * perPage) * PITCH, listW - 10, () -> {
                selected = other.id();
                station = 0;
                sure = false;
                rebuildWidgets();
            });
            b.active = !other.id().equals(selected);
        }
        if (pages > 1) button("次のページ（" + (page + 1) + "/" + pages + "）", 18, height - 28, listW - 10, () -> {
            page = (page + 1) % pages;
            rebuildWidgets();
        });

        panelX = 18 + listW;
        panelW = Math.min(300, width - panelX - 12);
        int y = top, half = (panelW - 4) / 2;
        EditBox name = field(line.name(), panelX, y, panelW - 74, "路線の名前");
        button("名前を変える", panelX + panelW - 72, y, 72, () -> send("name " + number + " " + name.getValue()));
        y += PITCH;
        int swatch = panelW / OwnLine.COLORS.length;
        for (int i = 0; i < OwnLine.COLORS.length; i++) {
            int color = i + 1;
            button("", panelX + i * swatch, y, swatch - 2, () -> send("color " + number + " " + color));
        }
        y += PITCH;
        List<String> kinds = List.copyOf(LineCommands.TRAINS.keySet());
        kind = Math.min(kind, kinds.size() - 1);
        int most = LineCommands.cars(kinds.get(kind), LineCommands.MOST_CARS).size(), count = Math.min(cars, most);
        button(kindName(kinds.get(kind)), panelX, y, 76, () -> {
            kind = (kind + 1) % kinds.size();
            rebuildWidgets();
        });
        button(count + "両", panelX + 80, y, 40, () -> {
            cars = count % most + 1;
            rebuildWidgets();
        }).active = most > 1;
        button("この電車を走らせる", panelX + 124, y, panelW - 124, () -> send("train " + number + " " + kinds.get(kind) + " " + count));
        y += PITCH;
        station = Math.max(0, Math.min(line.stops().size() - 1, station));
        button("駅 " + (station + 1) + "/" + line.stops().size() + " ▶", panelX, y, 64, () -> {
            station = (station + 1) % line.stops().size();
            rebuildWidgets();
        });
        EditBox stop = field(line.stops().get(station).name(), panelX + 68, y, panelW - 142, "駅の名前");
        button("名前を変える", panelX + panelW - 72, y, 72, () -> send("station " + number + " " + (station + 1) + " " + stop.getValue()));
        y += PITCH;
        button("じゃまなブロックを掘る", panelX, y, half, () -> send("dig " + number));
        button("電車を片づける（" + line.trains() + "本）", panelX + half + 4, y, half, () -> send("clear " + number)).active = line.trains() > 0;
        y += PITCH;
        button("駅のブロックを置く", panelX, y, half, () -> send("build " + number));
        button("駅のブロックを片づける", panelX + half + 4, y, half, () -> send("unbuild " + number));
        y += PITCH;
        button(sure ? "本当に消す：もう一度押す" : "この路線を消す", panelX, y, panelW, () -> {
            if (sure) send("remove " + number);
            sure = !sure;
            rebuildWidgets();
        });
    }

    @Override
    public void tick() {
        super.tick();
        // Somebody may be typing: the new state then shows once they are done.
        if (seen != ClientTracks.version() && !(getFocused() instanceof EditBox)) {
            sure = false;
            rebuildWidgets();
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor context) {
        super.extractRenderState(context);
        context.text(font, title, 18, 12, 0xFFFFFFFF);
        TracksPayload.Line line = line();
        if (line == null) {
            List<String> help = new ArrayList<>(List.of(
                    "まだ線路がありません。", "", "「線路づくり」を手に持って、",
                    "地面を右クリック：線路がのびる", "しゃがんで右クリック：そこに駅ができる",
                    "空に向けて右クリック：完成", "始まりの駅を右クリック：輪になる", "ほかの路線の途中の駅を右クリック：そこから支線", "しゃがんで空に右クリック：ひとつ戻す"));
            for (int i = 0; i < help.size(); i++) context.centeredText(font, Component.literal(help.get(i)), width / 2, height / 2 - 42 + i * 13, 0xFFE6EDF3);
            return;
        }
        int swatch = panelW / OwnLine.COLORS.length;
        for (int i = 0; i < OwnLine.COLORS.length; i++) {
            int x = panelX + i * swatch, y = top + PITCH;
            boolean on = OwnLine.COLORS[i] == line.color();
            context.fill(x + 2, y + 2, x + swatch - 4, y + ROW - 2, 0xFF000000 | OwnLine.COLORS[i]);
            if (on) context.fill(x + 2, y + ROW - 5, x + swatch - 4, y + ROW - 2, 0xFFFFFFFF);
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
