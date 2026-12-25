package voicechat;

// Author: _abird_
// The fixed part of Voice Chat: settings, the mute list, and the loader. The voice code itself (VoiceLogic, Audio)
// is swapped in from .minecraft/hot/voice-chat.jar while the game runs: automatically when that file changes, or
// with .voice reload. So fixes don't need a restart.

import meteordevelopment.meteorclient.events.render.Render2DEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Categories;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.misc.Keybind;
import meteordevelopment.orbit.EventHandler;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

public class VoiceChat extends Module {
    public enum Mode { PushToTalk, VoiceActivation, AlwaysOn }

    private final SettingGroup sg = settings.getDefaultGroup();
    public final Setting<String> relay = sg.add(new StringSetting.Builder().name("relay")
        .description("auto (looks the relay up on milodabird.me), or a fixed address set with .voice url <address>.")
        .defaultValue("auto").build());     // auto = read the address from milodabird.me/vc-relay.txt
    public final Setting<Mode> mode = sg.add(new EnumSetting.Builder<Mode>().name("mode")
        .description("When your mic is sent.").defaultValue(Mode.PushToTalk).build());
    public final Setting<Keybind> talkKey = sg.add(new KeybindSetting.Builder().name("talk-key")
        .description("Hold to talk (push-to-talk mode).").defaultValue(Keybind.fromKey(com.mojang.blaze3d.platform.InputConstants.KEY_V)).build());   // 26.3 has its own key numbers: V is 25
    public final Setting<Double> threshold = sg.add(new DoubleSetting.Builder().name("activation-level")
        .description("How loud you must be in voice activation mode (0-1).").defaultValue(0.08).min(0).max(1).sliderMax(0.5).build());
    public final Setting<Double> range = sg.add(new DoubleSetting.Builder().name("range")
        .description("Voices fade out over this many blocks.").defaultValue(48).min(4).max(96).sliderMax(96).build());
    public final Setting<Double> volume = sg.add(new DoubleSetting.Builder().name("volume")
        .description("Volume of other players.").defaultValue(1.0).min(0).max(3).sliderMax(3).build());
    public final Setting<Double> micGain = sg.add(new DoubleSetting.Builder().name("mic-volume")
        .description("How loud your mic is sent.").defaultValue(1.0).min(0).max(4).sliderMax(4).build());
    public final Setting<List<String>> muted = sg.add(new StringListSetting.Builder().name("muted")
        .description("Players you don't want to hear.").defaultValue(new ArrayList<>()).build());
    public final Setting<Boolean> showTalking = sg.add(new BoolSetting.Builder().name("show-talking")
        .description("List who's talking at the top left.").defaultValue(true).build());
    public final Setting<Boolean> autoReload = sg.add(new BoolSetting.Builder().name("auto-reload")
        .description("Load new voice code from hot/voice-chat.jar as soon as it changes (for testing).").defaultValue(true).build());

    private VoiceRunner runner = new VoiceLogic(this);
    private long loaded;
    private String codeVersion = "built in";
    private int ticks;

    public VoiceChat() {
        super(Categories.Misc, "voice-chat", "Proximity voice chat with other players who have the Voice Chat mod. By _abird_.");
        try {
            loaded = Files.getLastModifiedTime(net.fabricmc.loader.api.FabricLoader.getInstance().getModContainer("voice-chat").orElseThrow().getOrigin().getPaths().get(0)).toMillis();
        } catch (Exception e) { loaded = System.currentTimeMillis(); }
        reload(false);                     // a newer hot jar than the installed mod: use it straight away
    }

    @Override public void onActivate() { runner.onActivate(); }
    @Override public void onDeactivate() { runner.onDeactivate(); }

    @EventHandler
    private void onTick(TickEvent.Post event) {
        if (++ticks % 40 == 0 && autoReload.get()) reload(false);
        runner.onTick();
    }

    @EventHandler
    private void onRender(Render2DEvent event) { runner.onRender(event); }

    @EventHandler
    private void onChat(meteordevelopment.meteorclient.events.game.ReceiveMessageEvent event) {
        try { if (runner.onChat(event.getMessage().getString())) event.cancel(); } catch (Throwable ignored) { }
    }

    /** Classes that stay as installed (the settings, command and loader); everything else comes from the hot jar. */
    private static final java.util.regex.Pattern SHELL = java.util.regex.Pattern.compile("voicechat/(VoiceChat|VoiceChat\\$.*|VoiceChatAddon|VoiceCommand|VoiceCommand\\$.*|VoiceRunner)\\.class");

    private Path hotJar() { return mc.gameDirectory.toPath().resolve("hot/voice-chat.jar"); }

    /** Takes the newest voice code from hot/voice-chat.jar. */
    public void reload(boolean tellIfNone) {
        // HOT-START (the public build replaces everything down to HOT-END: it has no code loading at all)
        Path jar = hotJar();
        try {
            if (!Files.exists(jar) || Files.getLastModifiedTime(jar).toMillis() <= loaded) {
                if (tellIfNone) info("Already on the newest voice code (" + codeVersion + ").");
                return;
            }
            long stamp = Files.getLastModifiedTime(jar).toMillis();
            Map<String, byte[]> code = new HashMap<>();
            try (var in = Files.newInputStream(jar); var entries = new java.util.jar.JarInputStream(in)) {
                for (java.util.jar.JarEntry e; (e = entries.getNextJarEntry()) != null; ) {
                    String n = e.getName();
                    if (n.endsWith(".class") && !SHELL.matcher(n).matches())      // everything except the fixed part
                        code.put(n.substring(0, n.length() - 6).replace('/', '.'), entries.readAllBytes());
                }
            }
            if (!code.containsKey("voicechat.VoiceLogic")) throw new IllegalStateException("no VoiceLogic in the jar");
            ClassLoader fresh = new ClassLoader(VoiceChat.class.getClassLoader()) {
                @Override
                protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                    byte[] b = code.get(name);
                    if (b == null) return super.loadClass(name, resolve);
                    synchronized (getClassLoadingLock(name)) {
                        Class<?> have = findLoadedClass(name);
                        return have != null ? have : defineClass(name, b, 0, b.length);
                    }
                }
            };
            VoiceRunner next = (VoiceRunner) fresh.loadClass("voicechat.VoiceLogic").getConstructor(VoiceChat.class).newInstance(this);
            boolean on = isActive();
            if (on) runner.onDeactivate();
            runner = next;
            loaded = stamp;
            codeVersion = new java.text.SimpleDateFormat("HH:mm:ss").format(new Date(stamp));
            if (on) runner.onActivate();
            System.out.println("[voice-chat] loaded new voice code from " + jar + " (" + codeVersion + ")");
            if (mc.player != null) info("Loaded the new voice code (" + codeVersion + "), no restart needed.");
        } catch (Exception | LinkageError e) {
            System.out.println("[voice-chat] couldn't load the new voice code: " + e);
            if (mc.player != null) error("Couldn't load the new voice code (" + e + ").");
            loaded = Math.max(loaded, System.currentTimeMillis());   // don't retry the same broken jar every 2 seconds
        }
        // HOT-END
    }

    // ---- for the command ----
    public boolean isMuted(String name) {
        for (String m : muted.get()) if (m.equalsIgnoreCase(name)) return true;
        return false;
    }

    public void mute(String name, boolean on) {
        List<String> list = new ArrayList<>(muted.get());
        list.removeIf(m -> m.equalsIgnoreCase(name));
        if (on) list.add(name);
        muted.set(list);
    }

    public void setRelay(String url) { relay.set(url); runner.reconnect(); }

    /** Passes a .voice subcommand the shell doesn't know to the voice code. */
    public String command(String args) {
        String r = runner.command(args);
        return r != null ? r : "Unknown: .voice " + args + ". Try .voice help.";
    }

    public String status() { return runner.status() + " (voice code " + codeVersion + ")"; }
}
