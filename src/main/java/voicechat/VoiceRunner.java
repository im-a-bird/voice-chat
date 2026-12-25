package voicechat;

// Author: _abird_
// What the swappable code (VoiceLogic, from hot/voice-chat.jar) does for the module.

import meteordevelopment.meteorclient.events.render.Render2DEvent;

public interface VoiceRunner {
    void onActivate();
    void onDeactivate();
    void onTick();
    void onRender(Render2DEvent event);
    void reconnect();
    String status();
    /** Any .voice subcommand the shell doesn't know. Returns the reply, or null if it isn't a command. */
    default String command(String args) { return null; }
    /** A chat message arrived. Return true to hide it (used for BirdBot's voice code whisper). */
    default boolean onChat(String text) { return false; }
}
