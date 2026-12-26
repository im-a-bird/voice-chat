# Voice Chat for 6b6t

Client-side proximity voice chat for **6b6t.org**, as a Meteor Client addon (Fabric; Minecraft 26.4, 26.3, 26.2, 26.1, 1.21.11, 1.21.10). No server plugin:
voice goes through a small relay run by \_abird\_. Made by **\_abird\_**.

**Players: see [HOW-TO-INSTALL.md](HOW-TO-INSTALL.md)** (install, keys, rules, block / report / appeal, privacy).

## What's in here
- `src/main/java/voicechat/`
  - `VoiceChat.java`: the Meteor module (settings) and the loader. In the test build it can hot-reload the rest of the code from `.minecraft/hot/voice-chat.jar`; the release build (`build-version.sh`) cuts that out, so the release jar never loads code at runtime.
  - `VoiceLogic.java`: the connection to the relay, push to talk / voice activation, distance fade and left/right, groups, block, report, appeal, name proof.
  - `VoiceMenu.java`: the menu on V.
  - `Audio.java`: microphone and speaker, Opus 48 kHz encode and decode.
  - `Audio_opus/`: Concentus 1.0.2 (pure-Java Opus, BSD license, see THIRD-PARTY-NOTICES.txt), package renamed.
- `build.sh` (test build), `build-version.sh` (release, 26.x) and `build-legacy.sh` + `legacy/` (release, 1.21.x).
- `Compat.java` + `patches/`: the few calls that differ between Minecraft versions.

## What the mod sends
- Your Minecraft name, the server (it only connects on 6b6t.org), a saved token that proves your name (got once, from a Mojang sign-in check or, for cracked accounts, a code \_BirdBot\_ whispers), your group name if you join one,
  and every 0.5 s the **names** of players you have loaded within 96 blocks. **No coordinates.**
- Your voice (Opus, 20 ms packets) while you talk.
- Block lists, reports and appeals when you use them.

It doesn't read files outside its own `voice-chat/` config folder, and it doesn't download or run code.

## Versions
26.4 (and 26.4.1), 26.3, 26.2, 26.1 (26.1.x), 1.21.11, 1.21.10. One source; the few calls that differ live in
`Compat.java` (and `patches/<version>/`, where `fix.py` adjusts names that changed between versions).

## Building
- 26.x (Mojang names at runtime, no remapping), Java 25: put a `classpath.txt` next to `build-version.sh` (one line,
  `:`-separated: the libraries Minecraft and Meteor use, like LWJGL and brigadier), then
  `./build-version.sh 26.3 <minecraft-26.3-client.jar> <meteor-client jar> <fabric-api jar>`
- 1.21.x (obfuscated, remapped with Fabric Loom): put Meteor's jar at `deps/<version>/meteor-client-<version>.jar` and
  Orbit at `deps/orbit-0.2.4.jar`, then `./build-legacy.sh 1.21.10` (Gradle 9 on Java 21+).
- `build.sh` is the test build with hot reload; the release builds cut hot reload out.

## License
MIT, © 2026 \_abird\_. Concentus is BSD (see THIRD-PARTY-NOTICES.txt).
