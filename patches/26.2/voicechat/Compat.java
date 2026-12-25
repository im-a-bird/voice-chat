package voicechat;

// Author: _abird_
// The few Minecraft / Meteor calls that differ between versions (26.2). build-version.sh swaps in the file for each version.

import meteordevelopment.meteorclient.renderer.text.TextRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;

public final class Compat {
    private Compat() { }
    public static boolean keyDown(int code) { return com.mojang.blaze3d.platform.InputConstants.isKeyDown(Minecraft.getInstance().getWindow(), code); }
    public static Screen screen() { return Minecraft.getInstance().gui.screen(); }
    public static void setScreen(Screen s) { Minecraft.getInstance().gui.setScreen(s); }
    public static void beginText(TextRenderer tr, GuiGraphicsExtractor g) { tr.begin(g); }
}
