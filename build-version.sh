#!/bin/bash
# Builds the release jar for another Minecraft version: ./build-version.sh <label> <minecraft jar> <meteor jar> <fabric-api jar>
# label is what goes in the file name and fabric.mod.json, for example 26.2 or 26.1. By _abird_.
set -e
cd "$(dirname "$0")"
LABEL="$1"; MCJAR="$2"; METEOR="$3"; FAPI="$4"
BASE=$(tr ':' '\n' < classpath.txt | grep -v -e "minecraft-26.3-client.jar" -e "meteor-client-" -e "fabric-api-" -e "VolytraFly" | paste -sd: -)
AUTH=""                                       # this version's Mojang authlib (for the sign-in proof), ahead of the older one in BASE
for d in "deps/$LABEL" "deps/$LABEL.1"; do [ -f "$d/authlib.jar" ] && AUTH="$d/authlib.jar:" && break; done
CP="$AUTH$MCJAR:$METEOR:$FAPI:$BASE"
W="build-$LABEL"
rm -rf "$W" && mkdir -p "$W/src" "$W/out" release
cp -r src/main/java/. "$W/src/"
python3 - "$W/src/voicechat/VoiceChat.java" <<'PY'
import re, sys
p = sys.argv[1]; s = open(p).read()
s, n = re.subn(r"// HOT-START.*?// HOT-END", 'if (tellIfNone) info("This is the release build: update by replacing the jar.");', s, flags=re.S)
assert n == 1, "hot markers missing"
s = s.replace('.defaultValue(true).build());\n\n    private VoiceRunner', '.defaultValue(false).visible(() -> false).build());\n\n    private VoiceRunner', 1)
s = s.replace('.description("Load new voice code from hot/voice-chat.jar as soon as it changes (for testing).")', '.description("Not used in the release build.")')
open(p, "w").write(s)
PY
if [ -d "patches/$LABEL" ]; then                                    # per-version source changes, if any
  find "patches/$LABEL" -name '*.java' | while read f; do rel="${f#patches/$LABEL/}"; mkdir -p "$W/src/$(dirname "$rel")"; cp "$f" "$W/src/$rel"; done
  [ -f "patches/$LABEL/fix.py" ] && python3 "patches/$LABEL/fix.py" "$W/src"
fi
javac -encoding UTF-8 --release 25 -nowarn -d "$W/out" -cp "$CP" $(find "$W/src" -name '*.java')
cp -r src/main/resources/* "$W/out/"
python3 - "$W/out/fabric.mod.json" "$LABEL" <<'PY'
import json, sys
p, v = sys.argv[1], sys.argv[2]; d = json.load(open(p))
d["depends"]["minecraft"] = "~" + v
open(p, "w").write(json.dumps(d, indent=2))
PY
cp LICENSE THIRD-PARTY-NOTICES.txt "$W/out/"
(cd "$W/out" && jar cf "../../release/voice-chat-1.0.1+$LABEL.jar" .)
if unzip -p "release/voice-chat-1.0.1+$LABEL.jar" voicechat/VoiceChat.class | strings | grep -q defineClass; then echo "ERROR: class loading left"; exit 1; fi
echo "built release/voice-chat-1.0.1+$LABEL.jar"
