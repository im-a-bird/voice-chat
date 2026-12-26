package voicechat;

// Author: _abird_
// The swappable part of Voice Chat (loaded from hot/voice-chat.jar). Proximity voice chat. Each game keeps one WebSocket to the relay (an outgoing web connection, like
// a cape mod's), so no port is opened anywhere and nobody sees anyone else's IP address.

import meteordevelopment.meteorclient.events.render.Render2DEvent;
import meteordevelopment.meteorclient.renderer.text.TextRenderer;
import meteordevelopment.meteorclient.utils.render.color.Color;
import net.minecraft.client.player.AbstractClientPlayer;

import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.nio.file.Files;
import java.nio.file.Path;

import net.minecraft.client.Minecraft;

public class VoiceLogic implements VoiceRunner {
    private final VoiceChat m;
    private final Minecraft mc = Minecraft.getInstance();

    public VoiceLogic(VoiceChat m) { this.m = m; }

    private final Audio audio = new Audio();
    private final ExecutorService sender = Executors.newSingleThreadExecutor(r -> { Thread t = new Thread(r, "voice-chat send"); t.setDaemon(true); return t; });
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private volatile WebSocket ws;
    private volatile String wsRoom;
    private volatile boolean connecting;
    private volatile long retryAt;
    private volatile String lastError;
    private volatile List<String> peers = List.of();
    private volatile List<String> groupMembers = List.of();
    private volatile boolean talking;
    private volatile String verifyState;     // not null while the relay still wants BirdBot's code
    private volatile long mutedUntil;
    private volatile long lastSent;
    private int ticks;
    private volatile int sentCount;

    @Override public void onActivate() {
        sentCount = 0;
        audio.start(this::onMic);
        retryAt = 0;
    }

    @Override public void onDeactivate() {
        disconnect("turned off");
        audio.stop();
        talking = false;
    }

    // ---- sending ----
    private long lastKeyLog, lastSetLog;
    private volatile boolean pttDown;
    private long lastMicLog;
    private long micFramesSeen;

    /** Talk key held? Meteor's keybind, or the key straight from the window. Not while typing in chat or a sign. */
    private boolean pttHeld() {
        var key = m.talkKey.get();
        boolean meteor = key.isPressed();
        boolean glfw = false;
        try {
            int code = key.getValue();
            if (code <= 0 || code >= 400) return false;
            glfw = Compat.keyDown(code);
            boolean vNow = Compat.keyDown(com.mojang.blaze3d.platform.InputConstants.KEY_V);
            long t = System.currentTimeMillis();
            if (false) {
                lastSetLog = t;
                System.out.println("[voice-chat] key check: setting=" + key + " value=" + key.getValue() + " V down in window=" + vNow + " window focused=" + mc.isWindowActive());
            }
        } catch (Throwable e) { System.out.println("[voice-chat] key check failed: " + e); }
        Object screen = Compat.screen();
        boolean typing = screen instanceof net.minecraft.client.gui.screens.ChatScreen || screen instanceof net.minecraft.client.gui.screens.inventory.AbstractSignEditScreen;
        long now = System.currentTimeMillis();
        if ((meteor || glfw) && now - lastKeyLog > 60000) {
            lastKeyLog = now;
            System.out.println("[voice-chat] talk key held: meteor=" + meteor + " window=" + glfw + " screen=" + (screen == null ? "none" : screen.getClass().getSimpleName()) + " connected=" + (ws != null) + " mic level " + audio.micLevel);
        }
        return (meteor || glfw) && !typing;
    }
    private void onMic(short[] s) {
        WebSocket w = ws;
        boolean send = switch (m.mode.get()) {
            case PushToTalk -> pttDown;
            case VoiceActivation -> audio.micLevel >= m.threshold.get() || System.currentTimeMillis() - lastSent < 400 && audio.micLevel >= m.threshold.get() / 2;
            case AlwaysOn -> true;
        };
        talking = send && w != null && verifyState == null && System.currentTimeMillis() >= mutedUntil;
        if (!talking) return;
        if (System.currentTimeMillis() - lastSent > 400 || m.mode.get() != VoiceChat.Mode.VoiceActivation || audio.micLevel >= m.threshold.get()) lastSent = System.currentTimeMillis();
        clean(s);
        byte[] packet = audio.encode(s);
        if (packet == null) return;
        if (sentCount++ == 0) System.out.println("[voice-chat] sending your voice (first packet, mic level " + audio.micLevel + ")");
        sender.execute(() -> { try { w.sendBinary(ByteBuffer.wrap(packet), true).get(2, TimeUnit.SECONDS); } catch (Exception ignored) { } });
    }

    private void sendText(String text) {
        WebSocket w = ws;
        if (w == null) return;
        sender.execute(() -> { try { w.sendText(text, true).get(2, TimeUnit.SECONDS); } catch (Exception ignored) { } });
    }

    // ---- the connection ----
    private String room() {
        var server = mc.getCurrentServer();
        if (server == null) return "singleplayer";
        // play.6b6t.org, join.6b6t.org, 6b6t.org:25565 ... are all one room: the last two parts of the name, no port
        String host = server.ip.toLowerCase(Locale.ROOT).trim().replaceFirst(":\\d+$", "");
        if (host.matches("[0-9.]+") || !host.contains(".")) return host;
        String[] parts = host.split("\\.");
        return parts[parts.length - 2] + "." + parts[parts.length - 1];
    }

    // The relay's address lives in a file on _abird_'s site, kept up to date by the relay itself (it changes when
    // the Cloudflare tunnel restarts). GitHub's raw copy updates fastest; the site itself is the backup.
    private static final String[] LOOKUP = {
        "https://raw.githubusercontent.com/im-a-bird/im-a-bird.github.io/main/vc-relay.txt",
        "https://milodabird.me/vc-relay.txt" };
    private volatile String found;          // the address from the lookup, while it works
    private volatile boolean lookupNext = true;

    /** The address to use: a manual one (anything that isn't a quick-tunnel address), else the looked-up one. */
    private String lookup() {
        String set = m.relay.get().trim();
        boolean manual = !set.isEmpty() && !set.equalsIgnoreCase("auto") && !set.contains(".trycloudflare.com");
        if (manual) return set;
        if (found == null || lookupNext) {
            for (String u : LOOKUP) {
                try {
                    var res = http.send(java.net.http.HttpRequest.newBuilder(URI.create(u + "?t=" + System.currentTimeMillis() / 60000))
                        .timeout(Duration.ofSeconds(6)).header("Cache-Control", "no-cache").build(), java.net.http.HttpResponse.BodyHandlers.ofString());
                    String a = res.body().trim();
                    if (res.statusCode() == 200 && a.matches("https://[a-z0-9.-]+")) {
                        if (!a.equals(found)) System.out.println("[voice-chat] relay address from " + u + ": " + a);
                        found = a; break;
                    }
                } catch (Exception ignored) { }
            }
            lookupNext = false;
        }
        return found != null ? found : set;
    }

    private void connect(String room) {
        if (connecting) return;
        connecting = true;
        String name = mc.player.getGameProfile().name();
        CompletableFuture.supplyAsync(this::lookup).thenAccept(addr -> connectTo(addr, room, name));
    }

    private void connectTo(String addr, String room, String name) {
        String base = addr.trim().replaceFirst("^http", "ws").replaceAll("/+$", "");
        lastBase = base;
        String token = cfg("token." + name.toLowerCase(Locale.ROOT), "");
        URI uri = URI.create(base + "/vc?name=" + URLEncoder.encode(name, StandardCharsets.UTF_8) + "&room=" + URLEncoder.encode(room, StandardCharsets.UTF_8)
            + (token.isEmpty() ? "" : "&token=" + URLEncoder.encode(token, StandardCharsets.UTF_8)));
        http.newWebSocketBuilder().connectTimeout(Duration.ofSeconds(10)).buildAsync(uri, new Listener())
            .whenComplete((w, e) -> {
                connecting = false;
                if (e != null) { lastError = "can't reach the relay (" + rootMessage(e) + ")"; lookupNext = true; retryAt = System.currentTimeMillis() + 10_000; return; }
                if (!m.isActive()) { w.abort(); return; }
                ws = w; wsRoom = room; lastError = null;
                System.out.println("[voice-chat] connected to the relay, room " + room);
            });
    }

    private void disconnect(String why) {
        WebSocket w = ws;
        ws = null; wsRoom = null; peers = List.of();
        if (w != null) try { w.sendClose(WebSocket.NORMAL_CLOSURE, why); } catch (Exception ignored) { w.abort(); }
    }

    private static String rootMessage(Throwable e) {
        while (e.getCause() != null) e = e.getCause();
        return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
    }

    private final class Listener implements WebSocket.Listener {
        private final ByteArrayOutputStream bin = new ByteArrayOutputStream();
        private final StringBuilder text = new StringBuilder();

        @Override public CompletionStage<?> onBinary(WebSocket w, ByteBuffer data, boolean last) {
            byte[] b = new byte[data.remaining()]; data.get(b); bin.write(b, 0, b.length);
            if (last) {
                byte[] p = bin.toByteArray(); bin.reset();
                if (p.length > 1) {
                    boolean viaGroup = (p[0] & 0x80) != 0;            // sent to us because we're in their group
                    int n = p[0] & 0x7f;
                    if (p.length > 1 + n) {
                        String from = new String(p, 1, n, StandardCharsets.UTF_8);
                        if (!m.isMuted(from) && !isBlocked(from)) { audio.play(from, p, 1 + n); Audio.Voice v = audio.voices.get(from); if (v != null) v.viaGroup = viaGroup; }
                    }
                }
            }
            w.request(1);
            return null;
        }

        @Override public CompletionStage<?> onText(WebSocket w, CharSequence data, boolean last) {
            text.append(data);
            if (last) {
                String t = text.toString(); text.setLength(0);
                if (t.startsWith("{\"t\": \"rules\"") || t.startsWith("{\"t\":\"rules\"")) {
                    int a = t.indexOf('['), b = t.lastIndexOf(']');
                    List<String> l = new ArrayList<>();
                    if (a >= 0 && b > a) for (String part : t.substring(a + 1, b).split("\",")) { String x = part.trim().replace("\"", ""); if (!x.isEmpty()) l.add(x); }
                    rules = List.copyOf(l);
                }
                else if (t.contains("\"reported\"")) {
                    var me = java.util.regex.Pattern.compile("\"error\"\\s*:\\s*\"([^\"]*)\"").matcher(t);
                    mc.execute(() -> { if (me.find()) m.error("Report not sent: " + me.group(1)); else m.info("Report sent. Our mod team gets their voice from before and after, with a transcript."); });
                }
                else if (t.contains("\"kicked\"")) {
                    var mw = java.util.regex.Pattern.compile("\"why\"\\s*:\\s*\"([^\"]*)\"").matcher(t);
                    String why = mw.find() ? mw.group(1) : "kicked";
                    kickedUntil = System.currentTimeMillis() + 10 * 60_000; lastError = why;
                    banned = why.contains("banned");
                    mc.execute(() -> m.error("Voice chat: " + why + "." + (banned ? " Think it's unfair? Press V and Appeal, or .voice appeal <why>." : "")));
                }
                else if (t.contains("\"done\"")) {
                    var mw = java.util.regex.Pattern.compile("\"what\"\\s*:\\s*\"([^\"]*)\"").matcher(t);
                    if (mw.find()) mc.execute(() -> m.info("Done: " + mw.group(1)));
                }
                else if (MOJANG.matcher(t).find()) {
                    var mn = MOJANG.matcher(t); mn.find();
                    String nonce = mn.group(1);
                    verifyState = "checking your Minecraft account with Mojang";
                    Thread th = new Thread(() -> sendText(mojangProof(nonce) ? "{\"t\":\"mojang-done\"}" : "{\"t\":\"mojang-fail\"}"), "voice-chat sign-in");
                    th.setDaemon(true); th.start();
                }
                else if (t.contains("\"verify-needed\"")) { verifyState = "waiting for BirdBot's code whisper"; System.out.println("[voice-chat] relay wants a code from BirdBot to prove your name"); }
                else if (t.contains("\"verified\"")) {
                    verifyState = null; banned = false;
                    if (!cfgFlag("seen-pointer")) { cfgFlagSet("seen-pointer"); mc.execute(() -> m.info("Voice chat is on. Press V for the menu: rules, groups, and how to block or report someone (.voice tutorial).")); }
                }
                else if (t.contains("\"token\"")) {
                    var mt = java.util.regex.Pattern.compile("\"token\"\\s*:\\s*\"([A-Za-z0-9_-]+)\"").matcher(t);
                    if (mt.find() && mc.player != null) { cfgSet("token." + mc.player.getGameProfile().name().toLowerCase(Locale.ROOT), mt.group(1)); System.out.println("[voice-chat] name proven, token saved"); }
                }
                else if (t.contains("\"muted\"")) {
                    var ms = java.util.regex.Pattern.compile("\"seconds\"\\s*:\\s*(\\d+)").matcher(t);
                    mutedUntil = System.currentTimeMillis() + (ms.find() ? Long.parseLong(ms.group(1)) * 1000 : 1_800_000);
                    String why = t.contains("creepy") ? "something creepy was heard" : "a blocked word was heard";
                    mc.execute(() -> m.error("You're muted in voice chat for " + Math.max(1, (mutedUntil - System.currentTimeMillis()) / 60000) + " min (" + why + "). Think it's unfair? Press V and Appeal, or .voice appeal <why>."));
                }
                else if (t.contains("\"unmuted\"")) { mutedUntil = 0; mc.execute(() -> m.info("You're unmuted in voice chat.")); }
                else if (t.contains("\"peers\"")) {
                    int gi = t.indexOf("\"group\"");
                    if (gi >= 0) {
                        int ga = t.indexOf('[', gi), gb = t.indexOf(']', gi);
                        List<String> gl = new ArrayList<>();
                        if (ga >= 0 && gb > ga) for (String part : t.substring(ga + 1, gb).split(",")) { String x = part.trim().replace("\"", ""); if (!x.isEmpty() && (mc.player == null || !x.equals(mc.player.getGameProfile().name()))) gl.add(x); }
                        groupMembers = List.copyOf(gl);
                        t = t.substring(0, gi);
                    }
                    int a = t.indexOf('['), b = t.lastIndexOf(']');
                    List<String> list = new ArrayList<>();
                    if (a >= 0 && b > a) for (String part : t.substring(a + 1, b).split(",")) { String s = part.trim().replace("\"", ""); if (!s.isEmpty()) list.add(s); }
                    peers = List.copyOf(list);
                }
            }
            w.request(1);
            return null;
        }

        @Override public CompletionStage<?> onClose(WebSocket w, int code, String reason) {
            if (ws == w) { ws = null; wsRoom = null; peers = List.of(); lastError = kickedUntil > System.currentTimeMillis() ? lastError : "relay closed the connection" + (reason.isEmpty() ? "" : " (" + reason + ")"); retryAt = Math.max(System.currentTimeMillis() + 5_000, kickedUntil); lookupNext = kickedUntil < System.currentTimeMillis(); }
            return null;
        }

        @Override public void onError(WebSocket w, Throwable e) {
            if (ws == w) { ws = null; wsRoom = null; peers = List.of(); lastError = "connection lost (" + rootMessage(e) + ")"; retryAt = System.currentTimeMillis() + 5_000; lookupNext = true; }
        }
    }

    // ---- every tick: keep connected, send our position, place the voices ----
    private boolean menuKeyWas, keyMoved;
    @Override public void onTick() {
        if (!keyMoved) {                                         // V opens the menu now: a talk key on V (or the old 86) moves to B
            keyMoved = true;
            int v = m.talkKey.get().getValue();
            if (v == com.mojang.blaze3d.platform.InputConstants.KEY_V || v == 86) {
                m.talkKey.set(meteordevelopment.meteorclient.utils.misc.Keybind.fromKey(com.mojang.blaze3d.platform.InputConstants.KEY_B));
                mc.execute(() -> m.info("V now opens the Voice Chat menu. Hold B to talk (change it in the menu)."));
            }
        }
        boolean menuKey = Compat.keyDown(menuKeyCode());
        if (menuKey && !menuKeyWas && Compat.screen() == null) openMenu();
        menuKeyWas = menuKey;
        if (Compat.screen() instanceof VoiceMenu vm) vm.update();
        pttDown = pttHeld();
        long now = System.currentTimeMillis();
        if (now - lastMicLog > 5000) {
            lastMicLog = now;
            long frames = audio.frames;
            if (frames == micFramesSeen && frames > 0 && m.isActive()) System.out.println("[voice-chat] the mic has stopped giving sound (" + frames + " chunks so far)" + (audio.micError != null ? ": " + audio.micError : ""));
            if (false) System.out.println("[voice-chat] mic frames so far " + frames + ", level " + audio.micLevel + (audio.micError != null ? ", mic problem: " + audio.micError : ""));
            micFramesSeen = frames;
        }
        if (mc.player == null || mc.level == null) { if (ws != null) disconnect("left the world"); return; }
        String room = room();
        if (ws != null && !room.equals(wsRoom)) disconnect("changed server");
        if (!room.equals("6b6t.org")) {                             // names are proven by BirdBot, which only plays on 6b6t
            if (ws != null) disconnect("not on 6b6t");
            lastError = "Voice Chat only works on 6b6t.org";
            return;
        }
        if (ws == null && !connecting && System.currentTimeMillis() >= retryAt) connect(room);

        if (ticks % 100 == 0 && ws != null) { sendText("{\"t\":\"group\",\"g\":\"" + groupId() + "\"}"); sendBlocks(); }
        if (++ticks % 10 == 0 && ws != null) {
            // No coordinates leave your game: only the names of players you have loaded within 96 blocks.
            // The relay passes voice between two players only if one of them has the other loaded and close.
            StringBuilder nb = new StringBuilder("{\"t\":\"near\",\"names\":[");
            int k = 0;
            for (AbstractClientPlayer p : mc.level.players()) {
                if (p == mc.player || p.distanceTo(mc.player) > 96) continue;
                nb.append(k++ > 0 ? "," : "").append('"').append(p.getGameProfile().name().replaceAll("[^A-Za-z0-9_.]", "")).append('"');
                if (k >= 100) break;
            }
            sendText(nb.append("]}").toString());
        }

        double yaw = Math.toRadians(mc.player.getYRot());
        double rx = -Math.cos(yaw), rz = -Math.sin(yaw);              // the direction of our right ear
        double max = m.range.get(), vol = m.volume.get();
        Map<String, AbstractClientPlayer> seen = new HashMap<>();
        for (AbstractClientPlayer p : mc.level.players()) seen.put(p.getGameProfile().name(), p);
        for (var e : audio.voices.entrySet()) {
            Audio.Voice v = e.getValue();
            AbstractClientPlayer p = seen.get(e.getKey());
            double mine = playerVolume(e.getKey());
            if (p == mc.player || m.isMuted(e.getKey())) { v.left = v.right = 0; continue; }
            if (p == null) {                                             // not loaded: only group members are heard, from the middle
                float g = v.viaGroup ? (float) (vol * mine) : 0;
                v.left = v.right = g; continue;
            }
            double dx = p.getX() - mc.player.getX(), dy = p.getY() - mc.player.getY(), dz = p.getZ() - mc.player.getZ();
            double d = Math.sqrt(dx * dx + dy * dy + dz * dz);
            double fade = d >= max ? 0 : 1 - d / max;                    // even fade: loses the same amount every block
            if (v.viaGroup) fade = Math.max(fade, 0.7);                  // group: never fades away
            fade *= mine;
            double flat = Math.sqrt(dx * dx + dz * dz);
            double pan = flat < 0.5 ? 0 : (dx * rx + dz * rz) / flat * 0.8;   // -1 left .. 1 right
            double angle = (pan + 1) * Math.PI / 4;
            v.left = (float) (vol * fade * Math.cos(angle) * Math.sqrt(2));
            v.right = (float) (vol * fade * Math.sin(angle) * Math.sqrt(2));
        }
        long old = System.currentTimeMillis() - 30_000;
        audio.voices.entrySet().removeIf(e -> e.getValue().lastHeard < old);
    }

    @Override public void onRender(Render2DEvent event) {
        if (mc.player == null) return;
        long now = System.currentTimeMillis();
        if (headTags()) heads(event, now);
        if (!m.showTalking.get()) return;
        List<String> lines = new ArrayList<>();
        if (talking) lines.add("you are talking");
        for (var e : audio.voices.entrySet()) if (now - e.getValue().lastHeard < 300 && (e.getValue().left > 0 || e.getValue().right > 0)) lines.add(e.getKey());
        if (ws == null && lastError != null) lines.add("voice: " + lastError);
        else if (verifyState != null) lines.add("voice: " + verifyState);
        if (now < mutedUntil) lines.add("voice: you're muted for " + Math.max(1, (mutedUntil - now) / 60000) + " min");
        if (lines.isEmpty()) return;
        TextRenderer tr = TextRenderer.get();
        Compat.beginText(tr, event.graphics);
        double y = 4;
        for (String s : lines) { tr.render(s, 4, y, s.startsWith("voice:") ? new Color(255, 120, 120) : new Color(95, 211, 141), true); y += tr.getHeight(true) + 1; }
        tr.end();
    }

    // ---- settings kept by the voice code itself (so they hot-load): .minecraft/voice-chat/config.properties ----
    private final Properties cfg = new Properties();
    private boolean cfgLoaded;
    private Path cfgFile() { return mc.gameDirectory.toPath().resolve("voice-chat/config.properties"); }
    private String cfg(String k, String def) {
        if (!cfgLoaded) { cfgLoaded = true; try (var in = Files.newInputStream(cfgFile())) { cfg.load(in); } catch (Exception ignored) { } }
        return cfg.getProperty(k, def);
    }
    private void cfgSet(String k, String v) {
        cfg("", "");
        if (v == null) cfg.remove(k); else cfg.setProperty(k, v);
        try { Files.createDirectories(cfgFile().getParent()); try (var out = Files.newOutputStream(cfgFile())) { cfg.store(out, "Voice Chat by _abird_"); } } catch (Exception ignored) { }
    }
    private double playerVolume(String name) {
        try { return Double.parseDouble(cfg("vol." + name.toLowerCase(Locale.ROOT), "100")) / 100; } catch (NumberFormatException e) { return 1; }
    }

    @Override public String command(String args) {
        String[] a = args.trim().split("\\s+");
        String c = a[0].toLowerCase(Locale.ROOT);
        switch (c) {
            case "help": return String.join("\n",
                "V - open the Voice Chat menu   .voice - status   .voice on / off   .voice reload",
                ".voice group <name> [password] - talk to everyone in that group at any distance   .voice group leave",
                ".voice vol <player> <0-300> - that player's volume in %   .voice mute / unmute <player>",
                ".voice gate <0-1 | off> - cut your mic below that level (try 0.2 in a noisy room)",
                ".voice agc on / off - even out how loud you are (on by default)",
                ".voice report <player> <reason> - saves their voice from before and after for our mod team to check",
                ".voice block / unblock <player> - neither of you hears the other   .voice rules - the blocked words",
                ".voice tutorial - how to block or report someone   .voice appeal <why> - if you were muted or banned",
                "Mod team: .voice ban <player> [hours]   .voice unban / kick / pardon <player>   Owner: .voice mod add / remove <player>",
                ".voice url <address> | .voice url auto");
            case "appeal": {
                if (!punished()) return "You're not muted or banned in voice chat.";
                if (a.length < 2) return "Usage: .voice appeal <why it was unfair>";
                appeal(String.join(" ", Arrays.copyOfRange(a, 1, a.length)), r -> m.info(r));
                return "Sending your appeal...";
            }
            case "pardon": {
                if (a.length < 2) return "Usage: .voice pardon <player> - lift their voice mute and ban (owner only)";
                sendText("{\"t\":\"pardon\",\"name\":\"" + a[1].replaceAll("[^A-Za-z0-9_.]", "") + "\"}");
                return "Asked the relay to pardon " + a[1] + " (mod team only).";
            }
            case "mod": {
                if (a.length < 3 || !(a[1].equalsIgnoreCase("add") || a[1].equalsIgnoreCase("remove")))
                    return "Usage: .voice mod add <player> / .voice mod remove <player>  (owner only). Mods can ban, kick and pardon, and get report and appeal whispers from BirdBot.";
                sendText("{\"t\":\"mod\",\"op\":\"" + a[1].toLowerCase(Locale.ROOT) + "\",\"name\":\"" + a[2].replaceAll("[^A-Za-z0-9_.]", "") + "\"}");
                return "Asked the relay to " + a[1].toLowerCase(Locale.ROOT) + " " + a[2] + " (owner only).";
            }
            case "tutorial": case "how":
                return String.join("\n", TUTORIAL);
            case "rules":
                return rules.isEmpty() ? "No word list from the relay yet." : "Not allowed in voice chat (you get muted): " + String.join(", ", rules)
                    + ". Creepy stuff (asking kids' age, if they're alone, for pics, to move to Snapchat...) is reported to our mod team.";
            case "report": {
                if (a.length < 2) return "Usage: .voice report <player> <reason>";
                String why = a.length > 2 ? String.join(" ", Arrays.copyOfRange(a, 2, a.length)) : "";
                String err = report(a[1], why);
                return err != null ? err : "Sending the report on " + a[1] + "...";
            }
            case "block": case "unblock":
                if (a.length < 2) return "Usage: .voice " + c + " <player>   Blocked: " + (blockedList().isEmpty() ? "nobody" : String.join(", ", blockedList()));
                block(a[1], c.equals("block"));
                return c.equals("block") ? "Blocked " + a[1] + ": you won't hear each other in voice chat." : "Unblocked " + a[1] + ".";
            case "ban": case "unban": case "kick": {
                if (a.length < 2) return "Usage: .voice ban <player> [hours]   .voice unban <player>   .voice kick <player>   (owner only)";
                String hours = c.equals("ban") && a.length > 2 ? a[2].replaceAll("[^0-9.]", "") : "0";
                if (hours.isEmpty()) hours = "0";
                sendText("{\"t\":\"" + c + "\",\"name\":\"" + a[1].replaceAll("[^A-Za-z0-9_.]", "") + "\",\"hours\":" + hours + "}");
                return "Asked the relay to " + c + " " + a[1] + " (mod team only).";
            }
            case "group": {
                if (a.length < 2) return group().isEmpty() ? "You're not in a group. .voice group <name> [password] to join one." : "Group: " + group() + (groupHasPassword() ? " (with a password)" : "") + ". .voice group leave to leave.";
                if (a[1].equalsIgnoreCase("leave") || a[1].equalsIgnoreCase("off")) { joinGroup("", ""); return "Left your group."; }
                String err = joinGroup(a[1], a.length > 2 ? a[2] : "");
                if (err != null) return err;
                return "Joined group " + group() + (groupHasPassword() ? " with a password" : "") + ": everyone in it hears you at any distance (and you them)."
                    + (groupHasPassword() ? " Only people with the same name AND password can join." : " Anyone who types the same name can join; add a password to keep it private.");
            }
            case "vol":
                if (a.length < 3) return "Usage: .voice vol <player> <0-300>";
                try {
                    int v = Math.max(0, Math.min(300, Integer.parseInt(a[2].replace("%", ""))));
                    cfgSet("vol." + a[1].toLowerCase(Locale.ROOT), v == 100 ? null : String.valueOf(v));
                    return a[1] + "'s volume: " + v + "%.";
                } catch (NumberFormatException e) { return "Give a number from 0 to 300."; }
            case "gate":
                if (a.length < 2) return "Noise gate: " + cfg("gate", "off") + ". Your mic level right now: " + String.format(Locale.ROOT, "%.2f", audio.micLevel) + ".";
                if (a[1].equalsIgnoreCase("off")) { cfgSet("gate", null); return "Noise gate off."; }
                try { double v = Math.max(0, Math.min(1, Double.parseDouble(a[1]))); cfgSet("gate", String.valueOf(v)); return "Noise gate at " + v + ": your mic is cut when it's quieter than that."; }
                catch (NumberFormatException e) { return "Give a number from 0 to 1, or off."; }
            case "agc":
                if (a.length < 2) return "Auto volume: " + cfg("agc", "on") + ".";
                cfgSet("agc", a[1].equalsIgnoreCase("off") ? "off" : null);
                return "Auto volume " + (a[1].equalsIgnoreCase("off") ? "off" : "on") + ".";
            default: return null;
        }
    }

    // ---- mic clean-up: remove rumble, even out the volume, optional noise gate ----
    private double hpX, hpY, agcGain = 1, gateOpen;
    private void clean(short[] s) {
        double gain = m.micGain.get(), sq = 0;
        float[] x = new float[s.length];
        for (int i = 0; i < s.length; i++) {                     // high-pass at about 90 Hz (desk bumps, fans, wind)
            double in = s[i];
            hpY = 0.988 * (hpY + in - hpX); hpX = in;
            x[i] = (float) hpY; sq += hpY * hpY;
        }
        double rms = Math.sqrt(sq / s.length);
        double gate = 0;
        try { gate = Double.parseDouble(cfg("gate", "0")); } catch (NumberFormatException ignored) { }
        boolean loud = rms / 8000 >= gate;
        gateOpen = loud ? 1 : Math.max(0, gateOpen - 0.15);       // close over about 140 ms, not with a click
        if (!cfg("agc", "on").equals("off") && loud && rms > 150) {
            double want = Math.max(0.5, Math.min(6, 3000 / rms));   // aim for about -20 dB
            agcGain += (want - agcGain) * (want < agcGain ? 0.3 : 0.03);   // down fast, up slowly
        }
        double g = gain * (cfg("agc", "on").equals("off") ? 1 : agcGain) * gateOpen;
        for (int i = 0; i < s.length; i++) {
            double y = x[i] * g;
            if (Math.abs(y) > 24000) y = Math.signum(y) * (24000 + (Math.abs(y) - 24000) * 0.25);   // soft limit
            s[i] = (short) Math.max(-32768, Math.min(32767, y));
        }
    }

    // ---- "6b vc" over the heads of players who have the mod: green while talking, red if muted or blocked ----
    public boolean headTags() { return !cfg("heads", "on").equals("off"); }
    public void setHeadTags(boolean on) { cfgSet("heads", on ? null : "off"); }
    private void heads(Render2DEvent event, long now) {
        if (ws == null) return;
        TextRenderer tr = null;
        java.util.Set<String> withMod = new java.util.HashSet<>(peers);
        for (AbstractClientPlayer p : mc.level.players()) {
            String name = p.getGameProfile().name();
            boolean me = p == mc.player;
            if (!me && !withMod.contains(name)) continue;
            if (me && mc.options.getCameraType().isFirstPerson()) continue;
            if (!me && p.distanceTo(mc.player) > 64) continue;
            Audio.Voice v = audio.voices.get(name);
            boolean speaking = me ? talking : v != null && now - v.lastHeard < 300;
            boolean silenced = !me && (m.isMuted(name) || isBlocked(name));
            var pos = new org.joml.Vector3d(p.getX(), p.getY() + p.getBbHeight() + 0.85, p.getZ());
            if (!meteordevelopment.meteorclient.utils.render.NametagUtils.to2D(pos, 1)) continue;
            if (tr == null) { tr = TextRenderer.get(); Compat.beginText(tr, event.graphics); }
            String mark = silenced ? "6b vc (muted)" : speaking ? "((( 6b vc )))" : "6b vc";
            Color c = silenced ? new Color(255, 100, 100) : speaking ? new Color(85, 255, 85) : new Color(200, 200, 200);
            tr.render(mark, pos.x - tr.getWidth(mark, true) / 2, pos.y, c, true);
        }
        if (tr != null) tr.end();
    }

    // Proves the name with Mojang, like joining a normal server: the game tells Mojang "I'm joining <id>", the relay then asks
    // Mojang whether this name did. The login token only goes to Mojang. The id is built here from a fixed label, so the relay
    // can't pick a real server's id. Cracked accounts fail this and get BirdBot's code instead.
    private static final java.util.regex.Pattern MOJANG = java.util.regex.Pattern.compile("\"t\"\\s*:\\s*\"mojang\"\\s*,\\s*\"nonce\"\\s*:\\s*\"([0-9a-f]{32})\"");
    private boolean mojangProof(String nonce) {
        try {
            var user = mc.getUser();
            byte[] h = java.security.MessageDigest.getInstance("SHA-1").digest(("6b6t-voice-chat|" + nonce).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder id = new StringBuilder();
            for (byte b : h) id.append(String.format("%02x", b));
            mc.services().sessionService().joinServer(user.getProfileId(), user.getAccessToken(), id.toString());
            System.out.println("[voice-chat] proved the name with Mojang");
            return true;
        } catch (Throwable e) {
            System.out.println("[voice-chat] no Mojang sign-in (" + e.getClass().getSimpleName() + "), BirdBot will whisper a code");
            return false;
        }
    }

    private static final java.util.regex.Pattern CODE = java.util.regex.Pattern.compile("^(?:\\[[^\\]]*\\] )*_BirdBot_ whispers: voice code (\\d{6})");   // 6b6t puts "[<name> head] " in front
    @Override public boolean onChat(String text) {
        var mt = CODE.matcher(text.trim());
        if (!mt.find()) return false;
        sendText("{\"t\":\"verify\",\"code\":\"" + mt.group(1) + "\"}");
        System.out.println("[voice-chat] got BirdBot's code, sending it to the relay");
        return true;                                  // hide the whisper
    }

    // ---- rules, blocking, reports ----
    public static final String[] TUTORIAL = {
        "1. Press V to open the Voice Chat menu (in game, not in chat).",
        "2. Go to the Players tab and find their name.",
        "3. Press Block: you stop hearing them AND they stop hearing you, right away. It stays until you press Unblock.",
        "   (Mute only stops you hearing them; they still hear you.)",
        "4. Press Report, say what happened, and press Send.",
        "   Our mod team gets their voice from the 5 minutes before and the 15 minutes after, written out, and can ban them.",
        "   Nobody else is told who reported. False reports waste everyone's time.",
        "No menu? Type .voice block <name> or .voice report <name> <what happened> in chat.",
        "If someone asks your age, where you live, for pics, or to move to Snapchat/Discord DMs: don't answer, block, report.",
    };
    // ---- appeals (works while muted or banned: a plain web request, the saved token proves the name) ----
    volatile String lastBase;
    volatile boolean banned;
    public boolean punished() { return banned || System.currentTimeMillis() < mutedUntil; }
    public void appeal(String why, java.util.function.Consumer<String> done) {
        String base = lastBase;
        String name = mc.player != null ? mc.player.getGameProfile().name() : null;
        if (base == null || name == null) { done.accept("Not connected to the relay yet."); return; }
        String token = cfg("token." + name.toLowerCase(Locale.ROOT), "");
        if (token.isEmpty()) { done.accept("Your name isn't proven yet, so an appeal can't be sent. Ask our mod team on Discord."); return; }
        String body = "name=" + URLEncoder.encode(name, StandardCharsets.UTF_8) + "&token=" + URLEncoder.encode(token, StandardCharsets.UTF_8)
            + "&why=" + URLEncoder.encode(why.length() > 500 ? why.substring(0, 500) : why, StandardCharsets.UTF_8);
        var req = java.net.http.HttpRequest.newBuilder(URI.create(base.replaceFirst("^ws", "http") + "/appeal")).timeout(Duration.ofSeconds(10))
            .header("Content-Type", "application/x-www-form-urlencoded").POST(java.net.http.HttpRequest.BodyPublishers.ofString(body)).build();
        http.sendAsync(req, java.net.http.HttpResponse.BodyHandlers.ofString()).whenComplete((r, e) -> {
            String msg = e != null ? "Couldn't reach the relay: " + rootMessage(e) : r.body();
            mc.execute(() -> done.accept(msg));
        });
    }

    public boolean cfgFlag(String k) { return cfg(k, null) != null; }
    public void cfgFlagSet(String k) { cfgSet(k, "1"); }
    volatile List<String> rules = List.of();
    volatile long kickedUntil;
    public List<String> rules() { return rules; }
    public List<String> blockedList() {
        List<String> l = new ArrayList<>();
        for (String x : cfg("blocked", "").split(",")) if (!x.isBlank()) l.add(x.trim());
        return l;
    }
    public boolean isBlocked(String name) { return blockedList().contains(name.toLowerCase(Locale.ROOT)); }
    public void block(String name, boolean on) {
        List<String> l = blockedList(); String n = name.toLowerCase(Locale.ROOT);
        l.remove(n); if (on) l.add(n);
        cfgSet("blocked", l.isEmpty() ? null : String.join(",", l));
        sendBlocks();
    }
    private void sendBlocks() {
        StringBuilder b = new StringBuilder("{\"t\":\"block\",\"names\":[");
        List<String> l = blockedList();
        for (int i = 0; i < l.size(); i++) b.append(i > 0 ? "," : "").append('"').append(l.get(i).replaceAll("[^a-z0-9_.]", "")).append('"');
        sendText(b.append("]}").toString());
    }
    public String report(String name, String why) {
        if (ws == null) return "Not connected to voice chat.";
        if (!name.matches("[A-Za-z0-9_.]{3,17}")) return "That's not a player name.";
        why = why.replaceAll("[\"\\\\]", "").trim(); if (why.length() > 200) why = why.substring(0, 200);
        sendText("{\"t\":\"report\",\"name\":\"" + name + "\",\"why\":\"" + why + "\"}");
        return null;
    }

    // ---- for the menu ----
    private int menuKeyCode() {
        try { return Integer.parseInt(cfg("menu-key", String.valueOf(com.mojang.blaze3d.platform.InputConstants.KEY_V))); } catch (NumberFormatException e) { return com.mojang.blaze3d.platform.InputConstants.KEY_V; }
    }
    public void openMenu() { Compat.setScreen(new VoiceMenu(m, this)); }
    public float micLevel() { return audio.micLevel; }
    public boolean isTalking() { return talking; }
    public String group() { return cfg("group", ""); }
    public boolean groupHasPassword() { return !cfg("group-pass", "").isEmpty(); }
    /** What the relay sees: the plain name, or (with a password) a hash of name + password, so the relay never sees
     *  the password and people with the wrong one land in a different, empty group. */
    String groupId() {
        String g = group();
        if (g.isEmpty() || !groupHasPassword()) return g;
        try {
            byte[] h = java.security.MessageDigest.getInstance("SHA-256").digest((g + "\n" + cfg("group-pass", "")).getBytes(StandardCharsets.UTF_8));
            StringBuilder b = new StringBuilder("p-");
            for (int i = 0; i < 12; i++) b.append(String.format("%02x", h[i]));
            return b.toString();
        } catch (Exception e) { return g; }
    }
    /** Joins (or with an empty name leaves) a group; returns an error or null. */
    public String joinGroup(String name, String password) {
        if (name.isEmpty()) { cfgSet("group", null); cfgSet("group-pass", null); sendText("{\"t\":\"group\",\"g\":\"\"}"); return null; }
        String g = name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_-]", "");
        if (g.isEmpty() || g.length() > 32) return "Group names: letters, numbers, _ and -, up to 32.";
        if (password.length() > 64) return "Passwords: up to 64 characters.";
        cfgSet("group", g); cfgSet("group-pass", password.isEmpty() ? null : password);
        sendText("{\"t\":\"group\",\"g\":\"" + groupId() + "\"}");
        return null;
    }
    public List<String> groupMembers() { return groupMembers; }
    public List<String> peers() {
        List<String> l = new ArrayList<>(peers);
        if (mc.player != null) l.remove(mc.player.getGameProfile().name());
        return l;
    }
    public double gate() { try { return Double.parseDouble(cfg("gate", "0")); } catch (NumberFormatException e) { return 0; } }
    public boolean agc() { return !cfg("agc", "on").equals("off"); }
    public int playerVolumePercent(String name) { return (int) Math.round(playerVolume(name) * 100); }
    public String shortStatus() {
        if (ws == null) return "Not connected" + (lastError != null ? ": " + lastError : connecting ? " (connecting...)" : "") + (banned ? " - you can appeal below" : "");
        if (verifyState != null) return "Connected - " + verifyState;
        if (System.currentTimeMillis() < mutedUntil) return "Connected - you're muted for " + Math.max(1, (mutedUntil - System.currentTimeMillis()) / 60000) + " min";
        return "Connected (" + wsRoom + ")" + (m.mode.get() == VoiceChat.Mode.PushToTalk ? " - hold " + m.talkKey.get() + " to talk" : "");
    }

    @Override public void reconnect() { disconnect("relay changed"); retryAt = 0; }

    @Override public String status() {
        if (!m.isActive()) return "Voice Chat is off. Turn on the voice-chat module (or .voice on).";
        StringBuilder b = new StringBuilder();
        b.append(ws != null ? "Connected to the relay (room " + wsRoom + "). " : "Not connected" + (lastError != null ? ": " + lastError : connecting ? " (connecting)" : "") + ". ");
        List<String> others = new ArrayList<>(peers);
        if (mc.player != null) others.remove(mc.player.getGameProfile().name());
        b.append(others.isEmpty() ? "Nobody else with the mod is on this server. " : "With the mod here: " + String.join(", ", others) + ". ");
        b.append("Mode ").append(m.mode.get()).append(m.mode.get() == VoiceChat.Mode.PushToTalk ? " (hold " + m.talkKey.get() + ")" : "").append(". ");
        b.append(String.format(Locale.ROOT, "Mic level %.2f.", audio.micLevel));
        if (!cfg("group", "").isEmpty()) b.append(" Group ").append(cfg("group", "")).append(".");
        if (verifyState != null) b.append(" Can't talk yet: ").append(verifyState).append(".");
        if (System.currentTimeMillis() < mutedUntil) b.append(" Muted for ").append(Math.max(1, (mutedUntil - System.currentTimeMillis()) / 60000)).append(" min.");
        if (!cfg("gate", "off").equals("off")) b.append(" Noise gate ").append(cfg("gate", "")).append(".");
        if (audio.micError != null) b.append(" Mic problem: ").append(audio.micError).append(".");
        if (audio.speakerError != null) b.append(" Speaker problem: ").append(audio.speakerError).append(".");
        return b.toString();
    }
}
