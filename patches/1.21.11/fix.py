# 1.21.x: GuiGraphics / render / drawString, Meteor's older names. Run by build-legacy.sh. By _abird_.
import re, sys, pathlib
src = pathlib.Path(sys.argv[1]) / "voicechat"
for f in src.glob("*.java"):
    s = f.read_text(); o = s
    s = s.replace("GuiGraphicsExtractor", "GuiGraphics")
    s = re.sub(r"public void extractRenderState\(GuiGraphics", "public void render(GuiGraphics", s)
    s = s.replace("super.extractRenderState(", "super.render(")
    s = s.replace("g.text(font, ", "g.drawString(font, ")
    s = s.replace("event.graphics", "event.drawContext")
    s = s.replace("net.minecraft.client.multiplayer.ClientSuggestionProvider", "net.minecraft.commands.SharedSuggestionProvider").replace("<ClientSuggestionProvider>", "<SharedSuggestionProvider>")
    if s != o: f.write_text(s)
