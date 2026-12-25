package voicechat;

// Author: _abird_

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import meteordevelopment.meteorclient.commands.Command;
import net.minecraft.client.multiplayer.ClientSuggestionProvider;

public class VoiceCommand extends Command {
    private final VoiceChat vc;

    public VoiceCommand(VoiceChat vc) {
        super("voice", "Voice Chat: .voice (status), .voice on/off, .voice mute <player>, .voice unmute <player>, .voice url <relay address>, .voice reload, .voice help. By _abird_.");
        this.vc = vc;
    }

    private java.util.List<String> online() {
        return mc.getConnection() == null ? java.util.List.of() : mc.getConnection().getOnlinePlayers().stream().map(p -> p.getProfile().name()).toList();
    }

    @Override
    public void build(LiteralArgumentBuilder<ClientSuggestionProvider> builder) {
        builder.executes(c -> { info(vc.status()); return SINGLE_SUCCESS; });
        builder.then(literal("reload").executes(c -> { vc.reload(true); return SINGLE_SUCCESS; }));
        builder.then(literal("status").executes(c -> { info(vc.status()); return SINGLE_SUCCESS; }));
        builder.then(literal("on").executes(c -> { if (!vc.isActive()) vc.toggle(); info("Voice Chat on."); return SINGLE_SUCCESS; }));
        builder.then(literal("off").executes(c -> { if (vc.isActive()) vc.toggle(); info("Voice Chat off."); return SINGLE_SUCCESS; }));
        builder.then(literal("mute").then(argument("player", StringArgumentType.word())
            .suggests((ctx, sb) -> suggest(online(), sb))
            .executes(c -> { String p = StringArgumentType.getString(c, "player"); vc.mute(p, true); info("Muted " + p + "."); return SINGLE_SUCCESS; })));
        builder.then(literal("unmute").then(argument("player", StringArgumentType.word())
            .suggests((ctx, sb) -> suggest(vc.muted.get(), sb))
            .executes(c -> { String p = StringArgumentType.getString(c, "player"); vc.mute(p, false); info("Unmuted " + p + "."); return SINGLE_SUCCESS; })));
        builder.then(argument("args", StringArgumentType.greedyString())        // anything else goes to the hot-loaded code
            .suggests((ctx, sb) -> suggest(java.util.List.of("help", "group", "vol", "gate", "agc", "reload", "mute", "unmute", "url", "on", "off"), sb))
            .executes(c -> { for (String line : vc.command(StringArgumentType.getString(c, "args")).split("\n")) info(line); return SINGLE_SUCCESS; }));
        builder.then(literal("url").then(argument("address", StringArgumentType.greedyString())
            .executes(c -> {
                String u = StringArgumentType.getString(c, "address").trim();
                if (!u.matches("(?i)(https?|wss?)://[a-z0-9.:-]+/?")) { error("That doesn't look like a relay address: " + u); return SINGLE_SUCCESS; }
                vc.setRelay(u); info("Relay set to " + u + ", reconnecting."); return SINGLE_SUCCESS;
            })));
    }

    private static java.util.concurrent.CompletableFuture<com.mojang.brigadier.suggestion.Suggestions> suggest(Iterable<String> options, com.mojang.brigadier.suggestion.SuggestionsBuilder sb) {
        String typed = sb.getRemaining().toLowerCase(java.util.Locale.ROOT);
        for (String o : options) if (o.toLowerCase(java.util.Locale.ROOT).startsWith(typed)) sb.suggest(o);
        return sb.buildFuture();
    }
}
