# devtools – offline checks with real recordings (not part of the mod)

These programs check GameRewind against real `.grw` recordings, without starting Minecraft.
They are not built by Gradle. Run them with the compiled mod classes and the compile classpath
(`devrefs/devrefs.zip`) on the class path, e.g.:

```
javac -cp "<mod classes>;<devrefs jars>" -d out devtools/*.java
java  -cp "out;<mod classes>;<devrefs jars>" KfAnalyze  <recording.grw> [interval s]
java  -cp "out;<mod classes>;<devrefs jars>" SeekReal   <recording.grw> [interval s]
```

- **KfAnalyze**: follows the whole recording with `WorldState`, writes a keyframe every N seconds, decodes
  every keyframe packet with Minecraft's own decoder, checks "keyframe + following stream = whole stream"
  and prints sizes (raw / deflate-3) and times.
- **SeekReal**: records the recording again through the real `Recorder` (with keyframes), plays the result
  through the viewer's `PlaybackCursor`, checks that playback equals the original packets and that 25 random
  jumps rebuild exactly the same state; prints file size and jump times.

- **LongSession** (`dev/gamerewind/record/`, same package as the recorder): feeds a recording again and
  again (45 simulated minutes, or the minutes given as second argument; Join Game once) through the real recorder
  and prints CPU, allocations, memory after GC, RAM ring and keyframe sizes every 5 minutes – checks that recording
  in the background stays cheap and does not grow over time. The recording must start with Join Game (a session's
  first file), otherwise no world state and no keyframes are built. "dropped" counts the driver's retries when it
  feeds faster than real time.
- **TeleportScan**: lists every teleport (Player Position) with the own position before and the distance.
- **CameraSim**: plays the free-camera rule (`CameraFollow`) over a recording: which teleports take the
  camera along with a given range.
- **InPlaceReal** (`dev/gamerewind/keyframe/`): jumping back "in place" (0.5.1) on a real recording, chunks
  only – plays to a moment, jumps back 1–60 s (sometimes forwards), compares the chunks with a world built from
  scratch and prints how many chunks stayed per jump.

Results are listed in ARCHITECTURE.md ("Keyframes", "Camera rules", "Measurements").
- **ViewScan**: what a recording holds for the player views – arm swings per entity, health of other players
  (entity data and scoreboard), objectives and display slots, chunks loaded over loaded chunks, player spawns
  without tab entry; since 0.5.3 also hurt statuses per entity, cracks per breaker, world events, sound
  groups and particles.
- **BreakScan**: every block that became air – whether another player's cracks were on it, how far you were
  away and whether the server sent a dig sound (tells which break effects a server sends).
- **SoundScan**: every sound effect of a recording and how far from your own position it was played.
- **MoveScan**: how other players move in a recording – movement packets and the gaps between them, look and
  head-look packets, whether their speed comes with the sprint bonus.
- **MotionSim** (`dev/gamerewind/replay/`): plays a recording tick by tick and moves the most active other player
  like Minecraft (3-step gliding) and like the viewer (`PlayerMotion`, read ahead); prints how far Minecraft's
  gliding trails behind and the largest move/turn per tick.
- **ChatScan**: what the game detection can see in a recording – every chat line, action bar, title, subtitle,
  world change (and with `sidebar` every sidebar line), with the time. Used to write the Minemen rules.
- **DetectReal**: runs the shipped detection rules over a recording (`DetectReal file.grw [server address]`) and
  prints game starts, markers and ends.
- **DetectLogs** (M7): runs the shipped detection rules over Minecraft logs (`latest.log`, `*.log.gz` – every
  "[CHAT]" message, multi-line messages joined back, a replay's chat left out) and `gamerewind-detect.log`; prints
  every game (start, length, end cause, details), the matches that never began and a summary
  (`DetectLogs [--quiet] files…`, `--quiet` = only games under 10 s or over 10 min). M9: also the Hypixel location
  lines of the detection log (so Hypixel games are checked too), and the time the detector needs per chat line
  (mean, median, 99 %, after warm-up; `SLOW=1` lists lines over 2 ms).
- **FarSoundScan** (M9): for other players' actions that make a sound (hit, death, eating, drinking, bow,
  placed block): is the server's sound in the recording – near (< 14 blocks from you), 14–18 and far (≥ 18) – and
  how many sounds the replay's rule (`SoundGaps`, like `FarSounds`) would make. `DEBUG_NEAR=<kind>` lists the near
  actions without a sound; `ANY_ITEM=1` drops the "block in hand" check for placements (`FarSoundScan files…`).
- **SoundCensus** (0.9.3): which sound names, World Events, object types (Spawn Object) and packet ids the given
  recordings hold – what a server sends at all (`SoundCensus files…`).
- **FarCensus** (0.9.3): more actions of other players – broken blocks (cracks or a swing nearby, not next to you),
  fishing hook cast / reeled in (rod still in hand), thrown things, lit TNT, explosions, pickups – and whether the
  server's sound is in the file, near / 14–18 / far. `DBG=<kind>` lists those without a sound, `HOOK=1` prints the
  owner's held item when a hook goes (`FarCensus files…`).
- **BreakDbg** (0.9.3): every dig sound and the block changes at its place (±1 s) – how breaking and placing look in
  a recording (`BreakDbg file [x]`, with a second argument the first 25 in detail).
- **TurnScan** (0.9.3): head-look and look packets of other players – gaps between them and the size of the steps
  (measured: never below 4 units = 5.6°) (`TurnScan file`).
- **TurnSim** (`dev/gamerewind/replay/`, 0.9.3): the camera's yaw in a player view at 60 fps, gliding as until 0.9.2
  and as now (`PlayerMotion.glide`): change of turning speed per frame, "stop and go" ticks, quick flicks
  (`dev.gamerewind.replay.TurnSim file`).
- **NettyBench** (M9, needs the Minecraft/Netty classpath): the real `CaptureHandler` in a Netty pipeline with
  every packet of the given recordings, measured with and without it – GameRewind's own cost per packet and its
  allocations (`NettyBench files…`).
- **RangeScan** (0.8.0): how often other players are visible but out of the server's sound range (16 blocks) of
  the recording player, and which of their actions (swings, item use, arrows, block changes) happen there; also the
  sounds the server sent near them, near and far (`RangeScan files…`).
- **SpanScan**: where a recording's view starts and what comes after it (packets, self samples, keyframes,
  markers) – found the 0-second game recordings of 0.6.0.
- **DetectDebugLog** (0.9.4): the shipped detection rules over the client's `gamerewind-detect.log` (setting
  "Detection debug log"): every chat line, action bar, title, sidebar line, world change and Hypixel location is fed
  again with its time; prints each game with its label and result (`--games`), then counts labels and results and
  lists the games without a result (`DetectDebugLog file [--games]`). His log of 15 days: 342 games, every Minemen
  game with its kit and result, 3 Hypixel games without one (left before the end).
- **EntityTrace** (0.9.4): spawns, removals and respawns of players and your own teleports, with the time from the
  file start (`EntityTrace file [from s] [to s]`).
- **ChunkTrace** (0.9.4): chunk unloads with a player standing in them, spawns and moves into chunks that are not
  loaded (`ChunkTrace file`) – found the cause of the doubled/removed players in `World.players` (a chunk unloaded
  at 61.42 s with the opponent in it, the opponent removed at 61.50 s).
- **LeadScan** (`dev/gamerewind/replay/`, 0.9.5): every head-yaw and pitch step of other players, glided as in
  0.9.3 and as now (`PlayerMotion.glideSpan`): arm swings while the camera had already begun a turn the player had
  not, time turned earlier than the last 100 ms, stop-and-go ticks (`dev.gamerewind.replay.LeadScan files…`).
- **SlowSim** (`dev/gamerewind/replay/`, 0.9.5): a player view in slow motion tick by tick as the replay drives it
  (the world applies packets on its ticks, the camera's time runs behind) – jumps and stops of the camera with and
  without `PlayerMotion.behindLastPacket` (`dev.gamerewind.replay.SlowSim file [speed]`).
- **SwingSim** (`dev/gamerewind/replay/`, 0.9.6): the first-person swing of a player view in slow motion frame by
  frame (60 fps), as 0.9.5 drew it and as 0.9.6 does, against the world's own swing – frames off by more than 2 % of a
  swing and jumps back (`dev.gamerewind.replay.SwingSim [speed] files…`). His 5 recordings of 15 Dec at 0.25×:
  37.6 % of the swinging frames and 4,701 jumps back → 0 and 0.
- **HeadSync** (`dev/gamerewind/replay/`, 0.9.6): another player's view against their head as Minecraft draws it
  (head yaw from the frame after its packet, pitch glided over 3 ticks), the camera shifted by −150 … +100 ms – the
  best shift says how far the view is ahead (negative) or behind; `-Ddelay=true` with the 0.9.6 delay,
  `-Dskip=id` leaves out your own body (`dev.gamerewind.replay.HeadSync files…`). Before: −50 ms in 4 of 5 games;
  with the delay: 0 ms in 4 of 5.
