# Voice Chat for 6b6t (by \_abird\_)

Proximity voice chat for **6b6t.org**. You hear players near you, and it gets quieter the further away they are.
It's client side only: no server plugin. It only works for players who have this mod.

## What you need
- Minecraft **26.4, 26.3, 26.2, 26.1, 1.21.11 or 1.21.10** with **Fabric Loader**
- **Meteor Client** for the same Minecraft version
- Java 25 for 26.x, Java 21 for 1.21.x (Prism Launcher and the official launcher set this up for you)
- Pick the jar that matches your version: `voice-chat-1.0.1+<version>.jar` (26.4 also works on 26.4.1, 26.1 on 26.1.x)
- A microphone

## Install
1. **Turn off Simple Voice Chat** if you have it (rename its jar to end in `.disabled`, or remove it). Both use the V key.
2. Close Minecraft.
3. Put the `voice-chat-1.0.1+<your version>.jar` in your `mods` folder, next to Meteor.
4. Start Minecraft. If your computer asks whether Minecraft (or your launcher) can use the microphone, click **Allow**.
5. Join **6b6t.org**. The mod turns on by itself.
6. The first time, the mod proves your name automatically, so nobody can talk under your name:
   - **Normal (bought) accounts:** it asks Mojang to confirm you're signed in, the same check every online server does.
     Your login token only goes to Mojang, never to the voice relay.
   - **Cracked accounts:** \_BirdBot\_ whispers you a code and the mod sends it back for you (you won't see it). BirdBot has to be online.
   It only happens once.

Check the jar's sha256 matches SHA256SUMS.txt on the GitHub release before you install it.

## How to use it
| Key / command | What it does |
|---|---|
| **V** | Opens the Voice Chat menu (tabs: Rules, Talk, Group, Players, Help) |
| **B** (hold) | Push to talk (you can change the key in the menu) |
| `.voice` | Shows if you're connected |
| `.voice help` | Every command |

Players with the mod have **6b vc** over their head (green while talking, red if you muted or blocked them).

In the menu (**V**) you can:
- choose **Push to talk**, **Auto** (talks when you speak; set the level with the mic bar), or **Always on**
- change mic volume, the noise gate, and auto volume
- join a **group** (with an optional password): everyone in it hears each other at any distance
- set each player's volume, or **mute**, **block** or **report** them

You hear players you have loaded within the range (48 blocks by default; change it under V > More settings).

## Rules
It's anarchy, so swearing is fine. **Slurs are not.** Saying one mutes you for everyone: 30 minutes the first time, then a day.
Press V to see the list (starred).

Creepy behaviour (asking someone's age, if they're alone, for pictures, to add you on Snapchat or Discord...) is reported to our mod team.
The worst gets an automatic 24-hour mute, and our mod team can ban people from voice chat.

## Someone making you uncomfortable?
1. Press **V** and open the **Players** tab.
2. Press **Block**: you stop hearing them **and they stop hearing you**, right away.
3. Press **Report**, say what happened, and send it. Our mod team gets their voice from before and after, and can ban them.

No menu? Type `.voice block <name>` or `.voice report <name> <what happened>`.
If anyone asks your age, where you live, for pictures, or to move to another app: don't answer, block, and report.

## Muted or banned unfairly?
Press **V** and then **Appeal**, or type `.voice appeal <why>`. Our mod team sees what was heard and can lift it.

## Privacy: what happens to your voice
- **No coordinates are sent.** The mod only tells the relay your Minecraft name, that you're on 6b6t, and the names of players you have loaded nearby.
- Your voice goes through \_abird\_'s relay server to the players near you. The connection goes through Cloudflare.
- **To filter slurs and creepy behaviour, everything said is turned into text on \_abird\_'s own server** (Whisper, run locally, nothing is sent to an AI company).
  The text is thrown away straight away unless it matches the filter.
- **What gets saved:** a clip and the (starred) text when the filter is hit; when someone is reported, their voice from the
  5 minutes before and 15 minutes after, with a transcript; appeals; mutes and bans; the code that proves your name.
- **Saved voice clips are deleted after 30 days.**
- Nobody else is told who reported whom. Only our mod team can see reports.

Don't want this? Then don't install the mod. Remove the jar any time and nothing more is sent.

## Problems
- **"only works on 6b6t.org"**: you're on another server. It's 6b6t only.
- **Nobody hears you**: press V and check the mic bar moves when you talk, and that you're holding B (or using Auto).
  On a Mac: System Settings > Privacy & Security > Microphone, and allow your launcher.
- **Stuck on "waiting for BirdBot's code whisper"**: this is the cracked-account path, and BirdBot has to be online on 6b6t. Try again later.
- Still stuck: send \_abird\_ your `logs/latest.log`.

Made by \_abird\_. MIT license. Includes Concentus (Opus audio, BSD license).
