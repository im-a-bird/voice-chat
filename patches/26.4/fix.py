# 26.4: screens draw with one argument, and Meteor commands use SuggestionContext. Run by build-version.sh. By _abird_.
import re, sys, pathlib
src = pathlib.Path(sys.argv[1]) / "voicechat"
m = src / "VoiceMenu.java"; s = m.read_text()
s, a = re.subn(r"extractRenderState\(GuiGraphicsExtractor (\w+), int \w+, int \w+, float \w+\)", r"extractRenderState(GuiGraphicsExtractor \1)", s)
s, b = re.subn(r"super\.extractRenderState\((\w+), \w+, \w+, \w+\)", r"super.extractRenderState(\1)", s)
assert a == 2 and b == 2, (a, b); m.write_text(s)
c = src / "VoiceCommand.java"; s = c.read_text()
s = s.replace("net.minecraft.client.multiplayer.ClientSuggestionProvider", "net.minecraft.commands.suggestions.SuggestionContext").replace("<ClientSuggestionProvider>", "<SuggestionContext>")
c.write_text(s)
