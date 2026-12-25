package voicechat;

// Author: _abird_

import meteordevelopment.meteorclient.addons.MeteorAddon;
import meteordevelopment.meteorclient.commands.Commands;
import meteordevelopment.meteorclient.systems.modules.Modules;

public class VoiceChatAddon extends MeteorAddon {
    @Override
    public void onInitialize() {
        VoiceChat module = new VoiceChat();
        Modules.get().add(module);
        Commands.add(new VoiceCommand(module));
    }

    @Override
    public String getPackage() { return "voicechat"; }
}
