package voicechat;

// Author: _abird_
// The Voice Chat menu (V by default): its own Minecraft-style screen, not Meteor's.
// Tabs: Rules (open every time until you press "Close rules"), Talk, Group, Players, Help.
// Uses only vanilla widgets that are the same in 26.1, 26.2 and 26.3.

import meteordevelopment.meteorclient.utils.misc.Keybind;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleFunction;

public class VoiceMenu extends Screen {
    enum Tab { RULES("Rules"), TALK("Talk"), GROUP("Group"), PLAYERS("Players"), HELP("Help");
        final String label; Tab(String l) { label = l; } }

    static final int WHITE = 0xFFFFFFFF, GREY = 0xFFAAAAAA, GREEN = 0xFF55FF55, RED = 0xFFFF5555, YELLOW = 0xFFFFFF55;
    private static Tab lastTab = Tab.TALK;

    private final VoiceChat m;
    private final VoiceLogic logic;
    private Tab tab;
    private int left, top, w;
    private final List<Object[]> texts = new ArrayList<>();   // {x, y, String, color, wrapWidth}
    private int meterX = -1, meterY, meterW;
    private boolean waitingKey;
    private int page;
    private List<String> shownPeers = List.of(), shownGroup = List.of();
    private boolean shownPunished;
    private String groupError = "";

    public VoiceMenu(VoiceChat m, VoiceLogic logic) {
        super(Component.literal("Voice Chat"));
        this.m = m; this.logic = logic;
        tab = logic.cfgFlag("rules-closed") ? lastTab : Tab.RULES;   // the rules stay open until you close them
    }

    @Override public boolean isPauseScreen() { return false; }

    // ---- layout ----
    @Override
    protected void init() {
        texts.clear(); meterX = -1;
        w = Math.min(400, width - 20);
        left = (width - w) / 2;
        top = Math.max(8, height / 2 - 120);
        int tabW = (w - 4 * 4) / 5;
        for (int i = 0; i < Tab.values().length; i++) {
            Tab t = Tab.values()[i];
            Button b = button(t.label, left + i * (tabW + 4), top + 14, tabW, () -> { tab = t; if (t != Tab.RULES) lastTab = t; waitingKey = false; page = 0; rebuildWidgets(); });
            b.active = t != tab;
        }
        int y = top + 44;
        shownPunished = logic.punished();
        if (shownPunished) {
            text(left, y + 6, "You're muted or banned in voice chat.", RED);
            button("Appeal", left + w - 80, y, 80, () -> Compat.setScreen(new AppealScreen(this, logic)));
            y += 24;
        }
        int end = switch (tab) {
            case RULES -> rules(y);
            case TALK -> talk(y);
            case GROUP -> group(y);
            case PLAYERS -> players(y);
            case HELP -> help(y);
        };
        button("Done", width / 2 - 50, Math.min(height - 26, end + 10), 100, this::onClose);
    }

    private int rules(int y) {
        List<String> words = logic.rules();
        y = para(y, "It's anarchy, so swearing is fine. Saying any of these gets you muted for everyone (30 minutes, then a day):", WHITE);
        y = para(y + 2, words.isEmpty() ? "(the list loads when you connect to 6b6t)" : String.join(", ", words), YELLOW);
        y = para(y + 6, "Creepy stuff (asking someone's age, if they're alone, for pictures, to add you on Snapchat or Discord...) is reported to our mod team. The worst gets a 24-hour mute.", WHITE);
        y = para(y + 6, "Someone making you uncomfortable? Go to Players: Block them (you stop hearing each other) and Report them.", WHITE);
        y = para(y + 6, "Muted unfairly? An Appeal button shows at the top of this menu.", GREY);
        if (!logic.cfgFlag("rules-closed")) {
            button("Close rules", width / 2 - 60, y + 8, 120, () -> { logic.cfgFlagSet("rules-closed"); tab = lastTab; rebuildWidgets(); });
            y += 28;
        }
        return y;
    }

    private int talk(int y) {
        text(left, y - 12, logic.shortStatus(), GREY);
        int half = (w - 6) / 2;
        String modeName = switch (m.mode.get()) { case PushToTalk -> "Push to talk"; case VoiceActivation -> "Auto (when you speak)"; case AlwaysOn -> "Always on"; };
        button("Mode: " + modeName, left, y, half, () -> {
            m.mode.set(switch (m.mode.get()) { case PushToTalk -> VoiceChat.Mode.VoiceActivation; case VoiceActivation -> VoiceChat.Mode.AlwaysOn; case AlwaysOn -> VoiceChat.Mode.PushToTalk; });
            rebuildWidgets();
        });
        if (m.mode.get() == VoiceChat.Mode.PushToTalk)
            button(waitingKey ? "Press a key... (Esc: cancel)" : "Talk key: " + m.talkKey.get(), left + half + 6, y, half, () -> { waitingKey = true; rebuildWidgets(); });
        else if (m.mode.get() == VoiceChat.Mode.VoiceActivation)
            slider(left + half + 6, y, half, v -> String.format(Locale.ROOT, "Auto-talk level: %.2f", v), 0, 0.5, m.threshold.get(), m.threshold::set);
        y += 26;
        text(left, y, "Your mic:", WHITE);
        meterX = left + 52; meterY = y - 1; meterW = w - 52;
        y += 14;
        if (m.mode.get() == VoiceChat.Mode.VoiceActivation) { y = para(y, "Talk, then set the auto-talk level (yellow line) just under your bar, and above the noise when you're quiet.", GREY); y += 4; }
        slider(left, y, half, v -> String.format(Locale.ROOT, "Mic volume: %.0f%%", v * 100), 0, 4, m.micGain.get(), m.micGain::set);
        slider(left + half + 6, y, half, v -> v < 0.005 ? "Noise gate: off" : String.format(Locale.ROOT, "Noise gate: %.2f", v), 0, 0.5, logic.gate(),
            v -> logic.command(v < 0.005 ? "gate off" : String.format(Locale.ROOT, "gate %.3f", v)));
        y += 24;
        slider(left, y, half, v -> String.format(Locale.ROOT, "Voices volume: %.0f%%", v * 100), 0, 2, m.volume.get(), m.volume::set);
        slider(left + half + 6, y, half, v -> String.format(Locale.ROOT, "Hearing range: %.0f blocks", v), 8, 96, m.range.get(), v -> m.range.set((double) Math.round(v)));
        y += 24;
        button("Auto volume: " + (logic.agc() ? "ON" : "OFF"), left, y, half, () -> { logic.command("agc " + (logic.agc() ? "off" : "on")); rebuildWidgets(); });
        button("Show who's talking: " + (m.showTalking.get() ? "ON" : "OFF"), left + half + 6, y, half, () -> { m.showTalking.set(!m.showTalking.get()); rebuildWidgets(); });
        y += 24;
        button("Voice chat: " + (m.isActive() ? "ON" : "OFF"), left, y, half, () -> { m.toggle(); rebuildWidgets(); });
        button("6b vc over heads: " + (logic.headTags() ? "ON" : "OFF"), left + half + 6, y, half, () -> { logic.setHeadTags(!logic.headTags()); rebuildWidgets(); });
        return y + 24;
    }

    private int group(int y) {
        y = para(y, "Everyone in the same group hears each other at any distance, anywhere on the map. Add a password so only your friends can join.", WHITE) + 6;
        String g = logic.group();
        if (g.isEmpty()) {
            text(left, y, "You're not in a group.", GREY);
            y += 14;
            int boxW = (w - 86 - 6) / 2;
            EditBox name = addRenderableWidget(new EditBox(font, left, y, boxW, 20, Component.literal("Group name")));
            name.setMaxLength(32);
            name.setHint(Component.literal("group name"));
            EditBox pass = addRenderableWidget(new EditBox(font, left + boxW + 6, y, boxW, 20, Component.literal("Password")));
            pass.setMaxLength(64);
            pass.setHint(Component.literal("password (optional)"));
            button("Join", left + w - 80, y, 80, () -> {
                if (name.getValue().isBlank()) return;
                String err = logic.joinGroup(name.getValue().trim(), pass.getValue());
                if (err != null) groupError = err;
                else groupError = "";
                rebuildWidgets();
            });
            y += 24;
            if (!groupError.isEmpty()) { text(left, y, groupError, RED); y += 12; }
            return para(y, "Same name and same password = same group. Without a password, anyone who guesses the name can join.", GREY);
        }
        text(left, y + 6, "In group: " + g + (logic.groupHasPassword() ? " (password)" : " (no password)"), GREEN);
        button("Leave", left + w - 80, y, 80, () -> { logic.joinGroup("", ""); rebuildWidgets(); });
        y += 26;
        shownGroup = logic.groupMembers();
        return para(y, shownGroup.isEmpty() ? "Nobody else from it is online." : "Online in it: " + String.join(", ", shownGroup), WHITE);
    }

    private int players(int y) {
        shownPeers = logic.peers();
        if (shownPeers.isEmpty()) return para(y, "Nobody else with Voice Chat is on this server right now.", GREY);
        text(left, y, "Volume, mute, block (neither of you hears the other) or report.", GREY);
        y += 14;
        int perPage = Math.max(1, Math.min(6, (height - y - 60) / 24));
        int pages = (shownPeers.size() + perPage - 1) / perPage;
        page = Math.max(0, Math.min(page, pages - 1));
        int nameW = Math.min(100, w / 4), rest = w - nameW - 4 * 4;
        int volW = rest * 34 / 100, btnW = (rest - volW) / 3;
        for (int i = page * perPage; i < Math.min(shownPeers.size(), (page + 1) * perPage); i++) {
            String name = shownPeers.get(i);
            int x = left;
            text(x, y + 6, name, logic.isBlocked(name) ? RED : WHITE);
            x += nameW + 4;
            slider(x, y, volW, v -> String.format(Locale.ROOT, "Vol %.0f%%", v), 0, 300, logic.playerVolumePercent(name), v -> logic.command("vol " + name + " " + Math.round(v)));
            x += volW + 4;
            button(m.isMuted(name) ? "Unmute" : "Mute", x, y, btnW, () -> { m.mute(name, !m.isMuted(name)); rebuildWidgets(); });
            x += btnW + 4;
            button(logic.isBlocked(name) ? "Unblock" : "Block", x, y, btnW, () -> { logic.block(name, !logic.isBlocked(name)); rebuildWidgets(); });
            x += btnW + 4;
            button("Report", x, y, btnW, () -> Compat.setScreen(new ReportScreen(this, logic, name)));
            y += 24;
        }
        if (pages > 1) {
            Button prev = button("<", left, y + 2, 20, () -> { page--; rebuildWidgets(); }); prev.active = page > 0;
            text(left + 26, y + 8, "page " + (page + 1) + " of " + pages, GREY);
            Button next = button(">", left + 90, y + 2, 20, () -> { page++; rebuildWidgets(); }); next.active = page < pages - 1;
            y += 24;
        }
        return y;
    }

    private int help(int y) {
        text(left, y, "How to block or report someone", YELLOW);
        y += 14;
        for (String line : VoiceLogic.TUTORIAL) y = para(y, line, WHITE) + 1;
        return para(y + 6, "Keys: V opens this menu, hold " + m.talkKey.get() + " to talk (push to talk). In chat: .voice help for every command.", GREY);
    }

    // ---- live parts ----
    /** Called every tick while open: rebuilds when the player list, group or mute state changes. */
    void update() {
        if (tab == Tab.PLAYERS && !logic.peers().equals(shownPeers)) rebuildWidgets();
        else if (tab == Tab.GROUP && !logic.group().isEmpty() && !logic.groupMembers().equals(shownGroup)) rebuildWidgets();
        else if (logic.punished() != shownPunished) rebuildWidgets();
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        super.extractRenderState(g, mouseX, mouseY, delta);
        g.text(font, "Voice Chat", width / 2 - font.width("Voice Chat") / 2, top, YELLOW);
        for (Object[] t : texts) {
            int x = (Integer) t[0], y = (Integer) t[1], color = (Integer) t[3], wrap = (Integer) t[4];
            if (wrap <= 0) g.text(font, (String) t[2], x, y, color);
            else for (FormattedCharSequence line : font.split(Component.literal((String) t[2]), wrap)) { g.text(font, line, x, y, color); y += font.lineHeight + 1; }
        }
        if (meterX >= 0) {
            float lvl = logic.micLevel();
            int fillW = (int) Math.min(meterW, meterW * lvl * 2);
            g.fill(meterX, meterY, meterX + meterW, meterY + 10, 0xFF202020);
            g.fill(meterX, meterY, meterX + fillW, meterY + 10, logic.isTalking() ? 0xFF55FF55 : 0xFF888888);
            if (m.mode.get() == VoiceChat.Mode.VoiceActivation) {
                int tx = meterX + (int) Math.min(meterW, meterW * m.threshold.get() * 2);
                g.fill(tx, meterY - 1, tx + 1, meterY + 11, 0xFFFFFF55);
            }
            if (logic.isTalking()) g.text(font, "sending", meterX + meterW - font.width("sending") - 3, meterY + 1, 0xFF003300);
        }
    }

    @Override
    public boolean keyPressed(KeyEvent e) {
        if (waitingKey) {
            if (e.key() != 256) m.talkKey.set(Keybind.fromKey(e.key()));   // 256 = Escape: cancel
            waitingKey = false; rebuildWidgets();
            return true;
        }
        return super.keyPressed(e);
    }

    // ---- small helpers ----
    private Button button(String label, int x, int y, int width, Runnable action) {
        return addRenderableWidget(Button.builder(Component.literal(label), b -> action.run()).bounds(x, y, width, 20).build());
    }

    private void slider(int x, int y, int width, DoubleFunction<String> label, double min, double max, double now, DoubleConsumer apply) {
        addRenderableWidget(new Slider(x, y, width, label, min, max, now, apply));
    }

    private void text(int x, int y, String s, int color) { texts.add(new Object[]{x, y, s, color, 0}); }

    /** Wrapped text across the panel; returns the y under it. */
    private int para(int y, String s, int color) {
        texts.add(new Object[]{left, y, s, color, w});
        return y + font.split(Component.literal(s), w).size() * (font.lineHeight + 1);
    }

    static class Slider extends AbstractSliderButton {
        private final DoubleFunction<String> label; private final DoubleConsumer apply; private final double min, max;
        Slider(int x, int y, int w, DoubleFunction<String> label, double min, double max, double now, DoubleConsumer apply) {
            super(x, y, w, 20, Component.empty(), Math.max(0, Math.min(1, (now - min) / (max - min))));
            this.label = label; this.apply = apply; this.min = min; this.max = max;
            updateMessage();
        }
        double real() { return min + value * (max - min); }
        @Override protected void updateMessage() { if (label != null) setMessage(Component.literal(label.apply(real()))); }
        @Override protected void applyValue() { apply.accept(real()); }
    }

    /** One line to type and a Send / Back pair. */
    abstract static class AskScreen extends Screen {
        final VoiceMenu back; final VoiceLogic logic; final String prompt;
        EditBox box; volatile String result = "";
        AskScreen(String title, String prompt, VoiceMenu back, VoiceLogic logic) { super(Component.literal(title)); this.prompt = prompt; this.back = back; this.logic = logic; }
        @Override public boolean isPauseScreen() { return false; }
        abstract void send(String text);
        @Override protected void init() {
            int w = Math.min(360, width - 20), l = (width - w) / 2, y = height / 2 - 30;
            box = addRenderableWidget(new EditBox(font, l, y, w, 20, Component.literal("why")));
            box.setMaxLength(200);
            setInitialFocus(box);
            addRenderableWidget(Button.builder(Component.literal("Send"), b -> { if (box.getValue().isBlank()) result = "Write something first."; else send(box.getValue()); }).bounds(l, y + 26, w / 2 - 3, 20).build());
            addRenderableWidget(Button.builder(Component.literal("Back"), b -> Compat.setScreen(back)).bounds(l + w / 2 + 3, y + 26, w / 2 - 3, 20).build());
        }
        @Override public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float d) {
            super.extractRenderState(g, mx, my, d);
            int w = Math.min(360, width - 20), l = (width - w) / 2, y = height / 2 - 30 - 6;
            List<FormattedCharSequence> lines = font.split(Component.literal(prompt), w);
            int ty = y - lines.size() * (font.lineHeight + 1);
            g.text(font, title.getString(), width / 2 - font.width(title.getString()) / 2, ty - 14, YELLOW);
            for (FormattedCharSequence line : lines) { g.text(font, line, l, ty, WHITE); ty += font.lineHeight + 1; }
            if (!result.isEmpty()) g.text(font, result, l, height / 2 + 22, GREY);
        }
        @Override public void onClose() { Compat.setScreen(back); }
    }

    static class ReportScreen extends AskScreen {
        final String who;
        ReportScreen(VoiceMenu back, VoiceLogic logic, String who) {
            super("Report " + who, "What did " + who + " do? Our mod team gets their voice from the 5 minutes before and the 15 minutes after, with a transcript. Nobody is told who reported.", back, logic);
            this.who = who;
        }
        @Override void send(String text) { String err = logic.report(who, text); if (err != null) result = err; else Compat.setScreen(back); }
    }

    static class AppealScreen extends AskScreen {
        AppealScreen(VoiceMenu back, VoiceLogic logic) {
            super("Appeal", "Why was the mute or ban unfair? Our mod team sees this with what was heard, and can lift it. One appeal per 30 minutes.", back, logic);
        }
        @Override void send(String text) { result = "Sending..."; logic.appeal(text, r -> result = r); }
    }
}
