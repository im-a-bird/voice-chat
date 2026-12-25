# Voice Chat for 6b6t

Client-side proximity voice chat for **6b6t.org**, as a Meteor Client addon (Fabric, Minecraft 26.3). No server plugin:
voice goes through a small relay run by \_abird\_. Made by **\_abird\_**.

**Players: see [HOW-TO-INSTALL.md](HOW-TO-INSTALL.md)** (install, keys, rules, block / report / appeal, privacy).

## What's in here
- `src/main/java/voicechat/`
  - `VoiceChat.java`: the Meteor module (settings) and the loader. In the test build it can hot-reload the rest of the code from `.minecraft/hot/voice-chat.jar`; the release build (`build-version.sh`) cuts that out, so the release jar never loads code at runtime.
  - `VoiceLogic.java`: the connection to the relay, push to talk / voice activation, distance fade and left/right, groups, block, report, appeal, name proof.
  - `VoiceMenu.java`: the menu on V.
  - `Audio.java`: microphone and speaker, Opus 48 kHz encode and decode.
  - `Audio_opus/`: Concentus 1.0.2 (pure-Java Opus, BSD license, see THIRD-PARTY-NOTICES.txt), package renamed.
- `build.sh` (test build) and `build-version.sh` (release build for 26.3, 26.2 or 26.1).
- `Compat.java` + `patches/`: the few calls that differ between Minecraft versions.

## What the mod sends
- Your Minecraft name, the server (it only connects on 6b6t.org), a saved token that proves your name, your group name if you join one,
  and every 0.5 s the **names** of players you have loaded within 96 blocks. **No coordinates.**
- Your voice (Opus, 20 ms packets) while you talk.
- Block lists, reports and appeals when you use them.

It doesn't read files outside its own `voice-chat/` config folder, and it doesn't download or run code.

## Building
Java 25. Put a `classpath.txt` next to `build.sh`: one line, `:`-separated, with the Minecraft 26.3 client jar (Mojang names),
Fabric Loader, Meteor Client for 26.3 and the libraries they use (LWJGL, brigadier, ...). Then:

    ./build-version.sh 26.3 <minecraft-26.3-client.jar> <meteor-client jar> <fabric-api jar>
    # release/voice-chat-1.0.0+26.3.jar; same for 26.2 and 26.1 (their small API differences are in patches/<version>/Compat.java)

## License
MIT, © 2026 \_abird\_. Concentus is BSD (see THIRD-PARTY-NOTICES.txt).
