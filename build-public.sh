#!/bin/bash
# Builds the public Voice Chat jar (to send to people / upload): the same mod without hot reload,
# so it never loads code from anywhere at runtime. By _abird_.
set -e
cd "$(dirname "$0")"
CP=$(cat classpath.txt)
rm -rf build-public && mkdir -p build-public/src build-public/out release
cp -r src/main/java/. build-public/src/
python3 - build-public/src/voicechat/VoiceChat.java <<'PY'
import re, sys
p = sys.argv[1]; s = open(p).read()
s, n = re.subn(r"// HOT-START.*?// HOT-END", 'if (tellIfNone) info("This is the release build: update by replacing the jar.");', s, flags=re.S)
assert n == 1, "hot markers missing"
s = s.replace('.defaultValue(true).build());\n\n    private VoiceRunner', '.defaultValue(false).visible(() -> false).build());\n\n    private VoiceRunner', 1)
s = s.replace('.description("Load new voice code from hot/voice-chat.jar as soon as it changes (for testing).")', '.description("Not used in the release build.")')
open(p, "w").write(s)
PY
javac -encoding UTF-8 --release 25 -nowarn -d build-public/out -cp "$CP" $(find build-public/src -name '*.java')
cp -r src/main/resources/* build-public/out/
cp LICENSE THIRD-PARTY-NOTICES.txt build-public/out/ 2>/dev/null || true
(cd build-public/out && jar cf ../../release/voice-chat-1.0.0+26.3.jar .)
if unzip -p release/voice-chat-1.0.0+26.3.jar voicechat/VoiceChat.class | strings | grep -q defineClass; then echo "ERROR: class loading still in the release jar"; exit 1; fi
ls -la release/voice-chat-1.0.0+26.3.jar
echo "release jar ok (no hot reload, no runtime code loading)"
