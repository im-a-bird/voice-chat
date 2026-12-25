#!/bin/bash
# Builds the release jar for 1.21.10 / 1.21.11 with Fabric Loom: ./build-legacy.sh 1.21.10   By _abird_.
set -e
cd "$(dirname "$0")"
MC="$1"; S="legacy/build-src/$MC"
rm -rf "$S" && mkdir -p "$S/java" "$S/resources"
cp -r src/main/java/. "$S/java/"
python3 - "$S/java/voicechat/VoiceChat.java" <<'PY'
import re, sys
p = sys.argv[1]; s = open(p).read()
s, n = re.subn(r"// HOT-START.*?// HOT-END", 'if (tellIfNone) info("This is the release build: update by replacing the jar.");', s, flags=re.S)
assert n == 1
s = s.replace('.defaultValue(true).build());\n\n    private VoiceRunner', '.defaultValue(false).visible(() -> false).build());\n\n    private VoiceRunner', 1)
open(p, "w").write(s)
PY
if [ -d "patches/$MC" ]; then
  find "patches/$MC" -name '*.java' | while read f; do rel="${f#patches/$MC/}"; mkdir -p "$S/java/$(dirname "$rel")"; cp "$f" "$S/java/$rel"; done
  [ -f "patches/$MC/fix.py" ] && python3 "patches/$MC/fix.py" "$S/java"
fi
cp -r src/main/resources/. "$S/resources/"; cp LICENSE THIRD-PARTY-NOTICES.txt "$S/resources/"
python3 - "$S/resources/fabric.mod.json" "$MC" <<'PY'
import json, sys
p, v = sys.argv[1], sys.argv[2]; d = json.load(open(p))
d["depends"]["minecraft"] = "~" + v; d["depends"]["java"] = ">=21"; d["depends"]["fabricloader"] = ">=0.16.0"
open(p, "w").write(json.dumps(d, indent=2))
PY
(cd legacy && ../deps/gradle-9.9.4/bin/gradle -q --no-daemon build -Pmc="$MC")
mkdir -p release && cp "legacy/build/libs/voice-chat-1.0.0+$MC.jar" "release/voice-chat-1.0.0+$MC.jar"
echo "built release/voice-chat-1.0.0+$MC.jar"
