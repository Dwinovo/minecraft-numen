package com.dwinovo.numen.api.client.screen;

import com.dwinovo.numen.api.network.NumenNetwork;
import com.dwinovo.numen.api.network.payload.SharedControlPayload;
import com.google.gson.JsonObject;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Read-only engine/plan cards and existing owner-controlled approval buttons. */
public final class TaskBoardView {
    private final Font font;
    private final List<Button> buttons = new ArrayList<>();
    private int scroll, maxScroll, top, bottom;
    private record Button(int x, int y, int w, String request, int action) {}

    public TaskBoardView(Font font) { this.font = font; }
    public void reset() { scroll = maxScroll = 0; buttons.clear(); }

    public static int pendingCount(JsonObject view) {
        if (view == null || !view.get("owner").getAsBoolean()) return 0;
        int count = 0;
        for (var r : view.getAsJsonArray("rows"))
            if (r.getAsJsonObject().get("state").getAsString().equals("AWAITING_OWNER")) count++;
        return count;
    }

    public static List<Integer> controls(JsonObject view, JsonObject row) {
        String state = row.get("state").getAsString();
        if (view.get("owner").getAsBoolean() && state.equals("AWAITING_OWNER"))
            return List.of(SharedControlPayload.APPROVE, SharedControlPayload.DENY);
        if (Set.of("QUEUED", "CHATTING", "APPROVED", "AWAITING_OWNER").contains(state))
            return List.of(SharedControlPayload.CANCEL);
        return List.of();
    }

    public void render(GuiGraphics g, JsonObject view, int x, int y, int w, int h) {
        top = y; bottom = y + h; buttons.clear();
        var theme = UiTheme.current();
        g.enableScissor(x, y, x + w, y + h);
        try {
            int cy = y + 8 - scroll, left = x + 8, width = w - 16;
            if (view == null) {
                text(g, I18n.get("numen.tasks.waiting"), left, cy, width, theme.textDim());
                return;
            }
            JsonObject state = view.getAsJsonObject("status");
            cy = section(g, "numen.tasks.current", left, cy, width);
            String phase = state.get("phase").getAsString();
            if (state.get("chatting").getAsBoolean()) phase = "CHAT";
            else if (phase.equals("IDLE") && state.get("thinking").getAsBoolean()) phase = "MODEL";
            else if (phase.equals("IDLE") && (state.get("body").getAsBoolean() || !state.get("task").getAsString().isEmpty())) phase = "BODY";
            String phaseKey = !state.get("hold").getAsString().isEmpty()
                    ? "numen.tasks.hold." + state.get("hold").getAsString() : "numen.tasks.phase." + phase;
            cy += text(g, I18n.get(phaseKey), left + 7, cy + 5, width - 14, theme.accent()) + 7;
            String goal = state.get("goal").getAsString();
            if (!goal.isBlank()) cy += text(g, goal, left + 7, cy, width - 14, theme.text()) + 6;
            String task = state.get("task").getAsString();
            if (!task.isEmpty()) {
                List<String> args = new ArrayList<>();
                state.getAsJsonArray("args").forEach(a -> args.add(a.getAsString()));
                cy += text(g, I18n.get(task, args.toArray()), left + 7, cy, width - 14, theme.text()) + 8;
            }
            cy = section(g, "numen.tasks.plan", left, cy + 6, width);
            if (!state.has("plan") || state.getAsJsonArray("plan").isEmpty()) {
                cy += text(g, I18n.get("numen.tasks.no_plan"), left + 7, cy + 5, width - 14, theme.textDim()) + 12;
            } else {
                for (var item : state.getAsJsonArray("plan")) {
                    JsonObject step = item.getAsJsonObject();
                    String status = step.get("state").getAsString();
                    int color = status.equals("COMPLETED") ? theme.ok() : status.equals("IN_PROGRESS") ? theme.accent() : theme.textDim();
                    String mark = status.equals("COMPLETED") ? "[x] " : status.equals("IN_PROGRESS") ? "[>] " : status.equals("CANCELLED") ? "[-] " : "[ ] ";
                    String caption = mark + step.get("content").getAsString();
                    int height = Math.max(24, font.split(Component.literal(caption), Math.max(12, width - 28)).size() * 11 + 16);
                    g.fill(left + 8, cy, left + 10, cy + height, theme.border());
                    g.fill(left + 5, cy + 6, left + 13, cy + 14, color);
                    text(g, caption, left + 20, cy + 3, width - 26, color);
                    cy += height;
                }
            }
            cy = section(g, "numen.tasks.requests", left, cy + 6, width);
            if (view.has("ownerWaiting"))
                cy += text(g, I18n.get("numen.tasks.owner_waiting", view.get("ownerWaiting").getAsInt()), left + 7, cy + 4, width - 14, theme.textDim()) + 10;
            if (view.has("ownerQueue")) {
                int position = 0;
                for (var item : view.getAsJsonArray("ownerQueue")) {
                    var row = item.getAsJsonObject();
                    var preview = new com.dwinovo.numen.api.agent.inbox.EventQueue.Preview(row.get("id").getAsString(),
                            row.get("type").getAsString(), row.get("text").getAsString());
                    cy += text(g, (++position) + ". " + com.dwinovo.numen.api.client.screen.chat.ChatView.queuedText(preview),
                            left + 7, cy, width - 14, theme.text()) + 7;
                }
            }
            int count = 0;
            for (var item : view.getAsJsonArray("rows")) {
                JsonObject row = item.getAsJsonObject();
                if (Set.of("ANSWERED", "DENIED", "CANCELLED", "FAILED").contains(row.get("state").getAsString())) continue;
                count++;
                cy += 7;
                cy += text(g, row.get("name").getAsString() + " · " + I18n.get("numen.sharing.state." + row.get("state").getAsString()), left + 7, cy, width - 14, theme.accent());
                cy += text(g, row.get("question").getAsString(), left + 7, cy + 3, width - 14, theme.text()) + 6;
                String action = row.get("action").getAsString();
                if (!action.isBlank()) cy += text(g, I18n.get("numen.sharing.proposal", action), left + 7, cy, width - 14, theme.text()) + 4;
                String detail = row.get("detail").getAsString();
                if (!detail.isBlank()) cy += text(g, I18n.get("numen.sharing.detail." + detail), left + 7, cy, width - 14, theme.textDim()) + 4;
                if (row.get("state").getAsString().equals("QUEUED") || row.get("state").getAsString().equals("APPROVED"))
                    cy += text(g, I18n.get("numen.sharing.ahead", row.get("ahead").getAsInt()), left + 7, cy, width - 14, theme.textDim()) + 4;
                List<Integer> actions = controls(view, row);
                int buttonWidth = Math.max(12, (width - 14) / Math.max(1, actions.size()));
                for (int i = 0; i < actions.size(); i++) {
                    int code = actions.get(i), bx = left + 7 + i * buttonWidth;
                    g.fill(bx, cy, bx + buttonWidth - 3, cy + 17, theme.aiFill());
                    String key = code == SharedControlPayload.APPROVE ? "numen.sharing.approve" : code == SharedControlPayload.DENY ? "numen.sharing.deny" : "gui.cancel";
                    g.drawString(font, Nb.clip(font, I18n.get(key), buttonWidth - 9), bx + 3, cy + 4, theme.accent(), false);
                    if (cy >= top && cy + 17 <= bottom) buttons.add(new Button(bx, cy, buttonWidth - 3, row.get("id").getAsString(), code));
                }
                cy += actions.isEmpty() ? 5 : 23;
                g.fill(left, cy, left + width, cy + 1, theme.border()); cy += 4;
            }
            if (count == 0) cy += text(g, I18n.get("numen.tasks.no_requests"), left + 7, cy + 5, width - 14, theme.textDim()) + 12;
            maxScroll = Math.max(0, cy + scroll - y + 10 - h);
            scroll = Math.min(scroll, maxScroll);
        } finally {
            g.disableScissor();
        }
    }

    private int section(GuiGraphics g, String key, int x, int y, int w) {
        g.fill(x, y, x + w, y + 19, UiTheme.current().cardFill());
        g.drawString(font, I18n.get(key), x + 5, y + 5, UiTheme.current().text(), false);
        return y + 20;
    }
    private int text(GuiGraphics g, String value, int x, int y, int width, int color) {
        var lines = font.split(Component.literal(value), Math.max(12, width));
        for (var line : lines) { g.drawString(font, line, x, y, color, false); y += 11; }
        return lines.size() * 11;
    }
    public boolean scroll(double amount) { scroll = Math.max(0, Math.min(maxScroll, scroll - (int) (amount * 24))); return true; }
    public boolean click(UUID companion, double x, double y) {
        for (var b : buttons) if (x >= b.x && x < b.x + b.w && y >= b.y && y < b.y + 17) {
            NumenNetwork.sendToServer(new SharedControlPayload(companion, b.request, b.action));
            return true;
        }
        return false;
    }
}
