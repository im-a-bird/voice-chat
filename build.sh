#!/bin/bash
# Builds the Voice Chat mod. By _abird_.
set -e
cd "$(dirname "$0")"
CP="deps/26.3/authlib.jar:$(cat classpath.txt)"   # authlib 10 (26.3): has SessionService for the Mojang sign-in proof
rm -rf out dist && mkdir out dist
javac -encoding UTF-8 --release 25 -nowarn -d out -cp "$CP" $(find src/main/java -name '*.java')
cp -r src/main/resources/* out/
(cd out && jar cf ../dist/voice-chat-1.0.0+26.3.jar .)
ls -la dist
# the copy the running game picks up by itself (or with ".voice reload"): written whole, then renamed into place
# Testing: set MC_HOT to your instance's .minecraft/hot folder and the running game picks the new code up by itself
if [ -n "$MC_HOT" ]; then
  mkdir -p "$MC_HOT"
  cp dist/voice-chat-1.0.0+26.3.jar "$MC_HOT/voice-chat.tmp" && mv "$MC_HOT/voice-chat.tmp" "$MC_HOT/voice-chat.jar"
  echo "hot jar updated: the running game loads it within 2 seconds"
fi
