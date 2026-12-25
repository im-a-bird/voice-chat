package voicechat;

// Author: _abird_
// The Voice Chat menu (V by default): how you talk, your mic level, groups, nearby players (volume / mute),
// and the module's other settings. Hot-loaded with the voice code.

import meteordevelopment.meteorclient.gui.GuiTheme;
import meteordevelopment.meteorclient.gui.WindowScreen;
import meteordevelopment.meteorclient.gui.widgets.WLabel;
import meteordevelopment.meteorclient.gui.widgets.containers.WTable;
import meteordevelopment.meteorclient.gui.widgets.input.WDropdown;
import meteordevelopment.meteorclient.gui.widgets.input.WSlider;
import meteordevelopment.meteorclient.gui.widgets.input.WTextBox;
import meteordevelopment.meteorclient.gui.widgets.pressable.WButton;
import meteordevelopment.meteorclient.gui.widgets.pressable.WCheckbox;

import java.util.List;
import java.util.Locale;

public class VoiceMenu extends WindowScreen {
    public enum Talk {
        PUSH_TO_TALK("Push to talk"), AUTO("Auto (when you speak)"), ALWAYS("Always on");
        final String label;
        Talk(String l) { label = l; }
        @Override public String toString() { return label; }
    }

    private final VoiceChat m;
    private final VoiceLogic logic;
    WLabel micLabel, statusLabel;
    private List<String> shownPeers = List.of(), shownGroup = List.of();

    public VoiceMenu(GuiTheme theme, VoiceChat m, VoiceLogic logic) {
        super(theme, "Voice Chat");
        this.m = m; this.logic = logic;
    }

    @Override
    public void initWidgets() {
        statusLabel = add(theme.label(logic.shortStatus(), true)).expandX().widget();
        if (logic.punished()) {
            var ap = add(theme.horizontalList()).expandX().widget();
            ap.add(theme.label("Muted or banned unfairly?")).expandX();
            WButton b = ap.add(theme.button("Appeal")).widget();
            b.action = () -> mc().gui.setScreen(new AppealScreen(theme, this, logic));
        }

        // ---- rules ----
        var rules = add(theme.section("Rules", false)).expandX().widget();
        List<String> words = logic.rules();
        rules.add(theme.label("It's anarchy, swearing is fine. These get you muted for everyone (30 min, then a day):", true)).expandX();
        rules.add(theme.label(words.isEmpty() ? "(the word list loads when you connect)" : String.join(", ", words), true)).expandX();
        rules.add(theme.label("Creepy stuff (asking someone's age, if they're alone, for pics, to add you on Snapchat...) is reported to _abird_, and the worst gets a 24 h mute.", true)).expandX();

        // ---- tutorial ----
        boolean firstTime = !logic.cfgFlag("seen-tutorial");
        var tut = add(theme.section("How to block or report someone", firstTime)).expandX().widget();
        for (String line : VoiceLogic.TUTORIAL) tut.add(theme.label(line, true)).expandX();
        if (firstTime) logic.cfgFlagSet("seen-tutorial");

        // ---- talking ----
        var talk = add(theme.section("Talking")).expandX().widget();
        WTable t = talk.add(theme.table()).expandX().widget();
        t.add(theme.label("Mode"));
        Talk now = switch (m.mode.get()) { case PushToTalk -> Talk.PUSH_TO_TALK; case VoiceActivation -> Talk.AUTO; case AlwaysOn -> Talk.ALWAYS; };
        WDropdown<Talk> mode = t.add(theme.dropdown(Talk.values(), now)).expandX().widget();
        mode.action = () -> {
            m.mode.set(switch (mode.get()) { case PUSH_TO_TALK -> VoiceChat.Mode.PushToTalk; case AUTO -> VoiceChat.Mode.VoiceActivation; case ALWAYS -> VoiceChat.Mode.AlwaysOn; });
            reload();
        };
        t.row();
        if (m.mode.get() == VoiceChat.Mode.PushToTalk) {
            t.add(theme.label("Talk key"));
            t.add(theme.keybind(m.talkKey.get())).expandX();
            t.row();
        }
        t.add(theme.label("Your mic"));
        micLabel = t.add(theme.label(meter())).expandX().widget();
        t.row();
        if (m.mode.get() == VoiceChat.Mode.VoiceActivation) {
            t.add(theme.label("Auto-talk level"));
            WSlider lvl = t.add(theme.slider(m.threshold.get(), 0, 0.5)).expandX().widget();
            lvl.action = () -> m.threshold.set(lvl.get());
            t.row();
            t.add(theme.label(""));
            t.add(theme.label("Talk, then set this just under your mic bar (and above the noise when you're quiet).", true)).expandX();
            t.row();
        }
        t.add(theme.label("Mic volume"));
        WSlider mic = t.add(theme.slider(m.micGain.get(), 0, 4)).expandX().widget();
        mic.action = () -> m.micGain.set(mic.get());
        t.row();
        t.add(theme.label("Noise gate"));
        WSlider gate = t.add(theme.slider(logic.gate(), 0, 0.5)).expandX().widget();
        gate.actionOnRelease = () -> logic.command(gate.get() < 0.005 ? "gate off" : String.format(Locale.ROOT, "gate %.3f", gate.get()));
        t.row();
        t.add(theme.label("Auto volume"));
        WCheckbox agc = t.add(theme.checkbox(logic.agc())).widget();
        agc.action = () -> logic.command("agc " + (agc.checked ? "on" : "off"));
        t.row();

        // ---- group ----
        var grp = add(theme.section("Group (hear each other at any distance)")).expandX().widget();
        String g = logic.group();
        if (g.isEmpty()) {
            grp.add(theme.label("You're not in a group. Anyone who joins the same name hears you anywhere."));
            var row = grp.add(theme.horizontalList()).expandX().widget();
            WTextBox name = row.add(theme.textBox("", (text, c) -> Character.isLetterOrDigit(c) || c == '_' || c == '-')).minWidth(220).expandX().widget();
            WButton join = row.add(theme.button("Join")).widget();
            join.action = () -> { if (!name.get().isBlank()) { logic.command("group " + name.get()); reload(); } };
        } else {
            var row = grp.add(theme.horizontalList()).expandX().widget();
            row.add(theme.label("In group: " + g)).expandX();
            WButton leave = row.add(theme.button("Leave")).widget();
            leave.action = () -> { logic.command("group leave"); reload(); };
            shownGroup = logic.groupMembers();
            grp.add(theme.label(shownGroup.isEmpty() ? "Nobody else from it is online." : "Online in it: " + String.join(", ", shownGroup), true)).expandX();
        }

        // ---- people ----
        var ppl = add(theme.section("Players with the mod here")).expandX().widget();
        shownPeers = logic.peers();
        if (shownPeers.isEmpty()) ppl.add(theme.label("Nobody else with Voice Chat is on this server right now."));
        else {
            WTable p = ppl.add(theme.table()).expandX().widget();
            for (String name : shownPeers) {
                p.add(theme.label(name)).expandCellX();
                WSlider vol = p.add(theme.slider(logic.playerVolumePercent(name), 0, 300)).minWidth(160).widget();
                vol.actionOnRelease = () -> logic.command("vol " + name + " " + Math.round(vol.get()));
                WCheckbox mute = p.add(theme.checkbox(m.isMuted(name))).widget();
                mute.action = () -> m.mute(name, mute.checked);
                p.add(theme.label("mute"));
                WCheckbox block = p.add(theme.checkbox(logic.isBlocked(name))).widget();
                block.action = () -> logic.block(name, block.checked);
                p.add(theme.label("block"));
                WButton rep = p.add(theme.button("Report")).widget();
                rep.action = () -> mc().gui.setScreen(new ReportScreen(theme, this, logic, name));
                p.row();
            }
        }

        // ---- everything else ----
        add(theme.section("More settings", true)).expandX().widget().add(theme.settings(m.settings)).expandX();
    }

    static net.minecraft.client.Minecraft mc() { return net.minecraft.client.Minecraft.getInstance(); }

    /** Asks for a reason, then sends the report. */
    static class ReportScreen extends WindowScreen {
        private final VoiceMenu back; private final VoiceLogic logic; private final String who;
        ReportScreen(GuiTheme theme, VoiceMenu back, VoiceLogic logic, String who) { super(theme, "Report " + who); this.back = back; this.logic = logic; this.who = who; }
        @Override public void initWidgets() {
            add(theme.label("What did " + who + " do? _abird_ gets their voice from the last 5 minutes and the next 15, with a transcript.", true)).expandX();
            WTextBox why = add(theme.textBox("", (text, c) -> c >= ' ' && c != '"' && c != '\\')).minWidth(360).expandX().widget();
            why.setFocused(true);
            var row = add(theme.horizontalList()).expandX().widget();
            WButton send = row.add(theme.button("Send report")).widget();
            send.action = () -> {
                String err = logic.report(who, why.get());
                if (err != null) send.set(err); else mc().gui.setScreen(back);
            };
            WButton cancel = row.add(theme.button("Cancel")).widget();
            cancel.action = () -> mc().gui.setScreen(back);
        }
    }

    /** Asks why the mute/ban was unfair, then sends it to _abird_. */
    static class AppealScreen extends WindowScreen {
        private final VoiceMenu back; private final VoiceLogic logic;
        AppealScreen(GuiTheme theme, VoiceMenu back, VoiceLogic logic) { super(theme, "Appeal"); this.back = back; this.logic = logic; }
        @Override public void initWidgets() {
            add(theme.label("Why was it unfair? _abird_ gets this with the transcript of what was heard, and can lift it. One appeal per 30 minutes.", true)).expandX();
            WTextBox why = add(theme.textBox("", (text, c) -> c >= ' ')).minWidth(360).expandX().widget();
            why.setFocused(true);
            WLabel result = add(theme.label("")).expandX().widget();
            var row = add(theme.horizontalList()).expandX().widget();
            WButton send = row.add(theme.button("Send appeal")).widget();
            send.action = () -> { if (why.get().isBlank()) { result.set("Write why first."); return; } result.set("Sending..."); logic.appeal(why.get(), result::set); };
            WButton cancel = row.add(theme.button("Back")).widget();
            cancel.action = () -> mc().gui.setScreen(back);
        }
    }

    private String meter() {
        float lvl = logic.micLevel();
        int bars = Math.min(20, Math.round(lvl * 40));
        String bar = "|".repeat(bars) + ".".repeat(20 - bars);
        return bar + String.format(Locale.ROOT, "  %.2f", lvl) + (logic.isTalking() ? "  (sending)" : "");
    }

    /** Called every tick while open: live mic bar, and a rebuild when the player or group list changes. */
    void update() {
        if (micLabel != null) micLabel.set(meter());
        if (statusLabel != null) statusLabel.set(logic.shortStatus());
        if (!logic.peers().equals(shownPeers) || !logic.groupMembers().equals(shownGroup) && !logic.group().isEmpty()) reload();
    }
}
