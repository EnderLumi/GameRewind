<p align="center"><img src="branding/logo-512.png" width="128" alt="GameRewind logo"></p>

# GameRewind

A client-side replay mod for **Minecraft 1.8.9** (Ornithe + OneConfig). GameRewind records your games as network
packets – not as video – so you can watch them again from any angle and at any speed, and export them as MP4.

## Features

- **Clip buffer:** one key (F8) saves the last seconds as a replay.
- **Recordings:** start and stop by hand (F9), or automatically one recording per game on Hypixel and Minemen Club –
  with won/lost, mode, map and opponent, and a "Watch replay" popup after the game.
- **Replay viewer:** timeline with kills, deaths and beds, play/pause, ±5 s, tick by tick, slow motion (0.25×–4×).
  Watch from a free camera, from your own eyes (hand, hotbar, hearts) or from any other player's eyes – with the
  sounds they heard.
- **Video export:** MP4 with sound through FFmpeg (graphics card encoder when it works), from any view, with or
  without HUD.
- **Light while playing:** packets are copied off the network thread and compressed in the background. GameRewind
  never sends anything to the server and shows nothing from a recording during a live game.


## Installation

See **[INSTALLATION.md](INSTALLATION.md)** (English and German). In short: Minecraft 1.8.9 with Ornithe (Gen 2),
Java 25+, OneConfig 1.11+ and Fabric Language Kotlin – all already included in OneClient's "1.8.9 Fabric" profile.
FFmpeg is only needed for video export.

## Server rules

GameRewind only records what the server sends to you; it does not change what your client sends. Many servers allow
replay/recording mods, but every server has its own rules – check them before you play. Use at your own risk.

## Adding servers

Game detection is data-driven: the shipped rules are in
[`rules.default.json`](src/main/resources/assets/gamerewind/rules.default.json). Rules for further servers can be
added without code, as JSON files in `config/gamerewind/servers/` (format and examples: "Game detection" in
[ARCHITECTURE.md](ARCHITECTURE.md)).

## Building

With JDK 25: `./gradlew build` – the jar is in `build/libs/`. On Windows, `BAUEN.bat` builds it and copies it to
`fertig/`.

Run the tests with `./gradlew test`.

## Controls (defaults)

All GameRewind keys can be changed in the OneConfig menu (right Shift) under **GameRewind**.

| Key | What it does |
|---|---|
| **F9** | Start / stop a recording |
| **F8** | Save the last 30 seconds as a clip |
| **K** | Play / pause (in a replay) |
| **J** / **L**, ← / → | 5 seconds back / forward |
| **,** / **.** | One tick back / forward (pauses) |
| **+** / **-** | Faster / slower: 0.25× … 4× |
| **1** … **9**, **0** | Jump to 10 … 90 %, to the start |
| **V** | Choose a view (list of players) |
| **F** | Free camera |
| **P** | Your own view |
| Left click on a player | That player's view |
| **Shift** or **Esc** in a player view | Back to the free camera |
| **W A S D**, **Space**, **Shift** | Fly (free camera) |
| Right mouse button (hold) | Look around with the free mouse |
| Mouse wheel | Camera speed |
| **E** | Your recorded inventory |
| **I** / **O** | Mark start / end of the part to export |
| **F1** / **F5** | Hide the HUD / third person (like in the game) |
| **Esc** | Pause menu (leave the replay with "Disconnect") |
| **Esc** twice during an export | Cancel the export |

On a German keyboard **+** and **-** are the keys labelled so; elsewhere **=** and **-**.

## Documentation

- [CHANGELOG.md](CHANGELOG.md) – what changed in each version
- [ARCHITECTURE.md](ARCHITECTURE.md) – design, file format, decisions and measurements
- [devtools/README.md](devtools/README.md) – analysis tools used during development

## Credits

Inspired by [ReplayMod](https://www.replaymod.com/) – GameRewind plays replays back the same way (through a simulated
connection to the game).

## AI disclosure

GameRewind was made with AI assistance: most of the code and the documentation were written by Claude
(Anthropic), directed, decided and tested in the game by the author.

## License

GPL-3.0, see [LICENSE](LICENSE). Author: EnderLumi.

Not an official Minecraft product. Not approved by or associated with Mojang or Microsoft. Not affiliated with
Hypixel, Minemen Club or Polyfrost.