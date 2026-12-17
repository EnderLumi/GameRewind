# GameRewind – Architecture

Status: **M0–M4 tested by the client (singleplayer + Minemen); 0.4.1 fixes his findings (camera rules,
±5 s everywhere, tick/speed keys, no blur behind the controls, jump to 0 %) and adds performance logging;
M5 (views: my view with HUD and inventory, other players, click to view, view selection) implemented;
0.5.1: jumping back keeps the world ("in place"), the replay controls are no Minecraft screen any more (no
blur mod can blur the replay behind them) – both confirmed working in the game (jumps 2–45 ms in the log);
0.5.2: the client's findings from testing 0.5.1 (hide delay, hotbar position, crosshair, hearts on Minemen,
F5 in player views, swing, invisible players, view switch logging); 0.5.3: invisible players after jumps
(cause found and fixed), sounds and effects like in the game (own sounds recorded, footsteps/falls/mining of
others), the camera feels like the player (bobbing, hurt tilt), sneaking → free camera, clips show only the
clip length (no invisible players since – confirmed by the client); 0.5.4: other players' views without
Minecraft's delay (read ahead in the file), your chat/titles/sidebar hidden in their views, bobbing and FOV
changes follow the game's and the mods' settings; **M6: game detection** (Minemen Club from the real chat of
the client's recordings, Hypixel from the Mod API location, own rules in `rules.json` and `servers/`, won/lost, debug log), a recording per
detected game, popup "Watch replay" after the game, kills/deaths/beds as markers on the timeline; 0.6.1: findings
on 0.6.0 – games that directly followed another were 0 s long (fixed, old files are shown whole), other HUDs are
hidden again, game recordings start the camera 1 s into the game, own settings tab "Game Recordings", a "Saves"
tab whose recordings are never deleted; **M7: Minemen rules checked against two weeks of the client's chat** (650
matches, all found and ended by their real cause; queue, /duel and party matches, Bridge rounds; matches that
never began – an opponent who leaves during the countdown – no longer become recordings); **M8: video export**
(MP4 through FFmpeg with the graphics card's encoder if it works, rendered offline with a fixed time step,
progress and cancel; replay files and marked parts as .grw; clips can wait in a queue for their video); 0.8.1: your
own bow/food/sword block recorded, sound in videos; **M9: sounds of far players, export sound with sound mods,
Hypixel waiting rooms not kept, performance report** – version 0.9.0:
capture on the Netty thread, SELF_CAMERA per tick, recorder thread, manual recordings (F9), clips (F8),
startup recovery, performance overlay, in-game check that decodes every recorded packet with Minecraft's own
classes, replay viewer, **keyframes every 30 s, small clips, jumping back and forth in the viewer (J/L)**.
199 tests (incl. Minecraft's own decoder on every keyframe packet and an end-to-end "record → play → jump"
test, also for jumping in place); the keyframe logic was also checked offline against the real recordings
(see "Keyframes", "Jumping in place").

M2 preparation done: `SelfRecorder` writes the own player as ordinary packets (AddPlayer on (re)spawn,
EntityTeleport, head look, equipment, swing, entity data) plus own HUD state the server never echoes
(SelectSlot, full inventory as InventoryMenuContent window 0) and SELF_CAMERA every tick. In playback the
JoinGame entity id must be replaced so the recorded own player becomes a normal entity (ReplayMod does the
same).

## Milestones and versions (development log)

| Milestone | Content | State |
|---|---|---|
| M0 | Build setup, OneConfig page, clickable test HUD | done, tested in OneClient |
| M1 | Capture, segments, format, recovery, manual recording (F9), performance overlay, in-game check | done (singleplayer + Minemen Club verified, 0 decode errors) |
| M2 | Replay player: fake connection, freecam, play/pause, skip forward | done (tested in singleplayer) |
| extra | Clip hotkey F8, compression setting (default 3), pause-menu buttons/widgets, English/German | done (tested in singleplayer) |
| M3 | Keyframes (every 30 s, built on the recorder thread), small clips, jumping back/forward in the viewer (J/L) | done (verified offline with real recordings, tested in singleplayer) |
| M6 (part) | Recordings overview (recordings/clips tabs, watch, rename, delete, folder), keep newest 12 recordings, back to world/server after the replay | done (tested) |
| M4 | Viewer controls: timeline (click/drag/hover, %), play/pause, ±5 s, one tick back/forward, replay and camera speed, free mouse (right button = look), changeable keys, auto-hide; camera follows far teleports (not respawns) | done (tested on Minemen); fixes in 0.4.1 awaiting test |
| M5 | Views: my view (exact eyes, hand, hotbar/hearts/hunger/armor/XP, inventory on E), other players (click on them or the view list), Freecam | implemented (0.5.0); awaiting in-game test |
| 0.5.1 | Jumping back keeps the world (only chunks that changed are replaced, no world reload); replay controls are part of the HUD instead of a screen, so no blur mod can blur the replay | tested (jumps 2–45 ms) |
| 0.5.2 | Findings on 0.5.1: hide delay slider, hotbar stays at the bottom (toggle), one crosshair, hearts of others on Minemen, F5 in player views, first-person swing, invisible players (logged/repaired), view switches logged | tested by the client (findings → 0.5.3) |
| 0.5.3 | Findings on 0.5.2: invisible players after rewinding fixed (cause found), own sounds/block breaking recorded, footsteps/falls/mining of every player heard from the viewed player, camera feels like the player (bobbing, hurt tilt, block outline), sneaking → free camera, clips show only the clip length | tested by the client (no invisible players any more; findings → 0.5.4) |
| 0.5.4 | Findings on 0.5.3: other players' views without delay (next positions read ahead in the file), your chat/titles/sidebar hidden in their views (setting), bobbing and FOV changes follow Minecraft's and the mods' settings, your own view no longer one tick late | implemented (no findings reported) |
| M6 | Game detection: Minemen Club (rules from real recordings), Hypixel (Mod API location), own rules (`rules.json`), debug log; one recording per game, popup "Watch replay", kills/deaths/beds on the timeline | implemented (0.6.0); tested by the client (findings → 0.6.1) |
| 0.6.1 | Findings on 0.6.0: back-to-back games no longer 0 s long, other HUDs hidden again in replays, camera 1 s into a game, settings tab "Game Recordings", "Save" + Saves tab (never deleted), queue details go to the right game, Hypixel DEFEAT! title | implemented; awaiting in-game test |
| M7 | Minemen rules checked with two weeks of the client's chat (650 matches: queue, /duel, party, Bridge rounds): every match found and ended by its real cause; matches that never began (opponent left in the countdown) are not kept; `devtools/DetectLogs` | done (0.7.0); ranked checked with the client's log (0.8.0) |
| M8 | Video export: MP4 through FFmpeg (graphics card encoder if it really works, else x264), rendered offline with a fixed time step from any view (free camera, yours with HUD, any player), part marked with I/O, progress + cancel; replay file / part as .grw; clips can wait for their video (main menu); popup duration 0 = off; ranked Minemen checked | implemented (0.8.0); awaiting in-game test |
| 0.8.1 | Findings on 0.8.0: your own bow/food/sword block now recorded (the server never sends it for yourself – new recordings only), fishing rod cast in player views, videos have sound again (exactly what the replay plays, from the chosen view, music left out; switch "Sound in the video"), clearer "Minecraft HUD" button (mod HUDs never go in) | tested by the client (10 Dec: bow/food/blocking in new recordings, rod, sound in videos) |
| M9 | Sounds of far players (bow, hits, eating, placed blocks – made only where the recording has none), export sound with sound mods (SoundFix), Hypixel waiting rooms and games under 10 s without anything happening are not kept, performance report (spec 10.1, real data + client's logs), 5-minute numbers in the log, open proposals | tested by the client (10 Dec: waiting rooms not kept, sound in videos, FPS; far sounds "partly" → 0.9.3) |
| 0.9.1 | Findings on 0.9.0: real slow motion (the world ticks at the replay's pace, camera and controls stay smooth), `,`/`.` land on the recorded game ticks, a hint during the export when the graphics card is not used (with the cause and the fix), every game under 10 s is thrown away | tested by the client (10 Dec): slow motion jittered, the hint wanted before the export → 0.9.3 |
| 0.9.2 | Size, frame rate and quality changeable in the export dialog (the settings stay the defaults), switch for the added sounds of far-away players, old empty files removed, `CHANGELOG.md`, `INSTALLATION.md` (for players), `TESTLISTE.md` (what is left to test) | mostly tested by the client (10 Dec); findings → 0.9.3 |
| 0.9.3 | Cursor hidden with the controls, smoother turning in player views, slow motion without jitter with other entity renderers, F5 body animated from the view, many more far-away sounds (breaking, rod, throwing, TNT, pickups, burp, falls, chests …), export check page before the export (FFmpeg problems, graphics card, folder, space) | partly tested by the client (14/15 Dec): export steps and smooth players ok; hit boxes/hover/hand jitter, notifications, GUI size, invisible players → 0.9.4 |
| 0.9.4 | Won/lost and opponent in the overview and the popup (result rules per server), own server files in `servers/`, Minemen kit of every match and events, notifications clickable in the replay, export GUI size (Auto), no hit boxes in videos, PolyHitbox/hover frame/hand smooth in slow motion, players kept drawable every tick (doubled and removed players in Minecraft's list) | tested by the client (15 Dec): won/lost and kits in his log for all 30 games; player view turned ahead, tournament not recorded, hand still shaking in slow motion → 0.9.5 |
| 0.9.5 | Player view no longer turns ahead of the player (the steps around a step decide its span), slow motion in a player view without jumps (packets the world applied ahead of the camera; Minemen's teleport movement), Minemen tournaments recorded (rule field `withinS`), open tab of the overview white | tested by the client (16 Dec): hand still shaking in slow motion (his view and others'), other players' views ≈ 1/20 s ahead → 0.9.6 |
| 0.9.6 | First-person swing in slow motion runs like the world's (was drawn with the world's partial tick twice and went back at each swing's end), other players' views one tick (50 ms) later, in time with how Minecraft shows their head and swing | tested by the client (17 Dec): hand calm in slow motion in both views, camera timing "good enough" → findings and requests → 0.9.7 |
| 0.9.7 | Free-camera video from where the camera is (no following), invisible armor stands not in videos, grey "outside the recorded range" note in a player view, minimum game length 9 s and Sumo at any length (rule field `shortGames`), recording line without "Game", short `INSTALLATION.md`, README for GitHub | tested by the client (17 Dec): free-camera videos, no armor stands, grey note, overview line ok; Sumo checked with his detection log (all 7 Sumo games of 16 Dec kept, before 3), in game still open |
| 0.9.8 | Long lines of the recordings overview move slowly to their end and back (setting, default on), README with the keys and an AI disclosure, other players' names replaced in tests and docs, fuller `.gitignore` | tested by the client (17 Dec): speed good, off = cut off; rows drawn outside the list box when on; Sumo kept; the popup's time wrong → 0.9.9 |
| 0.9.9 | Moving lines keep the list's clipping (scissor state saved and restored), popup length = overview length | tested by the client (17 Dec): list stays in its box, popup time right (game and F9) |
| 0.9.10 | Logo: `branding/logo.svg` (master, 512 px PNG for README/GitHub), `assets/gamerewind/icon.png` (256 px, `fabric.mod.json` "icon"), `assets/gamerewind/icon.svg` (the glyph alone, flat #18759e, OneConfig's mod card via `KtConfig`'s icon path, like OverflowAnimations does it) | implemented; awaiting in-game look |

## Platform (verified Dec 2026)

| Item | Value | Source |
|---|---|---|
| Minecraft / loader | 1.8.9, Ornithe Gen2 (Fabric Loader 0.19.5, OSL 0.21.1) | OneConfig `gradle/ornithe*.toml` |
| Build | Gradle 9.9.3, `net.fabricmc.fabric-loom-remap` 1.19-SNAPSHOT, `ploceus` 1.17.4, `setIntermediaryGeneration(2)` | OneConfig `minecraft/ornithe.gradle.kts` |
| Mappings | `net.ornithemc:feather-gen2:1.8.9+build.2:v2` | same |
| Java | toolchain 25 (OneConfig's 1.8.9 node targets 25) | `OneConfigSetupPlugin.kt` |
| Kotlin | 2.5.0 + Compose compiler plugin; FLK 1.14.4+kotlin.2.5.0 | `gradle/libs.versions.toml` |
| OneConfig | compile-only `org.polyfrost.oneconfig:1.8.9-ornithe:1.11.1` (latest on Modrinth; 1.11.2 exists on Maven). Its POM brings all modules, PolyCompose 3.1.4, Pylon 0.2.6, Hypixel Mod API. Pylon is excluded at compile time (its repo maven.cloverclient.com was unreachable) | repo.polyfrost.org POM |
| OneClient 1.8.9 (user's install, 8 Dec 2026) | OneConfig 1.11.1, PolyCompose 3.1.4, **Pylon 0.3.2 (so LWJGL 3 is present)**, OSL 0.22.2, FLK 1.14.4+kotlin.2.5.0; Java 25.0.4 Temurin on the build PC | `clusters/1.8.9 Fabric/mods` |

## Packages

```
dev.gamerewind            GameRewind.kt – client entrypoint (Kotlin object)
dev.gamerewind.core       Log facade (core stays free of log4j for unit tests), Json writer, JsonReader,
                          CostStats (M9: mean / 99 % / longest of a piece of work, for the 5-minute log line)
dev.gamerewind.capture    SpscByteRing – lock-free off-heap record ring (Netty thread → recorder)
dev.gamerewind.record     Recorder thread, SegmentBuilder, SealedSegment, SegmentRing (clips),
                          DiskSpool (recordings), IoWorker, SegmentFiles
dev.gamerewind.keyframe   WorldState (client state from the packet stream → keyframes), ChunkCache,
                          EntityTable, TabList, Scoreboard, Maps – Minecraft-independent, recorder thread;
                          ChunkTouch (which chunks a packet changes, Map Chunk Bulk filter) and ResetPackets
                          (packets the viewer makes itself to jump in place) – used by the viewer
dev.gamerewind.library    ReplayInfo (details of a file from index + metadata), LibraryIndex (cached listing),
                          LibraryFiles (rotation, rename, delete) – Minecraft-independent
dev.gamerewind.format     .grw format: GrwFormat, GrwWriter, GrwReader, RecordCursor, GrwRecovery,
                          Codec (DeflateCodec, StoreCodec), VarInts, RecordType, MarkerKind
dev.gamerewind.detect     M6 game detection, Minecraft-independent: GameDetector (state machine), RuleSet +
                          ServerRules (rules.json), DetectSource, GameInfo
dev.gamerewind.export     M8 export, Minecraft-independent: Ffmpeg (find it, test encoders, command line),
                          VideoEncoder (FFmpeg process, bounded frame buffers), FrameClock (fixed time steps),
                          GrwTrim (replay file of a part), RenderQueue (clips waiting for a video), ExportNames,
                          0.8.1: AudioMix (the video's sound track), OggDecoder (Minecraft's JOrbis decoder);
                          0.9.1: GpuHint (why the graphics card is not used and what helps);
                          0.9.3: FfmpegAdvice (what the export dialog's second page says)
dev.gamerewind.mc         Minecraft-dependent Java: CaptureHandler (Netty), SelfCamera, SelfRecorder, RecordingVerifier, PacketIds,
                          BlurCompat (keeps the GUI blur mod away from the replay controls), OwnEffects (0.5.3:
                          records what your own game makes only for you – own sounds, block breaking, cracks),
                          OwnInfoHider (0.5.4: your chat/titles/sidebar hidden in other players' views);
                          M8: VideoExport (offline rendering of the open replay), GlReadback (frames from the
                          graphics card: PBO ring + fences, or direct), SoundCapture (0.8.1: the sounds of an export,
                          taken at SoundManager.play since 0.9.0)
dev.gamerewind.mc.screen  ViewerOverlay (replay controls, part of the HUD – no screen), LibraryScreen (recordings
                          overview), RenameScreen, PlayerViewHud (hotbar/hearts/hunger/armor/XP of the viewed
                          player), ViewSelectScreen, RecordedInventoryScreen, ExportScreen (M8),
                          ExportCheckScreen (0.9.3: second page before a video export) – vanilla look;
                          mc.Lwjgl: the LWJGL calls without MC wrapper (mouse buttons/position, keys, window focus).
                          (The empty ViewerScreen.java of 0.5.1 is deleted since 0.9.2.)
dev.gamerewind.replay     ReplayStream (segment loader, seeking), PlaybackCursor (which records are applied),
                          PlaybackFilter (byte patches), ReplayPlayer (fake connection, jumps), CameraFollow
                          (camera on teleports), ViewerMath (timeline/speed calculations), CameraViews (M5 views),
                          RecordedSelfState (own HUD state), PickMath (mouse → world ray, world → screen),
                          ChunkHistory (which chunk changed when – jumping in place), HealthScore (health of
                          others from the scoreboard), VisibilityCheck (why a player is not drawn – logged);
                          0.5.3: SoundPerspective (who hears which own sound), PlayerSounds (footsteps, falls,
                          mining hits/particles that players' own games made), BreakEffects (who broke a block);
                          0.5.4: PlayerMotion (another player's pose from the file, without Minecraft's delay);
                          M6: TimelineMarkers (markers of a file, read in the background);
                          M9: FarSounds (sounds of far players the recording lacks), SoundGaps (is a sound in the
                          file? – recent and upcoming recorded sounds); 0.9.1: WorldClock (slow motion);
                          0.9.3: BodyAnimation (legs/body/head of the viewed player in F5);
                          0.9.6: SlowSwing (the swing per game tick in slow motion), ViewDelay (another player's
                          view one tick later)
dev.gamerewind.mixin      Mixin_Connection (setProtocol(PLAY) → capture handler), Mixin_ClientPlayerEntity,
                          Mixin_GameMenuScreen + ScreenAccessor (pause menu buttons), Mixin_Minecraft +
                          Mixin_ProgressRenderer (no screen change / loading screen while a jump rebuilds the world),
                          M5: Mixin_EntityRenderDispatcher (hide the viewed body), Mixin_GameRenderer (+ accessor:
                          first-person hand in player views, real FOV for clicking), Mixin_PlayerEntity (camera
                          makes no eating sounds), Mixin_ClientPlayerEntity (viewed skin/arm model/FOV);
                          0.5.1: Mixin_GameGui (draws the controls after the HUD), Mixin_GameRenderer (input every
                          frame), Mixin_Minecraft (free mouse, Esc/E/pause, camera never clicks),
                          Mixin_SpectatorGui (no spectator menu), ClientWorldAccessor (all entities);
                          0.5.3 (all optional, `require = 0`): Mixin_LocalClientPlayerEntity (own sounds),
                          Mixin_World (own block break effect, own cracks), Mixin_ClientPlayerInteractionManager +
                          Mixin_SoundManager (own mining hit sounds), Mixin_PlayerEntity (voice of your recorded
                          self in old recordings), Mixin_GameRenderer (block outline in player views);
                          0.5.4: GameGuiAccessor, ChatGuiAccessor (title/action bar timers, chat lines);
                          M6: Mixin_ClientPlayNetworkHandler (chat, titles, world changes for the detection);
                          0.6.1: Mixin_HudManager (OneConfig's isSuppressed: other HUDs hidden in a replay);
                          M8: Mixin_TickTimer (the video's clock), MinecraftAccessor (timer, resize the render
                          target), Mixin_Minecraft (read the frame, hold the window size, no screens),
                          Mixin_WorldRenderer + WorldRendererAccessor (compile changed chunks at once),
                          Mixin_SoundManager (export: sounds written down, not played – 0.9.0);
                          0.9.1 slow motion: Mixin_World (entities not ticked between world ticks),
                          Mixin_WorldRenderer + Mixin_ParticleManager (world's partial tick), Mixin_ItemInHandRenderer +
                          Mixin_GameRenderer (first-person eat/bow, hurt tilt; the swing until 0.9.5),
                          PlayerEntityAccessor;
                          0.9.3: Mixin_EntityRenderDispatcher (slow motion's partial tick for every caller, moved
                          from Mixin_WorldRenderer), Mixin_Entity (arrows hitting blocks, far sounds; 0.9.7: invisible armor stands not in videos)
dev.gamerewind            Kotlin: GameRewind (entrypoint), Sessions (one RecordingSession per connection), Library, Replays,
                          Health (performance numbers in the log), Detection (M6: detection of the live connection),
                          Exports (M8: dialog actions, progress notification, I/O marks, clip video queue)
dev.gamerewind.ui         Kotlin: GameRewindConfig (KtConfig), PerformanceHud, ReplayHud, PauseMenus/PauseHuds, Lang, Notify
```

### Minecraft hook (verified against Feather gen2 build 2 names)

- `Connection.setProtocol(NetworkProtocol)` TAIL, only for `flow == PacketFlow.CLIENTBOUND` and
  `PLAY`: runs on the Netty thread right after login, before any PLAY packet is read.
- Pipeline (from `Connection$01284321`): `timeout, splitter, decoder, prepender, encoder, packet_handler`
  (+ `decompress`/`decrypt` inserted later). The capture handler goes **before `decoder`**, or before
  `packet_handler` on the local (singleplayer) channel, which carries packet objects that are encoded.
- KeepAlive (0x00) and Disconnect (0x40) are skipped; the ids are checked at startup (`PacketIds`).
- Session end: `channelInactive`/`handlerRemoved` of the capture handler → non-blocking
  `RecordingSession.close` (finishes an active recording after the very last packet).

Language split: the hot paths (capture, recorder, format) are plain Java – no lambdas/boxing in loops,
direct ByteBuffers, VarHandles – and can be tested without Minecraft. Everything UI is Kotlin (required by
OneConfig's Compose HUDs).

## Data flow

```
Netty IO thread ──► SpscByteRing "network" ──┐
                                             ├─► Recorder thread ─► SegmentBuilder ─► SealedSegment
Client thread  ───► SpscByteRing "main" ─────┘   (merge, order)     (deflate-3)        │
  (own player as packets, SELF_CAMERA)              │                                  ├─► SegmentRing (RAM, clips)
                                                    └─► WorldState ── every 30 s ──►   └─► DiskSpool ─► IoWorker ─► .grw
                                                        (state of the client)  keyframe into the stream
```

The recorder thread never touches files; all writes happen on the single `GameRewind-IO` thread.

## Deviations from the specification (and why)

1. **Slab allocator + SPSC queue → one `SpscByteRing`.** The producer reserves space in one off-heap
   buffer, copies the packet bytes in (one memcpy) and publishes with a release store; the consumer reads in
   place. Same guarantees (no allocation, never blocks, drop + count when full) with fewer moving parts and
   no slot bookkeeping. Records never wrap; a padding marker skips the buffer end.
2. **Keyframes are built on the recorder thread from the packet stream, not snapshotted on the client
   thread** (spec 5.3.2 wanted the non-chunk state – entities, tab list, scoreboard … – encoded from the live
   client objects in a marker task). `WorldState` follows every recorded packet and keeps what the client
   keeps, exactly like the client's packet handlers do; a keyframe writes that state as packets. Why:
   - **zero work on the client thread** (spec budget ≤1 ms per keyframe, no spikes > 2 ms) – the client
     thread does nothing at all for keyframes;
   - **exact**: positions are the server's fixed-point values with relative moves added like
     `Entity.serverX` (client objects only have interpolated positions, which would make later relative moves
     drift), chunk/metadata/NBT bytes are exactly what the server sent – nothing is re-encoded from objects;
   - **no class-by-class spawn logic** (the server's 30-case `EntityTrackerEntry` if-chain is not needed:
     the original spawn packet is reused with the current position patched in);
   - **testable without Minecraft** – proven on the real recordings (see "Keyframes").
   The barrier mechanism built for the spec's approach (M1) was removed again. The own player needs no
   special case: `SelfRecorder` already writes it as ordinary packets into the stream.
3. **Times are microseconds; inside a segment each record stores the delta to the segment start**
   (3 bytes for a 5 s segment instead of 5). Times are clamped to stay monotonic across the whole stream.
4. **Segment header has its own CRC** (48 bytes) so recovery can tell a real header from garbage; payload
   has a separate CRC.
5. **A keyframe always starts a new segment**, and the first segment of a session (which begins at login,
   i.e. from an empty world) counts as a keyframe. "Segment with keyframe flag" therefore always means
   "decoding can start at this segment" – used by clips, recording start and seeking.
6. **Clip ring trimming** keeps exactly the segments from the newest keyframe at or before
   `newestEnd − clipLength` (instead of the fixed `clipLength + keyframeInterval` estimate), plus the memory
   limit (whatever is hit first wins).
7. **Video export draws with Minecraft's own game loop** (M8) instead of a separate render pass: only the loop's
   clock is ours, the frame is read from Minecraft's render target (an off-screen framebuffer, resized to the video
   size). So everything any mod draws into the world is in the video exactly as in the replay, and the window shows
   the frames being made. "View changes as played" (spec 9.5) is not in version 1: one view per video.

## File format `.grw` (big-endian)

```
FileHeader 32   "GRW1", formatVersion u16 (=1), protocol u16 (=47), createdAtMs i64, headerSize u16, flags u16, 12 reserved
Segment*        header 48: "GRWS", version u16, flags u16 (1=KEYFRAME, 2=DAMAGED), fileIndex i32, codec u8, 3 reserved,
                           startUs i64, endUs i64, uncompressedLen i32, compressedLen i32, payloadCrc i32, headerCrc i32
                payload: compressed sequence of [type u8][timeDelta varlong][len varint][bytes]
Index           "GRWI", count i32, count × (fileOffset i64, startUs i64, endUs i64, flags i32, segIndex i32), crc i32
Metadata        UTF-8 JSON
Footer 32       indexOffset i64, metadataOffset i64, metadataLen i32, crc i32, reserved i32, "GRWE"
```

Record types: 0 MC packet (raw PLAY bytes incl. VarInt id), 1 SELF_CAMERA (flags: 1 on ground, 2 sneaking,
4 sprinting, 8 flying since 0.5.4), 2 KEYFRAME_BEGIN (payload: u8
keyframe version = 1), 3 KEYFRAME_END (empty), 4 MARKER (since M6: u8 kind – 0 other, 1 game start, 2 game end,
3 kill, 4 death, 5 objective, 6 manual – + UTF-8 label, e.g. the chat line), 5 OWN_EFFECT (since 0.5.3: a clientbound PLAY packet
like type 0 – Sound Effect, World Event 2001 or Block Break Animation – that your own game made for itself;
metadata `"ownEffects": 1`); unknown types are skipped (older GameRewind versions ignore type 5). A keyframe always starts a
segment with the KEYFRAME flag; all its records carry the keyframe's time.

Recovery (`GrwRecovery`): walk segments from offset 32 validating magic, header CRC, bounds and payload CRC;
cut at the first bad one; write a new index, metadata and footer. Idempotent.

## Threads

| Thread | Work | Rules |
|---|---|---|
| Netty IO | copy raw packet bytes into the network ring | never blocks, never allocates, forwards every message unchanged |
| Client (main) | own-player packets, SELF_CAMERA → main ring; replay playback | budget ≤0.2 ms/tick; nothing for keyframes |
| `GameRewind-Recorder` | merge rings, keep the keyframe state, write keyframes, build/compress segments, feed clip ring & spool | parks 3 ms when idle; target <2 % of a core |
| `GameRewind-IO` | all file writes (clips, recordings, recovery), replay-file export | sequential appends only |
| `GameRewind-Encoder` (+ `-log`) | video export: frames → FFmpeg's stdin; FFmpeg's messages | only during an export; at most 4 frames wait |
| `GameRewind-Export-prepare`, `GameRewind-ffmpeg-check` | find FFmpeg, test encoders (short FFmpeg runs) | before an export / while the dialog is open |

## Keyframes (M3)

A keyframe is a set of ordinary packets that rebuilds the client state on an empty client (spec 5.3).
`WorldState` (package `keyframe`, recorder thread) follows every record in stream order:

| Part | Kept from | In the keyframe |
|---|---|---|
| World | Join Game, Respawn, Server Difficulty, Change Game State 1/2/3/7/8, Time Update, Spawn Position, World Border | Join Game with the current dimension/mode/difficulty, spawn point, time (advanced by the ticks since the last update), weather, border (lerp continued) |
| Own state | Player Abilities, Update Health, Set Experience, Held Item, Window Items/Set Slot (window 0) – also from `SelfRecorder` | the same packets (dropped during playback for now, used by M5's HUD) |
| Tab list | Player List Item (add/update/remove), Header/Footer | one "add" with all entries incl. skin properties, header/footer |
| Scoreboard | objectives, scores, display slots, teams – with the client's rules (create-if-exists fails, one team per player, removing an objective clears its scores and slots) | objectives, scores, slots, teams (mode 0 with all players) |
| Maps | Map packets, partial updates merged into 128×128 colors | one full Map packet per map |
| Chunks (`ChunkCache`) | Chunk Data (full = replace, no sections = unload, partial = change), Map Chunk Bulk (split per chunk), Block Change, Multi Block Change, Update Sign, Update Block Entity | Map Chunk Bulk packets (≤16 chunks, like a server's join burst; also keeps loaded *empty* chunks, which Chunk Data cannot express), then each chunk's changes in original order (block changes grouped into Multi Block Change) |
| Entities (`EntityTable`) | the 5 spawn packets, moves/look/teleport (fixed-point positions like the client), head look, velocity, metadata (merged by index), equipment, effects, attributes, riding/leash, beds, destroy, collect | spawn packet with current position/rotation/velocity and merged metadata, then equipment, head look, velocity, effects (remaining duration), attributes, bed; riding/leash last, only if both entities exist |
| Camera | SELF_CAMERA, Player Position | own camera record + a Player Position that places the replay camera (prefers data from the current world) |

Rules worth knowing:
- **Chunk bytes are never patched** (light is computed by the client from the same sequence of changes as
  live). Only exact simplifications: when the same position changes twice in a row in the same way (block
  after block, sign text after sign text, same kind of block entity data) the older change is dropped
  (`ChunkCache.compact`, runs when a chunk has 256+ changes and before every keyframe).
- **Players need a tab entry to be spawned** (1.8.9 crashes otherwise). NPCs whose entry was removed after
  spawning get a temporary entry around their spawn (the profile with the skin is remembered from their
  spawn). Players that never had an entry are skipped – the live client could not spawn them either.
- **World changes** (second Join Game, Respawn into another dimension) clear chunks, entities, maps, border,
  time, weather, spawn point; tab list and scoreboard stay (the client keeps them too; Join Game also resets
  the scoreboard).
- **Scheduling** (`Recorder`): the connection start (Join Game) is the first keyframe; then one every
  `keyframeIntervalUs` (setting 10–60 s, default 30 s) and one 2 s after every world change (so the new
  position and the first chunks are in it). The keyframe is written right before the record that is due, so
  it is exactly "the state after everything before it". A keyframe seals the current segment and starts a new
  one flagged KEYFRAME, so clips, recording starts and seeking just look for that flag.
- Packets it cannot read are counted (`stateParseErrors`, performance overlay) and ignored; the recording
  itself is never affected.

Effects on clips/recordings: the RAM ring now trims at keyframes, so a clip contains at most one keyframe
interval of lead-in (before M3: everything since joining). Recordings start at the last keyframe (≤30 s
lead-in).

Verification:
- `WorldStateTest` (rules above), `KeyframeMinecraftTest` (every keyframe packet of a state covering all
  tracked packet types is read by **Minecraft's own decoder** without leftover bytes), `KeyframeSeekTest`
  (a recording made by the real recorder is played through the viewer's `PlaybackCursor`: playing from the
  start gives exactly the recorded packets; 9 jumps back and forth give exactly the state of playing up to
  there), `ClipKeyframeTest`, `RecorderTest` (keyframe times, world change).
- Offline with the three real recordings (`devtools/KfAnalyze.java`, `devtools/SeekReal.java`): 0 packets
  the state could not read; every keyframe packet decodes with Minecraft's decoder; "keyframe + following
  stream" gives byte-identical state to "whole stream" (13/13); re-recorded with keyframes and played back:
  identical packets, 25 random jumps per file each rebuild exactly the same state.

## Slow motion (0.9.1)

Client: "Zeitlupe über Spieluhr finde ich gut" (proposal from M9). Before, 0.25× and 0.5× only delivered the packets
slower while Minecraft ticked on at 20/s: other players glided 3 ticks and stood still 5, swings and hits ran at
full speed. Now below 1× the **replay's world** gets its own pace (`replay.WorldClock`):
- Each game tick `acc += speed`; when it reaches 1 the world ticks once and the replay time advances by exactly
  50 ms (one tick of the recording). In between (`ReplayPlayer.freezesWorld`) the replay's entities are not ticked
  (`Mixin_World.tickEntity` cancelled for everything but the camera) and particles are not ticked
  (`Mixin_ParticleManager`).
- Drawing: the world uses its own partial tick `acc + gamePartial × speed` – entities and name tags, particles; so
  they move smoothly between the world's ticks. Until 0.9.2 this was changed at the calls in
  `WorldRenderer.renderEntities` (`require = 0`); the client saw the players "jump ahead and back" in slow motion –
  exactly what Minecraft's partial tick gives when the positions change only every few game ticks, so the change did
  not reach the drawing (his Argentum draws the entities itself; the description above mentions its instanced entity
  rendering). Since 0.9.3 `Mixin_EntityRenderDispatcher` draws the entity again with the world's partial tick at the
  head of `render(Entity, float, boolean)` and `renderNameTag`, whoever calls them; the log line "Replay closed"
  counts these draws ("slow motion: N entity draws at the world's time") – 0 after slow motion would mean that
  this renderer bypasses the dispatcher too. The camera is placed every game tick at the replay time the world will show at the end of that game tick
  (`cameraTimeUs`) and drawn with Minecraft's partial tick – both show the same moment (tested in `WorldClockTest`).
- What stays at 20 ticks/s: the free camera (flies at normal speed), keys, mouse, menus, the replay controls – the
  reason for not slowing Minecraft's own timer like ReplayMod (it then has to run keyboard and mouse every frame by
  hand and move its camera per frame).
- Player views: eating/drinking and drawing a bow (`Mixin_ItemInHandRenderer`) and the hurt tilt
  (`Mixin_GameRenderer.applyHurtCam`) use the world's partial tick (Minecraft counts them in whole ticks), the
  camera's eat/bow timer follows the viewed player's (`PlayerEntityAccessor`); the view bobbing keeps its strength
  (only the steps come slower); in F5 the viewed body is drawn like the camera (its animation from `BodyAnimation`,
  0.9.3). The **swing** of the viewed body is set every game tick to where the world's partial tick shows it at this
  game tick and the next (`CameraViews.slowSwing`, `SlowSwing`); the first-person hand copies these values and is
  drawn with Minecraft's partial tick like the body (0.9.6, see below).
- The swing in slow motion (0.9.6, client: "Ich habe tatsächlich das Problem mit dem Zittern in Zeitlupe immer noch.
  Ich habe das sowohl bei anderen Spielern als auch bei mir … Vielleicht gibt es ja auch Konflikte mit anderen
  Mods"): two faults of our own. (1) Since 0.9.3 the camera took the viewed body's swing *already set per game tick*
  for the F5 body, and `Mixin_ItemInHandRenderer` still drew it with the world's partial tick (0.9.1's way) – a
  second time: the swing went forward in jumps (three per world tick at 0.25×). (2) `slowSwing` interpolated straight
  from the last to the new value: Minecraft's swing counts 0, 1/6 … 5/6 and then 0, and its own interpolation goes on
  from 5/6 to 1 (`getAttackAnimationProgress` adds 1 when the new value is smaller, also for a swing started anew in
  its second half) – ours went back from 5/6 to 0, and the hand made a whole swing within one game tick at the end of
  every swing. Now `SlowSwing.at` is Minecraft's formula (kept below 1, which is drawn like 0) and the hand uses
  Minecraft's partial tick. A mod was involved as well: OverflowAnimations (in his mods, checked in its source)
  replaces the swing of `applyFirstPersonTransform` with its own call of `getAttackAnimationProgress` with Minecraft's
  partial tick ("punching during usage", on by default) – the two halves of the hand's swing used different values.
  Now both are right by themselves. `SwingSim` over his five recordings of 15 Dec (the first-person swing frame by
  frame at 60 fps, against the world's swing): at 0.25× 37.6 % of the frames while swinging off by more than 2 % of
  a swing and 4,701 jumps back → 0 and 0; at 0.5× 51.3 % and 1,567 → 0 and 0 (`SlowSwingTest`).
- 0.9.4 (client: "die Hitboxen und auch der Effekt, wenn man über einen Spieler drüber hovert, laggt immer noch
  enorm"): PolyHitbox draws all boxes itself once per frame (`HitboxRenderer.renderHitboxes`, 1.8.9: at the end of
  `WorldRenderer.renderEntities`), each lerped with Minecraft's partial tick read from the timer – `Mixin_PolyHitbox`
  (`@Pseudo`, only if the mod is there) sets the timer's partial tick to the world's while it draws and back after
  (its camera comes from the modelview, not from that value). Vanilla boxes (F3+B) are drawn inside
  `EntityRenderDispatcher.render` and already follow. The hover frame of the viewer (`ViewerOverlay.drawHover`/`pick`)
  used the camera's partial tick against the body's: now the body's (`Replays.framePartial`) and its render position
  (`prevX`).
- The hand's sway (0.9.4, client: "Items in der Hand zittern … dauerhaft ganz leichtes Zittern, bei langsamerem
  Speed sieht man das auch doller"): `ItemInHandRenderer.applyHandSway` tilts the hand by 0.1 × (the camera's turn
  − its eased turn) and takes the turn as it is, not interpolated – fine when the mouse turns the camera every frame;
  in a player view the camera turns once per tick, so the tilt jumps every tick and falls back within it (a saw
  tooth, at every speed; a tick lasts longer in slow motion). In a replay it uses the turn interpolated like the
  view (`Mixin_ItemInHandRenderer`, adds the difference to both rotations).
- Unchanged: 1×, faster speeds, pause (the world keeps ticking as before), the video export (one tick per frame
  tick). Sounds come with the world's ticks (packets, Minecraft's own sounds of entities), footsteps made by
  `PlayerSounds` only on world ticks.
- Not slowed: block entity animations (chests, pistons), rain, the sky.

**Tick steps** (keys `,` `.`, 0.9.1, client: "immer an die festen Gameticks anheften"): a step lands on the next / the
previous recorded game tick – the time of a SELF_CAMERA record (one per tick of the recording player's game, read
ahead in the file / from the history of applied ones), so each step shows exactly one tick more or less of what that
game received. No such record within 250 ms (no world, very old files): the 50-ms grid from the timeline's start
(`ViewerMath.nextGridTick`).

## Playback (M2, M3)

`dev.gamerewind.replay` (Java) + `Replays` (Kotlin):

- `ReplayStream` reads/decompresses segments on `GameRewind-ReplayLoader`, one segment ahead; the client
  thread only iterates records already in memory.
- `ReplayPlayer` (ReplayMod's approach, own implementation): `Connection(CLIENTBOUND)` inside an
  `EmbeddedChannel` with an outbound handler that drops everything the client sends; a real
  `ClientPlayNetworkHandler` with a separate camera profile. Records are decoded on the client thread at the
  start of every tick (`TickEvent.Start`) up to the replay clock and passed to `packet.handle(handler)`.
- `PlaybackFilter` (raw-byte level, protocol 47):
  - JoinGame: entity id → `-1789` (camera), game mode → spectator, reducedDebugInfo → false. The original
    id is kept (`recordedSelfId`), so the recorded own player (synthesized by `SelfRecorder`) is a normal entity.
  - Respawn: game mode → spectator; same-dimension respawns (own death) are skipped so the camera stays.
  - PlayerPosition (S08): only the first after JoinGame/Respawn (places the camera, closes the terrain screen).
  - Explosion: player knockback zeroed. ChangeGameState reason 3 (game mode) dropped.
  - Dropped: health, XP, held item, all window/inventory packets, abilities, sign editor, plugin messages,
    camera, combat event, resource pack, statistics, tab-complete (own state goes to `RecordedSelfState` in M5).
  - Spawn packets whose player has no tab entry yet are deferred until the tab entry arrives (1.8.9 would NPE).
- `Mixin_ClientPlayerEntity`: in 1.8.9 `isSpectator()` comes from the tab list; the camera has no entry, so
  the mixin answers `true` for the camera while a replay is open (noclip flight).
- Recording is never started for an `EmbeddedChannel` (the replay connection).
- **Keyframes during playback** (`PlaybackCursor`): the keyframe the playback starts from is applied (file
  start, after a jump); all later keyframes are skipped – they only repeat state the client already has.
- **Jumping** (`ReplayPlayer.seekTo`, keys J = −5 s, L = +5 s): forwards = apply everything in between at
  once. Backwards (or more than 60 s forwards past a keyframe) = continue the stream at the newest keyframe
  segment ≤ target, apply the keyframe and fast-forward to the target. Since 0.5.1 the world stays if the
  keyframe belongs to it (see "Jumping in place"); otherwise (other dimension/world, start of a session without
  keyframe) like ReplayMod's restart: close the fake connection, `setWorld(null)`, open a new connection.
  While fast-forwarding, sound/particle-only packets (Effect, Sound Effect, Particle, lightning) are skipped;
  afterwards all sounds are stopped and particles cleared. The free camera keeps its position and direction if
  the dimension is the same (see "Camera rules"). The time of every jump is logged (`Replay: jumped to … in …
  ms (…, world kept: N chunks kept, M replaced)` or `…, new world`) to check the spec's target of < 300 ms.
  Jumps never go before the first Join Game (0 % used to close the replay: "could not be rebuilt").
- **Start**: the world before the view start (recording start / clip start) is built the same silent way;
  then the camera is put exactly where your own eyes were at that moment (SELF_CAMERA).
- **Chat**: received chat is cleared when a replay starts, after a jump back and when it closes (your own
  sent-message history is kept), so lines are not shown twice.
- JoinGame keeps the hardcore bit when the game mode is set to spectator (since 0.5.1; hardcore hearts in
  the views were never shown before).

## Jumping in place (0.5.1)

Asked by the client ("das schnelle Zurückspulen"). Unloading the world for every jump back makes Minecraft
run a full garbage collection (`System.gc()` in `setWorld`), restart its chunk renderer and rebuild every
chunk mesh, create a new camera entity (other mods react to the world change, e.g. cosmetics). Now
`ReplayPlayer.rebuildFrom` lets the keyframe's Join Game decide:
- **Same world** (dimension, level type and hardcore flag equal – `PlaybackFilter.joinWorldKey`): the world,
  the camera entity and the chunk meshes stay. First everything the keyframe sends again is removed
  (`resetInPlace`): all entities except the camera (removed at once and completely, incl. entities still waiting
  for their chunk – `ClientWorldAccessor`; until 0.5.2 a synthetic Destroy Entities, which Minecraft carries
  out only at the next tick – the cause of invisible players, see "Views"), the tab list (Player List Item "remove"), tab header/footer
  (`GameGui.resetPlayerTabOverlay`, a packet cannot empty them in 1.8), scoreboard objectives and teams
  (Scoreboard API), weather (Change Game State 2/7/8), world border (defaults), a shown title, block cracks
  (Block Break Animation −1 for every breaker seen), difficulty from the keyframe, own HUD state. The
  keyframe's Join Game is skipped (its entity id is taken), its camera placement as well. Then the keyframe is
  applied (`PlaybackCursor.applyKeyframe` – exactly the keyframe, so the clean-up below happens at its end),
  then the stream to the target as before.
- **Chunks** (`ChunkHistory`, Minecraft-independent): every applied packet that touches chunks (Chunk Data,
  Map Chunk Bulk, block changes, signs, block entities, block actions, explosions – `ChunkTouch`) records the
  stream time per chunk, and which chunks are loaded. A keyframe chunk is **replaced** if it is not loaded or
  it or one of its 8 neighbours (Minecraft relights across chunk borders on its own) changed at or after the
  keyframe; replaced chunks are unloaded first (loading over a loaded chunk would keep its block entities),
  a Map Chunk Bulk is rebuilt with only those chunks. Block changes/signs/block entities of the keyframe apply
  only to replaced chunks. Loaded chunks the keyframe does not have are unloaded at its end. Keyframe packets
  count as "just before" the keyframe time, so jumping to the same keyframe again keeps them. Jumping forwards
  via a keyframe replaces every chunk (what changed up to it was never applied) but still keeps the world.
- **Other world**: as before (`setWorld(null)`, new connection, the keyframe builds everything).

Checked: `InPlaceSeekTest` (record → play → jump in place 19 times through a scenario with chunk
loads/unloads, block changes, signs, two dimension changes: the chunks equal a world built from scratch every
time) and offline with all 6 real recordings (`devtools/.../InPlaceReal`, 30 jumps each, 180 jumps: chunks
identical to a fresh world every time). Chunks kept per jump back: singleplayer 92–93 %, Minemen 3–73 %
(small arenas where blocks change all the time and chunks load/unload while players move; without the
neighbour rule it would only be 12–62 %). The saving that matters most is the rest: no world unload, no full
garbage collection, no renderer restart, the camera stays. Synthetic packets are checked with Minecraft's
decoder (`ResetPacketsMinecraftTest`). The real time in the game shows the log line of every jump.
- **NPC skins**: after spawning a player the viewer makes it remember its tab entry right away
  (`getSkinTextureLocation()`); live, this happens on the first rendered frame, and servers often remove NPC
  entries right after spawning them – in a replay both can fall into the same tick.
- Verified offline on the real Minemen recording: patched JoinGame decodes to id −1789 / SPECTATOR, 32
  explosions decode with zero knockback, own player present (1 spawn, 1870 teleports, 198 equipment, 81 hotbar
  changes, 131 inventory snapshots, 2205 camera records).

## Local verification without the user's PC

`devrefs/devrefs.zip` (created by the first build) contains the exact compile classpath. With it, Java is
compiled with `javac` and Kotlin is type-checked with the Kotlin 2.0.21 compiler shipped inside Gradle
(`-Xskip-metadata-version-check`) in the cloud workspace, so most compile errors are found before a build
on the user's PC. Tests run there with a tiny JUnit stand-in; the real JUnit run happens in the user's build.

## Build on the user's PC

The cloud workspace cannot reach the Minecraft/Ornithe/Polyfrost Maven repositories, so the mod is built on
the user's Windows PC with `BAUEN.bat` (→ `werkzeuge_bauen.ps1` → `gradlew build`). The script writes
`logs/build-log.txt` and `logs/letzter-build.txt`, copies the jar to `fertig/` and, on the first build, runs
`exportDevRefs`, which zips the compile classpath (named Minecraft jar, OneConfig, PolyCompose …) and the
Feather `.tiny` mappings into `devrefs/devrefs.zip` so exact names can be looked up instead of guessed.

## Decisions of the client

| Date | Topic | Decision |
|---|---|---|
| 2026-12-08 | Name / licence | "GameRewind"; GPL-3.0-or-later (ReplayMod code may be reused where it saves effort) |
| 2026-12-08 | Build | on the client's Windows PC via `BAUEN.bat`; jar is copied to the OneClient mods folder automatically |
| 2026-12-08 | Viewer size | fills the whole game window (no small preview window like video editors); OS fullscreen stays an option, default off |
| 2026-12-08 | Own view | hotbar, hearts, hunger, armor, XP, held item **and the full inventory** (open with a key, e.g. E) at any moment of the replay |
| 2026-12-08 | Other players' view | the item currently in their hand is shown in **hotbar slot 1** (no memory of earlier items). Hearts if the server sent their health, armor bar from their armor; hunger/XP are never sent for others → hidden. Elements without data are hidden, not faked |
| 2026-12-08 | Other OneClient HUDs | setting "show other HUDs in the replay" (default off, they would show live data). Planned via OneConfig's `Hud.suppress`, owned by the viewer HUD, so it lifts automatically when the viewer closes – small effort |
| 2026-12-08 | Compression | setting "Compression level" 1–9, default and recommendation **3** (measured) |
| 2026-12-08 | Clip hotkey | **F8** (free in vanilla 1.8.9: smooth camera is unbound by default) |
| 2026-12-08 | Pause menu | OneClient pause menu: three movable OneConfig HUD widgets (clip, start/stop recording with timer, view recordings), only visible in the pause menu. Vanilla pause menu: the same three as plain buttons on the left |
| 2026-12-08 | "View recordings" | in the pause menu and in the config (Viewer): opens an overview with the last 12 recordings and all clips, switchable tabs. Plus "View last recording" in the config |
| 2026-12-08 | Speed control | a visible button for the camera speed in the viewer, so a turned mouse wheel never silently makes the camera fast |
| 2026-12-08 | Languages | all texts translatable, follow the game/OneClient language, fallback English. Shipped: English, German |
| 2026-12-08 | Order | keyframes (M3) before the recordings overview |
| 2026-12-08 | Overview design | Minecraft style first; later automatically OneClient's chosen design (modern OneClient look or Minecraft look) plus a "Design" choice in GameRewind's settings |
| 2026-12-09 | Look | stay with the Minecraft look, no other design needed |
| 2026-12-09 | Author / version | author "EnderLumi"; the version is shown in the mod list (also at the start of the description). Version scheme 0.&lt;milestone&gt;.&lt;fix&gt;, now 0.4.1 |
| 2026-12-09 | Teleports | the free camera goes along when the recorded player is teleported |
| 2026-12-09 | Teleports, refined | not on respawns within a match: the camera only follows teleports farther than a setting "Camera follows from" (the client suggested 128 blocks; measured respawns reach 139 blocks, so the default is **256**, adjustable 32–1024). After jumping in time the camera stays where it is unless it is then farther away than that. Free camera only – the coming player views (M5) always sit in the player |
| 2026-12-09 | Jumps | ±5 s everywhere (buttons, J/L, arrows) |
| 2026-12-09 | Keys | one tick back/forward (`,` `.`) and faster/slower (`+` `-`) as keybinds in GameRewind → Viewer; they also work while looking around with the right mouse button. Camera speed stays on the mouse wheel |
| 2026-12-09 | Blur | the game behind the replay controls must not be blurred (GUI blur mod) – ideally by no blur mod at all |
| 2026-12-09 | Rewind | asked whether jumping back can avoid reloading the whole world → wanted ("das schnelle Zurückspulen"): 0.5.1 jumps in place |
| 2026-12-09 | Blur | controls without blur with every mod → 0.5.1: the controls are no screen any more; then M6 |
| 2026-12-09 | Findings on 0.6.0 | other HUDs always shown; game recordings: camera where the player is 1 s after the start; settings tab "Game Recordings"; some Hypixel game recordings 0 s long; the oldest recording beyond the limit is deleted without asking; "Save" moves a recording to a Saves tab/folder, never deleted (not for clips); tabs "Recordings (12 of 12) / Clips (4) / Saves (2)"; question whether all sounds could be made instead of recorded (answered, not implemented, see below) → 0.6.1 |
| 2026-12-10 | Findings on 0.7.0, M8 | popup duration down to 0 = no popup (done, replaces the on/off switch); ranked on Minemen checked (works); asked what the detection debug log is for (answer: a diagnosis tool, stays, off by default); idea "make the sounds of far players" – assessed (measured, recommended for M9, not implemented); M8 started. Decided by me, to confirm: defaults 1080p / 60 fps / medium / player views with HUD, encoder automatic; FFmpeg installed by the user with steps + download page + folder button (no automatic download, see proposals); clip videos in the main menu after a notice with "Not now"; I/O keys for the part |
| 2026-12-10 | Findings on 0.9.0 | sound in videos works; Hypixel waiting rooms no longer recorded; in addition **every game under 10 s is thrown away**; graphics card hint wanted, but **during the export**, not in the dialog; slow motion through ticks wanted, and `,`/`.` must **land on the game's ticks** → 0.9.1; asked what is missing for 1.0.0 |
| 2026-12-10 | Findings on 0.9.2 → 0.9.3 | tests passed: preparation, bow/eating/blocking in new recordings, fishing rod, games one after another (Minemen and Hypixel), other modes, Housing not recorded, export with sound, FPS same with and without the buffer; the ranked Archer game (before 0.8.1) still without own bow – expected, not in the file; asked: cursor hidden with the controls, player views turn late, slow motion makes players jump back and forth, F5 body wrong, many sounds missing ("alle, die technisch möglich sind"), the graphics card note **before** the export on a second page with all FFmpeg problems, the first page without FFmpeg messages; Java newer than 25? |
| 2026-12-17 | Logo → 0.9.10 | "ein Logo/Icon für diese Mod … nur 2 Farben: #18759e und #000000 … gerne etwas Shading … aber recht clean". Decided by me: a counter-clockwise replay arrow around two rewind triangles, #18759e with a light-to-dark gradient of the same blue (#1e8abb → #135f80) on a black square (first rounded, 0.9.10: "nicht so einen abgerundeten Rand, das ist ja kein App-Icon") with a faint radial lift (#121212 → #000000); readable at 32 px; on the dark OneConfig card only the glyph in flat #18759e (no square, no gradient – safest for its SVG renderer) |
| 2026-12-17 | Findings on 0.9.8 → 0.9.9 | with the moving lines on, the overview's rows leave the list box at the top and bottom (screenshot); Sumo recordings work; the "game recorded" notification often shows a wrong time, the overview the right one → **0.9.9** |
| 2026-12-17 | Publishing, overview lines → 0.9.8 | asked: may the project be GPL-3.0 (ReplayMod's licence)? Must AI use be stated? README: a table of all default keys; the privacy points done (other players' names out, `.gitignore`); the third line of a recording "meistens sehr lang … Man kann nicht alles lesen": a setting to switch between the static line and one that **moves slowly to its end and back** → **0.9.8**. Decided by me: default on (the static one is what he could not read), also for the title and the second line; speed 20 GUI px/s with 1.5 s at each end; the README gets a short AI disclosure (not required by law for GitHub, required on Modrinth) |
| 2026-12-17 | Findings on 0.9.6 → 0.9.7 | hand calm in slow motion in both views; camera timing "nicht ganz, aber gut genug"; asked: **free-camera videos from where the camera is now, not following the player**; **no invisible armor stands in videos** (Minemen's leaderboard holograms); a **grey note at the bottom right when the viewed player is outside the recorded range**; **minimum game length 9 s, Sumo at any length**; the recording line **without "Game" first** (manual recordings keep their word); a much **shorter INSTALLATION.md** that also works without OneClient; the **README ready for GitHub** and what publishing needs; a player invisible after `,`/`.` in the replay of 16 Dec 22:28 (17 Dec 11:25) → **0.9.7**. Decided by me: the armor stands' floating names stay in the video (every player saw them), only the see-through bodies go; the note is not in the video |
| 2026-12-16 | Findings on 0.9.5 → 0.9.6 | in slow motion the hand and its item **still shake, in other players' views and in his own** ("Ich kann dir leider wirklich überhaupt nicht sagen, woran das liegt. Vielleicht gibt es ja auch Konflikte mit anderen Mods"); another player's view is still **about 1/20 s ahead** of the gameplay and of how the head should be turned → **0.9.6**. Decided by me: the delay is fixed at the measured 50 ms (no setting) and only for other players' views |
| 2026-12-15 | Findings on 0.9.4 → 0.9.5 | the player view now seems to turn **ahead** of the player ("jemand schaut auf einen Block, dann dreht sich die Kamera in die Luft und dann wird erst der Block platziert"); his first Minemen tournament (15 Dec 22:15) was not recorded; **tabs of the recordings overview: the open one white, the others grey** ("oder liegt das nur an meinem Texturepack?" – no: Minecraft's code greys a button that cannot be pressed); in slow motion the hand and its item **still shake** → **0.9.5**. Decided by me: every tournament match a recording of its own (like a duel), the round in the label |
| 2026-12-15 | Findings on 0.9.3 → 0.9.4 | export steps (second page) work; slow motion: players smooth now, but PolyHitbox boxes and the hover frame still jump; the item in the hand shakes slightly all the time; players invisible again a few times ("Überleg, ob du … wie man zurückspult"); asked: notifications ("Export fertig": Fertig / Ordner öffnen) clickable without the chat, during and after the export; export setting **GUI size, default Auto = the size set in Minecraft** (decided by me: the same share of the picture as in the game window – his 1440p video got the window's 4×, which looks smaller); **no hit boxes in the video**; his first Minemen event (14 Dec 12:47, Sumo) was not recorded; **won/lost in the recordings' description, through a system that makes adding servers easy** ("nicht nur für Hypixel und Mineman"); more Minemen modes than Bed Fight → **0.9.4**. Decided by me: results only from what the server says (no guessing), the opponent shown too, own server files in `servers/` next to `rules.json` |
| 2026-12-10 | Requests after 0.9.1 | size/fps/quality changeable in the export dialog, the settings stay the defaults; a switch for the added far sounds that explains the 16-block range; old/empty files deleted; changelog, installation guide for other players (from the finished jar), a detailed test list (no time to test now) → **0.9.2** ("9.2" taken as 0.9.2). Decided by me: sound and HUD in the dialog work the same way; `"java": ">=25"` in `fabric.mod.json` so a too old Java gets Fabric's message instead of a crash; the changelog in English like the README |
| 2026-12-09 | M7 | "Mach jetzt weiter mit dem Meilenstein 7" – checked with his logs of two weeks. Decided by me, to confirm: a match that never began (opponent leaves in the countdown) is not kept as a recording (it would push real games out of the 12); the end of a game keeps its real cause when "Play again" comes during the end delay |
| 2026-12-09 | M6 | started right after 0.5.4 without waiting for feedback (client away). Decisions made by me, to confirm: Hypixel location through the Mod API subscription (see "Game detection"), game recordings start their timeline at the game start, unknown servers not recorded automatically, popup 10 s |
| 2026-12-09 | Findings on 0.5.3 | no invisible players any more; hide what only he saw (chat, titles …) in the opponent's view; bobbing and dynamic FOV only if switched on in Minecraft/OneClient mods (he has both off); the opponent's view felt "versetzt und verzögert" → 0.5.4; then M6 without stopping |
| 2026-12-09 | Findings on 0.5.2 | players sometimes invisible after rewinding / view switch; **sneaking should switch to the free camera** (Esc too); every sound from the viewed player's perspective, also footsteps and fall damage; block breaking with cracks; the replay from a player should feel like a screen recording; clips only as long as set (trim the buffer when watching) → 0.5.3 |
| 2026-12-09 | Findings on 0.5.1 | hotbar stays at the bottom (toggle), hide delay slider (0 = never, default 3), no second crosshair, F5 shows the viewed player, hover frames right in F5, hearts on Minemen, shorter mod description; asked back: sound in player views, sneaking → free camera (cause not found, now logged) |

## Viewer controls (M4, no screen since 0.5.1)

`ViewerOverlay` draws the controls in Minecraft's style as part of the HUD (`Mixin_GameGui`: after
`GameGui.render`) – **not as a screen**: GUI blur mods blur the game behind every open screen, so any screen
would blur the replay behind its controls (client: "ohne Blur bei jeder Mod"). Without a screen there is
nothing to blur. Layout as before:

- bottom bar: timeline (played part red, knob, percent; click jumps, dragging scrubs with at most 10 jumps per
  second and an exact jump on release, hover shows the time), play/pause, −5 s / +5 s, current / total time,
  replay speed − 1× + (0.25–4×), camera speed − 1× + (0.25–4× of the normal spectator speed);
- top: "← Leave replay" (same as Esc → Disconnect, incl. the way back), the title (server/world · date) with a
  one-line hint, "View: …" (M5);
- clips (0.5.3, client: "Wenn man 30 sekunden clip eingestellt hat, sollen es auch nur 30 sekunden sein"): a
  clip file holds the newest keyframe before the clip start plus up to 30 s more, so the world can be built.
  The timeline now starts at the clip start (`originUs` = view start): 0:00 to the clip length, jumps never go
  before it. Recordings keep their full length.
- auto-hide after a few seconds without mouse movement while playing (slider "Hide the controls after", 0–15 s,
  default 3, 0 = never), F1 hides everything (Minecraft's own F1: no HUD, no controls). Since 0.9.3 the cursor and
  the frame around the player under it go too (client: "dass dann auch die Maus ausgeblendet wird und somit auch das
  Drüberhovern über andere Spieler nicht mehr angezeigt wird"): the overlay grabs the mouse like Minecraft does
  (`Mouse.setGrabbed`, only LWJGL functions Minecraft itself uses, so every LWJGL layer has them) but without giving
  the game the focus – moving the mouse does not turn the camera; any movement (`Mouse.getDX/getDY`), a click, a
  screen, losing the window focus, pausing or the right mouse button bring it back at the same place. Not while the
  mouse rests on the controls (they stay).
- In a player view the hotbar/hearts/armor stay at the bottom and the controls lie over them (the client's
  preference, 0.5.2); setting "Hotbar moves up above the controls" (default off) moves them up instead. The
  shading of the bar is drawn before the HUD, so the hotbar is not darkened.

Mouse and keyboard (spec 8.5/8.6) – read by the overlay itself every frame (`Mixin_GameRenderer` HEAD of
`render(float,long)`, LWJGL via `mc.Lwjgl`; edge detection per frame); what a click or key asks for runs at
the start of the next client tick, never in the middle of drawing a frame:
- The mouse is free like in a video player: `Mixin_Minecraft` cancels `lockMouse` while a replay runs, except
  while the **right mouse button** is held in the free camera outside the controls – then the overlay grabs the
  mouse (`lockMouse`) and the camera turns as usual; on release `unlockMouse`, and the movement keys still held
  are set again (Minecraft releases all keys when it frees the mouse). The pause menu does not open just
  because the window lost focus.
- WASD / Space / Shift fly the camera natively (no screen = Minecraft reads the keys itself). In a player view
  the movement keys are held released (the camera sits in the player). **Space stays "fly up"**.
- Keys (OneConfig keybinds in GameRewind → Viewer, changeable, only acting while no screen is open – so they
  also work while looking around): K play/pause, J/L ∓5 s, `,`/`.` one tick back/forward (pauses), `+`/`-`
  replay speed, V views, F Freecam, P my view. Defaults are SDL scancodes (OneConfig on 1.8.9 = physical key
  positions); `+`/`-` use the German positions (US `]` and `/`) when the system language is German, else
  `=`/`-`. Fixed keys read by the overlay: ←/→ ∓5 s, 1–9/0 jump to 10–90 %/0 % (`Mixin_SpectatorGui` keeps
  the number keys and the middle button from opening Minecraft's spectator menu). Minecraft's own keys: Esc =
  pause menu, in a player view back to Freecam (sneaking too, since 0.5.3); E = your recorded inventory (`Mixin_Minecraft` swaps the
  inventory screen); F1; T chat; Tab player list. A chat screen that opens within 250 ms after a viewer
  keybind is cancelled: on German keyboards the default "slower" key `-` is Minecraft's command key `/`.
- The camera never attacks, uses or picks anything (`doAttack`/`doUse`/`doPick` are cancelled in a replay –
  as a spectator, right-clicking a chest would open it).
- Mouse wheel: Minecraft's own spectator fly-speed wheel; `ReplayPlayer` turns each change into one step of
  the viewer's camera speeds (same steps as the − / + buttons). The camera speed is kept across jumps.

Jumps without flicker: while `ReplayPlayer` rebuilds the world for a new world, `Mixin_ProgressRenderer` skips
the loading screen and `Mixin_Minecraft` keeps the current screen (Join Game would open "Downloading terrain").
Jumps in place never touch screens.

Other OneClient HUDs are hidden during a replay; setting "Show other HUDs in the replay" (default off). Until
0.6.0 only with OneConfig's own temporary suppression (`Hud.suppress`), owned by GameRewind's small "Replay"
HUD – OneConfig applies such a suppression only while its owner is in the HUD layout and shown, so in a
OneConfig profile without that HUD nothing was hidden (client, 0.6.0: "es werden immer alle meine OneClient HUDs
angezeigt"; most likely his active profile "1.9+" has no such HUD – the profile's HUD layout could not be read). Since 0.6.1 `Mixin_HudManager` answers OneConfig's
`HudManager.isSuppressed(hud)` – asked before every HUD is drawn (`shouldDraw`, `drawHud`, checked in OneConfig
1.11.1's classes) – with "yes" for every HUD that is not GameRewind's while a replay is open (flag set every
tick, so from the first frame). Nothing is changed in the HUD settings. The owner-based suppression stays as a
second way (logs once if the owner is missing). `require = 0`: if OneConfig renames the method, nothing breaks.

**Deviation from the spec (9.1 "everything is a OneConfig HUD"):** the controls are drawn by GameRewind itself
in Minecraft's style, not as movable OneConfig HUDs. Reasons: OneConfig's click regions are experimental and
have no dragging (the timeline needs it), custom HUD graphics need Compose code that cannot be compiled and
checked here. The client prefers the Minecraft look (decision 2026-12-09). Consequence: the bar is not
movable in the HUD editor; it is always at the bottom like on YouTube.

## Views (M5)

`CameraViews` (owned by `ReplayPlayer`) knows the current view: **Freecam**, **My view** or **another player**
(by UUID, so it survives deaths/respawns and jumps). Switch: click a player (ray from the mouse with the real
FOV, hitboxes +0.3 blocks, hover shows a frame and the name; since 0.5.2 from where Minecraft really drew the
frame – `Camera.getPos`, so also behind/in front of the player with F5 – the viewed player is not offered), the "View: …" button / key V (list: Freecam,
My view, loaded players closest first, then the other real players of the tab list greyed out; search field
from 17 players), F = Freecam, P = My view, Esc in a player view = Freecam (spec 8.5), and since 0.5.3 also
**sneaking** (Shift) like a spectator leaving a player in Minecraft (client's wish).

How a player view works: the camera stays the replay's own (spectator) camera entity and is moved every
client tick end into the viewed eyes – position and rotation from SELF_CAMERA (my view, interpolated between
records, one tick late so a record after the shown moment always exists) or from the entity (others: head
rotation, sneaking lowers the eyes by 0.08). The previous tick's pose is the start of Minecraft's render
interpolation, so it is smooth at every speed. The camera also copies what the first-person hand needs (held
item into its own empty inventory, arm swing, eating/blocking); the mixins show the hand although the camera is
a spectator, borrow the viewed skin/arm model and the field of view (wider while sprinting), hide the viewed
body in first person and keep the camera from making eating sounds twice. In third person (F5) the viewed
player is drawn with their own skin, armor and movements and the camera entity is hidden instead (0.5.2;
before, F5 showed only the spectator camera's head). A new arm swing of the viewed player also calls the
camera's own `swingArm()` (0.5.2: the client saw no first-person swing; the fields were copied, but mods that
animate the swing from that call – he uses OverflowAnimations – did not see it; the swings are in the
recordings: 32–142 per Minemen recording for himself, measured with `devtools/ViewScan`). Every view switch
is logged with its cause (`Replay: view → … (Esc / F key / click / view list / …)`). WASD flight and right-click look only work in
Freecam. If the viewed player is not loaded (out of range, dead) the camera waits where it is
("… (out of range)") and continues as soon as the player is back. Since 0.9.7 (client: "Bei Minemen werden immer nur so
4 Chunks geladen, weswegen es in Fireball Fight häufig passiert, dass wenn man jemandem zuschaut und der stirbt, die
Kamera einfach still in Position bleibt – das ist vielleicht etwas verwirrend beim ersten Mal") a grey line at the
bottom right says so ("… ist gerade außerhalb der aufgenommenen Reichweite", above the controls when they are shown,
never in the video), and the log says when the viewed player leaves the recorded world and comes back, with the
timeline time (`Replay: P1 is outside the recorded range (not in the world) at 12.3 s`) – once per change, not again
after every jump.

HUD (`PlayerViewHud`, drawn by `ViewerOverlay`): vanilla textures, positions and animations (hotbar with items,
selected item name, hearts incl. absorption, poison/wither/hardcore, low-health shake, regeneration wave,
blinking after damage; armor; hunger incl. hunger effect; XP bar and level). No crosshair since 0.5.2:
Minecraft or the crosshair mod draws its own (there were two). Data:
- My view: `RecordedSelfState` – the own-state packets the camera must not get (Update Health, Set
  Experience, Held Item Change, Set Slot/Window Items of window 0, from the server and from `SelfRecorder`) are
  now decoded and kept instead of dropped; they are part of every keyframe, so jumps rebuild them. Effects,
  absorption and max health come from your recorded entity. **E** opens `RecordedInventoryScreen`: your
  recorded inventory (armor, 27 slots, hotbar, crafting grid, your player model), read only.
- Another player: their held item in hotbar slot 1, armor from their armor, no hunger/XP (never sent). Hearts:
  from the scoreboard if a score under the name (slot 2) or in the tab list (slot 0) shows health
  (`HealthScore`: shown as hearts, or "health"/"heart"/"hp"/❤/♥ in the name); otherwise from the entity data
  (synced data index 6) if the server sent it. Measured in the Minemen recordings: the entity data of the
  opponent only ever says 0 or 1 (hidden on purpose), the real health 0–20 is the score of "Health-Below"
  (under the name).
- The first switch to another player per game start shows a short note that their viewing direction is only
  approximate (rounded by the server, 20 updates/s) – spec 8.4.

Feel of the view (0.5.3, client: "wie wenn es einfach ein normales Recording vom Screen ist"): the camera
copies what Minecraft's own player would have for the view – walking distance and `bob` (view bobbing, from
the horizontal movement per tick on the ground, like `PlayerEntity.tickMovement`), `tilt` in the air, the hurt
tilt (`damagedTimer`/`damagedTime`/`damagedSwingDir` from the viewed player, set by the server's hurt status),
and the block outline of the looked-at block (`GameRenderer.shouldRenderBlockOutline` – a spectator has none).
Since 0.5.4 (client: "nur wenn man das auch in Minecraft eingestellt hat, bzw. in OneClient-Mods") nothing of
this is forced: Minecraft's own code draws it from the camera entity, so its options and every mod that hooks
that code decide – bobbing only with "View Bobbing" on (also checked by GameRewind itself), the hurt tilt through
`applyHurtCam` (BetterHurtCam …). The field of view is no longer returned by GameRewind (0.5.3 replaced
`getFovModifier`, which bypassed FovChanger): the camera gets the viewed player's sprinting (`setSprinting`),
movement speed (attribute, incl. speed effects, without the sprint bonus – servers send only the sprint flag of
others, `MoveScan`), flying (own view: SELF_CAMERA flag 8 since 0.5.4) and bow use, and Minecraft computes the
field of view itself in `GameRenderer.tick`, before the camera's own tick (where a spectator is set back to
flying). Back in the free camera it is a normal spectator again. Not reproduced: bow-pull FOV, the hand when
another mod replaces Minecraft's first-person rendering completely (the hand injection is optional,
`require = 0`).

**No delay in player views (0.5.4)** – client: "wie als würde ich immer leicht versetzt und verzögert zuschauen".
Measured (`MoveScan`): servers send other players' positions every 2 ticks (most gaps ≈ 100 ms), and Minecraft
glides them over 3 ticks towards each new position (`RemoteClientPlayerEntity.lerpSteps`); their pitch glides the
same way, their head yaw jumps. Played over the real recordings (`devtools/.../MotionSim`), the glided position
trails the positions in the file by 110–140 ms, on average 0.13–0.63 blocks – the camera sat in a body that was
always a little behind. A live game cannot do better, a replay can: the next positions are already in the file.
`ReplayStream.lookAhead` shows the records after the playback position without moving it (rest of the current
segment, the next segment if the loader already has it – never waits); `PlayerMotion` takes the last position,
pitch and head yaw the server sent (`lastKnownX/Y/Z`, own bookkeeping of the look packets) and the next ones
within 1 s (200 ms until 0.9.2, 650 ms until 0.9.4), and puts the camera between them, the movement taking place in the span before
the next packet (at most 100 ms – or the whole gap, see below; teleports > 4 blocks are not glided; angles the
short way round). The viewed body is moved to the
same pose every tick (F5 shows the camera exactly at the body). The camera's yaw is kept continuous (Minecraft
does not wrap the camera's yaw between two ticks; a head turn across ±180° made it spin). Your own view no
longer runs one tick late: the next SELF_CAMERA record is read ahead as well. Other players seen from a player's
eyes keep Minecraft's gliding – that is what the viewed player's own game showed of them.

**Turning without stops (0.9.3)** – client: "fühlt es sich wieder so an, als würde sich die Kamera immer leicht
verzögert nur drehen". Measured on his recordings (`TurnScan`, 4 files): the server checks a player every 2 ticks
and sends the head rotation only when it changed by at least 4 units (5.6°) – no step below 4 units at all, gaps of
90–110 ms while turning, longer while turning slowly. So a slow turn arrives as 5.6° steps every few hundred ms, and
gliding each step only in the last 100 ms made the view stand and jump ("stop and go"). `PlayerMotion.glide`: after a
gap longer than one check, a step that would have stayed under the threshold until the check before it (even speed
over the gap, at most 600 ms) is spread over that gap; a bigger step (a flick after standing still) still happens
in the last 100 ms. The same for pitch and position (threshold 1/8 block). Played over the four recordings
(`TurnSim`, camera yaw at 60 fps): stop-and-go ticks 11/14/2/0 → 5/6/1/0, more ticks with movement (954 → 1278 in the
Bridge game), the change of speed per frame −5…−10 %; quick flicks unchanged (none starts earlier). What remains is
the data itself: 10 rotations per second, in 5.6° steps, ½ ping late – a view smooth like the player's own mouse is
not in the file.

**Not turning ahead of the player (0.9.5)** – client: "jetzt habe ich das Gefühl, die Kamera ist dem Gameplay
voraus. Also z. B. jemand schaut auf einen Block, dann dreht sich die Kamera in die Luft und dann wird erst der Block
platziert". The 0.9.3 rule took every small step after a gap for a slow turn: a 4-unit step always passes it, so the
first step of a turn after standing still was spread over the whole pause (up to 600 ms) – the camera began to turn
while the player still looked at the block. The threshold alone cannot tell the two apart (measured now: look
packets carry steps of 1–3 units too – yaw and pitch are sent together when either crosses 4 – the head packet
never). The steps around a step can (`PlayerMotion.glideSpan`): turning the same way at the last packet and the gap
at most three checks – the turn slowed down, spread over the gap (nothing begins early); else the next step in the
same direction: one check later – the turn goes on at full speed, so it began in the last check; slower – a slow
turn at that speed; else the step before (a pause in a turn); nothing – the last check. For this the look-ahead
reads the sample after the next one as well (within 400 ms of it; 1 s ahead in all, so a step's span never changes
while it is glided) and the bookkeeping keeps the last two steps. Over 47 of his recordings (`LeadScan`, 17,856 head
and pitch steps of other players): arm swings (placing, hitting) while the camera had already begun a turn the
player had not, 316 → 41; time turned earlier than the last 100 ms, 342 s → 134 s; stop-and-go ticks 162 → 106.
- Minemen moves players with entity **teleport** packets (≈ 70 % of their movement packets, `devtools` count over 20
  recordings); they are now steps like relative moves (only more than 4 blocks is a teleport that is not glided).
- **Slow motion** (client 0.9.4: "Bei langsamer Geschwindigkeit ist das Zittern der Hand und der Items darin immer
  noch da"): the world applies the packets up to its own time, the camera's time runs smoothly up to 50 ms behind it
  (`WorldClock.cameraTimeUs`). A packet applied ahead of the camera's time put the camera there at once, and it waited
  until the next one: on Minemen (a packet every tick) a jump and a stop in every tick of the world – the whole view,
  and with it the sway and bobbing of the hand, shook. Now the camera stays on the last step until its time
  (`PlayerMotion.behindLastPacket`, the same span the step had before it was applied). `SlowSim` over his five
  recordings of 15 Dec at 0.25×: jumps of the camera 2,075 / 5,154 / 4,233 / 488 / 12 → 12 / 7 / 5 / 8 / 11 (stops
  2,935 → 1 in one of them); at 0.5× likewise. Your own view had this right already (it interpolates its own history).

**One tick later (0.9.6)** – client: "Dann ist die Kamera immer noch nicht so ganz synchron mit dem Gameplay und wie
der Kopf eigentlich gedreht sein müsste. Ich habe das Gefühl, die Kamera ist immer ungefähr 1/20 Sekunde voraus."
Minecraft shows another player's head yaw from the frame after its packet (pitch and body glided over 3 ticks), and
their swing starts a tick after the packet; `PlayerMotion` spreads a turn over the time before each packet. Measured
with `HeadSync` (his five Minemen games of 15 Dec, 1×, frames at 8 points per tick, only while the head turns; the
camera's yaw shifted by −150 … +100 ms against the head as Minecraft draws it): the camera matched best shifted by
**−50 ms** in 4 of 5 games (−20 ms in the fifth); mean difference 6.6° unshifted, 5.0° at −50 ms. So another player's
view shows the pose of 50 ms ago (`ViewDelay`: the poses of the last ticks are kept and interpolated, a move of more
than 4 blocks is not glided; after a jump or a new view it starts with the pose of 50 ms before, which
`PlayerMotion` gives like in slow motion). Measured again with the delay: best shift 0 ms in 4 of 5 games (+30 ms in
one), mean difference 5.1°, pitch 8.2° → 5.8°. Also in slow motion (the history then has a pose every 12.5 ms at
0.25×) and in the video. Your own view is not delayed: it is the recording player's
camera itself, as their game showed it (already one tick behind their mouse, like everything Minecraft draws between
two ticks). (A first attempt, `AimSync` – the camera's yaw against the direction to the opponent in close combat –
was dropped: the opponent aimed at where *their* game showed you, so its best shift is their ping, not our timing.)

**The body in F5 (0.9.3)** – client: "die Beine bewegen sich nicht richtig und der Kopf und Körper sind auch nicht in
die richtige Richtung gedreht". The body was moved to the camera's pose every tick, but Minecraft animated it from
its own gliding towards the server's positions (which starts again from the pose we set – often backwards): legs from
a movement that never happened, the body turned to it, the head yaw set without its last value. `BodyAnimation`
computes the animation from the poses the camera shows, like Minecraft for a player that moves itself: leg swing
(distance × 4, at most 1, eased 0.4 per tick), the body turning towards the walking direction (or the head while
swinging) by 0.3 per tick and never more than 75° from the head; head yaw and pitch with their last values;
`CameraViews.animate` sets every value Minecraft draws from (position and last position, body, head, pitch, leg
swing) at the end of every game tick, so Minecraft's own animation of that player does not matter. Slow motion:
steps of `speed` ticks (tested: four quarter steps ≈ one tick).

**What only you saw (0.5.4)** – client: "Sachen wie Titel oder Chat werden immer aus meiner Perspektive
angezeigt … blenden wir solche Informationen, die nur mich betreffen, in der View vom Gegner aus". `OwnInfoHider`
puts aside for each frame (GameRenderer.render HEAD → RETURN) the chat lines, the title and action bar timers and
the sidebar display slots (1, 3–18; on Minemen the sidebar shows your opponent and your ping), and puts them back
at the end of the frame – by the data, so HUD mods that draw these themselves (VanillaHUD, Chatting) show nothing
either and nothing is lost on the way back to your view. Hearts under the names, the tab list and an open chat (T)
stay. Setting "Hide your chat and titles in other players' views" (default on).

Sound: see "Sounds and effects like in the game (0.5.3)" below.

Invisible players – **cause found in 0.5.3** (client: "passiert manchmal wenn ich zurück spule oder wenn ich die
view wechsel"): Minecraft's `Entity.equals` compares only the entity id. Jumping in place removed all entities
with a synthetic Destroy Entities packet – Minecraft removes those only at the *next* world tick (deferred
`removeEntity`) – and the keyframe spawned them again in the same tick, under the **same ids**. The deferred
clean-up then took the new entities out of their chunk lists and the forced set, because they were "equal" to
the old ones: alive in the world, never drawn (Minecraft draws entities through their chunk). Fix:
`ReplayPlayer.purgeEntity` removes an entity immediately and completely (`removeEntity(id)`, `removeEntityNow`,
the list of entities waiting for their chunk) – used when jumping in place and before every spawn packet whose
id is still in use (a server reusing ids has the same effect).
Before (0.5.2, kept): `VisibilityCheck` looks at every player once a second and logs,
once per change, why Minecraft would not draw them (spectator in the tab list, invisible flag, not in the
world's entity list). The recordings themselves contain no chunk loaded over a loaded chunk and no player without
tab entry (`ViewScan`). If a player is invisible without such a log line, another mod draws/culls entities (the
client has Argentum with instanced entity rendering, Polydium).

**0.9.4 – players kept drawable every tick** (client: "es ist wieder ein paar Mal passiert, dass ein Spieler
unsichtbar wurde … Überleg, ob du in irgendeiner Version wieder was daran geändert hast, wie man zurückspult").
Jumping back was last changed in 0.5.3 (the fix above); 0.9.1 only added tick steps (`,`/`.`), which use the same
jump – more jumps, more replaced chunks. His 0.9.3 log (10 Dec, 16:50) had 224 lines "removed" alternating with
"drawn normally" for the same player, and "missing from its chunk" ×4 in one check. Found with `devtools/ChunkTrace`
and `EntityTrace` on that recording and in Minecraft's bytecode:
- Unloading a chunk (the server does it around teleports and round resets – 61.42 s there, with the opponent in it;
  a jump in place replaces chunks too) takes its entities out of `World.entities` but **not out of `World.players`**
  and puts the live ones into `ClientWorld.pendingEntities`. Re-added from there by `World.addEntity`, which adds
  players to `players` without looking – the same player is listed twice.
- If the server removes that player meanwhile (61.50 s), `ClientWorld.removeEntity(id)` leaves it in the queue: it
  is added again although removed, and a removed player stays in `players` for good (the "removed" lines).
- An entity added while its chunk is not there is "linked" to Minecraft's empty placeholder chunk (the client says
  every chunk exists) and never put into the real one when it arrives – drawn again only after walking into another
  chunk. 0.5.2–0.9.3 repaired this once a second (up to a second invisible) and could hand a stale copy to the chunk
  (the ×4: four list entries, all "repaired" into the placeholder).
Now `VisibilityCheck.tick` every tick, after the world ticked: removed entities leave the queue; `players` keeps
each live player (in `World.entities`) once; every player in a real chunk (not the placeholder) that is missing
from its section is put back at once. Once a second a summary line ("N player(s) put back into their chunk, M stale
entries left out") and the reasons as before; the close line of the replay counts both.

## Sounds and effects like in the game (0.5.3)

Client: "jeden sound immer aus der Perspektive des jeweiligen Spielers … so normal wie möglich". How sound works
in 1.8.9 (looked up in the game classes, Feather names):
- Minecraft hears from `mc.player` (`SoundManager.updateListener` every frame). In a player view the camera sits
  in that player's head, so everything that plays is placed from there.
- `WorldRenderer.playSound` is empty: sounds of **other** entities that the client simulates (their steps,
  falls, swimming) make no sound on the client. A player's game makes sounds only for itself:
  `LocalClientPlayerEntity.playSound` (own footsteps, own falls, eating, being hit = entity status 2), its own
  block breaking (`ClientPlayerInteractionManager.finishMiningBlock` → World Event 2001 locally), the mining hit
  sound every 4 ticks (`tickBlockMining` → `SoundManager.play`), its own cracks (`updateBlockMiningProgress`).
- The server sends exactly those things **only to the other players** (`playSound(…)` "except the player",
  2001 "except the breaker", step sounds not at all – Minemen sends no footsteps). So a recording never had
  your own footsteps, falls, breaking and cracks, and nobody's game had the others' footsteps.
What GameRewind does:
- **Recording (from 0.5.3)**: `OwnEffects` + mixins record what your game made only for you as OWN_EFFECT
  records (record type 5): own sounds with name/position/volume/pitch, own World Event 2001, own cracks. Only
  while a recording/clip runs, never in a replay; nothing is sent anywhere. Mining hit sounds are taken from
  `SoundManager.play` only while `tickBlockMining` runs (and not inside `finishMiningBlock`, which plays the
  break sound through 2001 – recorded once).
- **Playback**: OWN_EFFECT records are applied like packets, but only where that sound was heard
  (`SoundPerspective`): step-like sounds (`step.*`, swimming, mining hits) only in your view and in the free
  camera; everything else (being hit, falling, eating, breaking) everywhere – the server sends those to the
  others too. Cracks are state: also applied while jumping; sounds and effects are skipped while jumping.
- **Footsteps of the others** (`PlayerSounds`): made like `Entity.move`/`playStepSound` (one step per 0.6 ×
  walked distance, block under the feet, snow layer, fences/walls; no step in liquids, while sneaking on the
  ground or flying), heard in that player's view and in the free camera. If the server sends footsteps itself
  (a `step.*` Sound Effect appears), the synthesized ones stop. Their falls need nothing: the server sends the
  fall sound to the others.
- **Mining of the others**: the cracks come from the server (Block Break Animation, every player). In the
  miner's view also the hit sound every 4 ticks and the small hit particles every tick (side facing the miner),
  like their own game. Your own mining (0.5.3 recordings) gets the particles the same way.
- **Breaking** (`BreakEffects`, measured with `devtools/BreakScan`): vanilla servers send 2001 to everyone except
  the breaker → played from the recording. Minemen sends **no World Event at all**, only cracks and a dig sound
  to the others → if another player's cracks were on the block, their break particles are added in their view
  and in the free camera.
- **Recordings before 0.5.3** (no OWN_EFFECT): your recorded self gets its voice back – `PlayerEntity.playSound`
  of that entity plays (`Mixin_PlayerEntity` → `Replays.voiceRecordedSelf`; being hit, eating, …), its footsteps
  and falls are synthesized (`LivingEntity.fall`: `game.player.hurt.fall.big`/`small` from 4 blocks plus the
  landing block's sound), and a block that disappears within 6 blocks of you without cracks of another player
  or a 2001 is played as your own break. Your own cracks and mining hits cannot be recovered (never recorded).
- The camera entity itself never makes sounds in a replay (`Mixin_LocalClientPlayerEntity`).

## Camera rules (free camera)

Where "your recorded self" is comes from the SELF_CAMERA records (exact, every tick), not from the entity:
right after a jump the entity is still at its keyframe position because Minecraft moves entities smoothly
over the next ticks – using it made the camera jump back on every `,` (bug found in 0.4.0).

- Only the first Player Position after Join Game / Respawn places the camera; later ones belong to the
  recorded player (spec 8.3). Such a teleport takes the camera along only if it moves your recorded self
  farther than the setting "Camera follows from" (default 256 blocks): lobby ↔ match yes, a respawn inside the
  match no. Following keeps the camera's distance to the player if it was within 32 blocks, otherwise it is
  put onto the player. Servers often send the same teleport twice; the second one counts as 0 blocks.
- After a jump in time (timeline, ±5 s, ticks) the camera stays where it is. Only if it is then farther than
  the setting from your recorded self, it is brought back – unless it already was that far away before the
  jump (you flew there on purpose). Teleports inside the jump are ignored; the end of the jump decides.
- At the start of a replay the camera sits exactly in your recorded eyes.

Measured on the real Minemen recordings (`tools/CameraSim`): every lobby ↔ match teleport (170 000 to
1 250 000 blocks) is followed, all 7 respawns (6–139 blocks) leave the camera where it is.

## Recordings overview and rotation (spec 9.7, F6)

- `LibraryScreen` (vanilla `Screen` + `ListWidget`, laid out like the singleplayer world list): tabs
  "Recordings (n of 12)" / "Clips (n)" / "Saves (n)" (0.6.1, all three counts always shown; 0.9.5 `TabButton`: the
  open tab drawn pressed with white text, the others grey – Minecraft greys a button that cannot be pressed, which
  read the wrong way round), rows with title (server or your own name), date, visible length
  (from the view start to the end), size, type, damaged/unreadable marks. Buttons: Watch (also double-click /
  Enter), Open folder, Rename, Delete (vanilla confirm screen), Done (back to the screen it was opened from:
  pause menu, OneConfig, …). Watching from a world asks first (confirm screen, mentions the way back).
  Rename/Delete are disabled for the file that is open in the viewer. **Save** (Recordings tab only, 0.6.1,
  client: "Recordings speichern, die werden in den Tab/Ordner Saves verschoben und nie automatisch gelöscht.
  Clips kann man nicht saven"): moves the file into `gamerewind/saves/` (`LibraryFiles.moveInto`, same name or
  `_2` …, atomic move, keeps the date). Saves can be watched, renamed and deleted like the others.
- Lines too long for the row (0.9.8, setting "Long lines in the overview move", default on; client: "Die dritte
  Zeile … ist meistens sehr lang. Zu lang. Man kann nicht alles lesen … Da soll dann der Name, wenn er zu lang ist,
  immer so nach links und wieder zurück nach rechts scrollen … ganz langsam hin und her"): title, second and third
  line wait 1.5 s at their start, move at 20 GUI px/s to their end, wait 1.5 s and come back
  (`ViewerMath.marqueeOffset`, tested), drawn with a float position and clipped to the row with OpenGL's scissor
  test (`Scissor`: `GL11` looked up by reflection like `GlReadback`; without it the line is cut off as before). The
  clock starts when the overview opens, so every line begins at its start. Off: cut off (Minecraft's `trim`).
  0.9.9 (client's screenshot: with the setting on, rows above and below the list box): in his game the list is not
  covered by Minecraft's dirt bars above and below (it shows the world) – another mod cuts it off with the scissor
  test itself, and `Scissor.end` switched the test off after the first moving line, so the rows after it were no
  longer cut off. Now `begin` reads whether the test is on and its rectangle (`glIsEnabled`, `glGetInteger(v)`
  `GL_SCISSOR_BOX`, LWJGL 2 and 3 forms), draws inside both rectangles, and `end` puts the old one back (switches
  the test off only if it was off). If it is on and cannot be read, the line does not move.
- The length in the notification after a recording (0.9.9, client: "unten rechts die Meldung, dass das Game
  aufgenommen wurde, zeigt irgendwie eine falsche Zeit an … wenn ich in den Recording Viewer reingehe, ist alles
  richtig"): it was the whole file – with the lead-in from the buffer before the game (the keyframe and up to its
  interval) – the overview and the viewer count from the view start. Now both use `ReplayInfo.usableViewStart`. His
  recordings of 15/16 Dec: popup 1:15 / 5:25 / 2:50 / 2:25 / 2:23 / 2:53, overview 1:03 / 5:16 / 2:21 / 2:05 / 2:03 /
  2:47 – 6 to 29 s longer, the most in a short game.
- The third line of a row (0.9.7, client: "Mach bitte aus dieser Beschreibung, z. B. ‚Game - Bed Fight (Unranked
  Match) - Freeze - vs PlayerF', dieses Game am Anfang raus … Wenn man eigene manuelle Aufnahmen mit F9 macht, soll es
  immer noch Manual recording heißen"): a detected game shows only what it was – mode, map, opponent; clips, manual
  recordings and older files without a type keep their word first, and a game without any details still says "Game".
- Opened from: config → Viewer → "View recordings", pause menu button/widget, "Overview" action of the
  "recording/clip saved" notifications. Opened on the next tick so the triggering screen can finish its click.
- Files are read on the IO thread (`LibraryIndex`, cached per file by size + last change), never on the
  client thread; rename/delete also run there, then the list refreshes.
- Rename = file rename in the same folder (Windows-safe: forbidden characters removed, reserved names like
  `CON` get a `_`, max 80 characters, never overwrites another file); the date is kept, so the order stays.
- **Rotation**: after every successfully saved recording the recordings folder keeps the newest N `.grw`
  files (setting "Recordings to keep", default 12) and deletes older ones without asking (confirmed by the
  client in 0.6.1). Never clips, never saves, never `.part` files, never the file open in the viewer. Deletions
  are logged.
- Metadata now also stores the singleplayer world name (`world`), shown as "Singleplayer: <world>".

## Back to the world/server after the replay

`Replays` remembers where a replay was opened from (`mc.currentServerEntry`, or folder + name of the
integrated server's world). When the replay ends (Esc → Disconnect, or it could not be opened), it goes back
(setting "Back to world/server afterwards", default on): a server is joined again with vanilla's
`ConnectScreen` (parent: server list); a singleplayer world is loaded with `mc.startGame(folder, name, null)`
only after the integrated server we left has finished saving (`hasStopped()`, at most 20 s wait – loading it
earlier could make the old save fail with "accessed from another location"). Switching from one replay to
another keeps the original place. In the vanilla pause menu the "Disconnect" button says "Leave replay and go
back" while a replay is open. If the user goes somewhere else in the meantime, the return is cancelled.

## Game detection (M6, spec 7, 9.6)

`detect.GameDetector` (Minecraft-independent, tested with the real chat of the client's recordings) is the state
machine `IDLE → IN_GAME → ENDING → IDLE`, one per connection, fed by `Detection` (Kotlin) with what the game decodes
anyway – purely passive, never a command, never a packet of our own:
- chat lines and titles/subtitles: `Mixin_ClientPlayNetworkHandler`, right after Minecraft moved the packet onto the
  client thread (`PacketUtils.ensureOnSameThread`, so it runs once, on the client thread); formatting removed, each
  line trimmed; a whole message is also offered for patterns over several lines; chat type 2 = action bar;
- world changes: Join Game, Respawn into another dimension (server switches behind a proxy);
- the sidebar (objective title + every line with team prefix/suffix), once a second and only if a rule or the debug
  log needs it;
- Hypixel: OneConfig's `HypixelLocationEvent` (Mod API location: server name, game type, lobby name, mode, map).
  The values are read inside the event (OneConfig's getters on an empty location would ask Hypixel again). Hypixel
  sends the location only to mods that subscribed to it: OneConfig 1.11.1 does not subscribe itself (checked in its
  classes), so GameRewind calls `HypixelModAPI.subscribeToEventPacket(ClientboundLocationPacket)` once at start-up –
  the Mod API then registers it itself when you join Hypixel (one register packet of Hypixel's official API, no
  requests, no loop, nothing on other servers). Spec 2.3 allows exactly this API for Hypixel; it is listed below as a
  decision to confirm.

Rules (spec 7.3): `config/gamerewind/rules.json` if the user made one, otherwise the shipped
`assets/gamerewind/rules.default.json` (also written to `config/gamerewind/rules.default.json` as an example at every
connection, so a copy always starts from the current version). **0.9.4: one file per server in
`config/gamerewind/servers/*.json`** (a server object like those in the shipped file, or `{"servers": […]}`) is added
in front of them (`RuleSet.merge`): the first server whose address matches counts, so yours win, and one with the
name of a shipped server replaces it. Client: "Bitte mach das über ein System, das es einfach ermöglicht, noch
weitere Server hinzuzufügen … dass diese Mod nicht nur für Hypixel und Mineman ist" – a new server is one file, the
shipped rules keep updating. Per server: `addressRegex`, `start` (0.9.4: optional `"set": {"mode": "Event"}` – fixed
details), `end`, `info` (named groups `mode`/`map`/`opponent`/`kit`/`team` become game details), `markers` (first
matching rule per line), **`result`** (0.9.4: `"result": "WIN" | "LOSS" | "DRAW"`; checked while the game runs and in
its end delay, the last matching line counts – Hypixel Bed Wars: "You will no longer respawn!" and then your team
mate wins), `endDelayS` (keep recording a moment after the end, e.g. the result screen), `ignoreGameTypes` (Hypixel).
The result goes into the metadata (`result`: win/loss/draw, and `opponent`), the overview shows it on the right of
the first line (green/red/yellow) and the opponent in the third, the popup starts with it. Sources:
`chat`, `chatMessage`, `title`, `subtitle`, `actionbar`, `sidebar`, `worldChange`, `hypixelGame`; `{player}` = own
name (quoted). Regexes are compiled once per connection; broken rules are skipped with a log line.
- **Minemen Club** (`eu.mineman.club` – the client's address – and `minemen.club`): first taken from the chat of
  4 recordings (M6, `devtools/ChatScan`), then checked against two weeks of his chat (M7, see below): queue message
  "<kit> / Ping Range / Searching for match...", start = one message "<header> / Map: … / Opponent(s): … / Ping: …"
  (header "Unranked Match", "<kit> Duel" or "Party Split"), countdown 5..1, "Match started!", end "Match Results
  (Click to view)" / title VICTORY!/DEFEAT!/DRAW! (+3 s), "<you> forfeited.", "Searching for match...", the lobby
  line "To play, right click your sword.". Markers: "Match started!", "Round started!", "<you> was … / fell …" =
  death, "… by <you>!" = kill, "… Bed was destroyed by …" and "<you> scored!" = objective, "<other> scored!".
- **Minemen Club, 0.9.4** (`devtools/DetectDebugLog` over his detection log of 15 days, 386 games):
  - Kit: right after "Match started!" every match that began sends "<kit> / <what to do>" ("Bed Fight / Break the
    other team's bed and eliminate them!") – 324 of 324: Bed Fight, Fireball Fight, Block Fight, Bridge, Boxing, Top
    Fight, Stick Fight, Classic, Archer. Info rule: a two-line message, a short capitalised name and a sentence ending
    in "!" or ")" – no other message of his log matched. Before, the kit came only from the queue message, which
    "Play again" does not send: 100 of his games showed only "Unranked Match". Label (`GameInfo.modeLabel`): kit with
    the kind of match in brackets ("Bed Fight (Unranked Match)", "Archer (Ranked Match)", "Sumo (Event)"), or the
    header alone if it names the kit ("Bed Fight Duel"). Now every Minemen game has its kit.
  - Result: every finished match has the title VICTORY! or DEFEAT! (also after "Play again", in the 3-s end delay);
    "<you> forfeited." is a loss. His log: 215 won, 105 lost, none without a result.
  - Events (his first, 14 Dec 12:47, a Sumo event – nothing was recorded, there was no rule): "<you> joined the
    event. (n/100)" starts a game (`set` mode "Event"); rounds "Round N: A vs. B" (yours = GAME_START marker, the
    other player = opponent), "X was eliminated by Y. (n/100)" (by you = kill); out: "Spectating Event / Event:
    Sumo" (→ kit) and "<you> was eliminated by …" (end, loss). Leaving the event or the event's end: back in the
    lobby, whose sidebar line "● Wins: …" (never seen during a match in his log) ends the game. How an event you win
    ends is not known yet.
  - Tournaments (0.9.5; his first, 15 Dec 22:15, No Debuff, lost in the 16th-finals – nothing was recorded): a
    tournament match begins with "Tournament Match", its map and opponent as lines of their own (not one message like
    "Unranked Match" – each line a chat message, 1 ms apart), then a box "Tournament / Mode / Round: 16th-Finals",
    then the usual countdown, kit message, "Match Results" and VICTORY!/DEFEAT!. Duel requests send "● Map: …" lines
    of their own too (27 of 28 such lines in his log), at any time, also during matches – so the new rule field
    `withinS` lets an info rule count only in the first seconds of a game, never for the next one (map, opponent,
    round: 2 s). Every match of a tournament is a recording of its own, labelled "No Debuff (Tournament Match,
    16th-Finals)" (`GameInfo.modeLabel`: the round in the brackets).
- **Hypixel results, 0.9.4** (his log, 22 games): VICTORY! = won; DEFEAT! (Duels), GAME OVER! (Bed Wars) and "You
  have been eliminated!" (your team is out – 5 games, never in a won one) = lost; 11 won, 8 lost, 3 left before the
  end (no result).
- **Hypixel**: start when the location is a game (a mode, no lobby name, not SkyBlock/Housing/Pit/Replay/SMP), end
  when the location changes (lobby, next game – "play again" ends one game and starts the next) or 3 s after the
  title VICTORY!/GAME OVER!, or on disconnect. The waiting lobby on the game server is part of the recording
  (spec: context).
- **Other servers**: setting "Other servers: record every world" (default off: nothing automatic). Never in
  singleplayer.

**Fixed in 0.6.1 – games that directly followed another were "0 seconds long"** (client: Hypixel recordings
showed a length in the overview but could not be watched). Found in his log and files (`devtools/SpanScan`):
when a game ends because the next one starts in the same tick (Minemen "Play again" comes ~1 s after "Match
Results", Hypixel "Play again" is a new location), the old recording is stopped and the new one started at once.
The metadata of the old file is written later on the recorder thread and read the view start from the session –
by then the new recording's start, i.e. the old file's end: nothing after the view start, "Replay started at
94 s" and no packet afterwards (3 of 6 examined Minemen files, all broken Hypixel ones). Now `Sessions.facts`
takes type, game, start time and start date when the recording is stopped; `GameRecordingTest` checks both files
have their game after their start. Files already written that way: `ReplayInfo.usableViewStart` treats a view
start that leaves less than 1 s as missing – such files open from their beginning (the game is all there, plus
up to 30 s before it).

Also from the detection log (0.6.1): details that arrive after the end (the next queue message "Bed Fight …
Searching for match" ~1 s after "Match Results") now belong to the next game, not the ending one; Hypixel Bed
Wars Duels ends with the title DEFEAT! (added next to VICTORY!/GAME OVER!). Detected correctly: 30 Minemen duels
incl. a forfeit during the countdown (a 4 s game) and 6 Hypixel games.

Camera at the start (0.6.1, client: "dass die Kamera dahin teleportiert wird, wo der Spieler 1 Sekunde nach dem
Start ist"): at the start of a game the server often teleports you from the spawn a moment later – too soon for
the camera to be taken along. A game recording places the camera at your recorded pose 1 s after the start (read
ahead in the file, waiting for the next segment if needed); other recordings and clips start at the view start
as before.

Settings: own tab "Game Recordings" (0.6.1, client: when there are more servers the Recordings tab gets full):
automatic recording, per server, other servers, popup and its duration, detection debug log.

Recordings: a detected game starts a recording like F9 (from the newest keyframe in RAM, so the file has a valid
start state) with type `game`; its timeline starts at the detected start (like clips, `ReplayPlayer.originUs`), for
Minemen with the countdown. Deviation from spec 7.1: no extra keyframe is forced at the game start – the file starts
at the newest keyframe (≤ 30 s earlier) anyway and the timeline hides that lead-in. A manual recording (F9) is never
touched (the game is then not recorded separately); F9 during a game recording stops it. A new game right after the
last one: stop + start in the same tick, two complete files (`GameRecordingTest`). Metadata: `type: "game"`, `mode`
(kit or readable Hypixel mode), `map`, `game: {server, details}` – the overview shows them. Rotation (newest 12)
as before.

Popup (spec 9.6): after the file is complete, a OneConfig notification "Game recorded – Fireball Fight · Map Tropic ·
vs PlayerA · 1:28" with "Watch replay" (primary; on a server it asks before leaving, like every replay) and "Later";
setting "Popup after a game (seconds)" (0–30 s, default 10; 0 = no popup – client's wish 0.8.0, it replaced the
separate on/off switch).

Markers: kills, deaths, beds and the game start go into the stream as MARKER records (client thread → main ring);
`TimelineMarkers` reads them in the background when a replay opens, the timeline shows them as thin coloured lines
(green kill, red death, orange objective, white game start), hovering one shows its time and chat line.

Debug log (spec 7.4, setting "Detection debug log", Advanced): every chat line, action bar, title, subtitle, new
sidebar line, world change, Hypixel location and every decision, with the time, in `logs/gamerewind-detect.log`
(collected on the client thread, written once a second by the IO thread; above 20 MB it is renamed to `.old.log`).

Cost: a few precompiled regexes per chat line/title (Minemen: 1 start, 5 end, 1 info, 7 marker rules) – far below
spec's 0.05 ms per tick; nothing per frame.

### M7: the Minemen rules against two weeks of chat

Data (spec M7 "with the client's logs"): his Minecraft logs of 27 Nov – 9 Dec (29 logs, every chat message, multi-line
messages joined back; chat of replays he watched left out – Minecraft logs a replay's chat as well), his detection
log of 0.6.0/0.6.1 and 12 of his recordings. `devtools/DetectLogs` replays every log through the shipped rules like the
game does; `DetectReal` does the same with the recordings.

What was found (650 matches):
- Headers: 615 "Unranked Match" (queue), 28 "Party Split" (party, Bed Fight/Bridge), 7 "Fireball Fight Duel"
  (/duel). No "Ranked Match" and no event match was played – event announcements exist in the lobby. The start rule
  takes any header followed by "Map:" and "Opponent(s):", so ranked and team matches ("Opponents:") are covered
  without being seen; the debug log will show it the first time. **Checked 0.8.0**: his first ranked match (10 Dec,
  Archer, header "Ranked Match / Map / Opponent / Rating: 1,408 (+408) / Ping") was started and ended correctly
  (Match Results, 24 s); the ranked queue message "Archer ✫Ranked / ELO Range / Ping Range / Searching for match..."
  gives the kit "Archer ✫Ranked" (`rankedMatches` test). No event/tournament took place.
- The start always comes as **one** chat message; since 0.6.1 both the whole message and a single line could match,
  so one message now starts at most one game (`aMessageThatMatchesTwiceStartsOneGame`).
- Ends: 643 "Match Results" (also when the opponent forfeits: "X forfeited." then "Match Results"), 6 "<you>
  forfeited." (no results are sent then), 1 disconnect. The end rules for "Searching for match..." and the lobby
  line catch the other ways out (seen in the detection log: queued again, back in the lobby).
- "Play again" starts the next match within ~1 s, inside the 3-s end delay. The end is now reported with its real
  cause ("Match Results") instead of "the next game started" (392 of 650 before).
- **60 of 650 matches never began**: "Match started!" never came – 56 times the opponent forfeited during the
  5-s countdown (e.g. one opponent 16 times in 2 minutes, another 11 times in 11 seconds), 4 times he left himself.
  All ended within 4 s of the header. Each became a game recording of a few seconds, pushed a real game out of the
  newest N and showed a popup (his log of 9 Dec 16:45–16:55: three such recordings, each with "Game recorded" and
  "Rotation: deleted old recording"). Now: if a server's rules have a GAME_START marker and a game ends without any
  marker (no start message, no kill, death, point …) within 15 s (`GameDetector.NEVER_BEGAN_WITHIN_MS`), the match
  never began – `gameCancelled`, the recording's `.part` file is deleted (`RecordingSession.cancelRecording`), no
  popup, no rotation. The 15 s and "any marker" keep recordings if Minemen ever changes its start message. Not on
  disconnect: closing the connection finishes the file before the detector hears of it (never seen during a
  countdown in two weeks).
- Result: 590 games – exactly the 590 matches with "Match started!" – each ended by its real cause (587 Match
  Results, 2 own forfeits, 1 disconnect); 60 never began; no game longer than 10 minutes (no missed end).
- Bridge (Party Split): "Round started!" and "<name> scored! / 1 - 0" per point – markers OBJECTIVE (you) / OTHER.
  Hypixel (from the detection log): "BED DESTRUCTION", "<you> was … / fell … / died" and "… by <you>." as markers.

### M9: Hypixel waiting rooms, games under 10 s

Client: "Bei Hypixel werden Games manchmal aufgenommen, wo ich dann aber leave … Sonst mach eine Regel, dass es erst
als Game-Recording gilt, wenn das Game länger als 10 Sekunden läuft." His log, 10 Dec 02:13:41: the Hypixel location
said "mini20CG, BEDWARS_EIGHT_ONE" as soon as he entered the waiting room ("+ (3/8) EnderLumi"); 5 s later he was
back in the lobby – a 5-s "game recording" with popup and rotation. The location cannot tell a waiting room from the
game (same server, same mode). His detection log: every real Hypixel game (4 Bed Wars Duels) begins with Hypixel's
header box – a chat line of "▬▬▬…" right after "The game starts in 1 second!" – which a waiting room never shows.
- Hypixel rules: that box is a GAME_START marker (`^▬{10,}$`; the box at the end of a game counts too, harmless),
  and `neverBeganWithinS: 300` (new rule field, default 15): a Hypixel game without any marker that ends within
  5 minutes was a waiting room – thrown away like Minemen's dodged matches. A longer one is kept in case Hypixel ever
  changes its box.
- Every server, every game, the client's rule (`GameDetector.SHORT_GAME_MS`): a game that ended within 10 s of its
  start is thrown away. 0.9.0 still kept short games with a marker; 0.9.1, client: "generell …, dass wenn es weniger
  als 10 Sekunden sind, es nicht aufgenommen wird". In his logs that drops 21 of 529 Minemen games (fights decided
  within a few seconds of the 5-s countdown).
- Checked with `DetectLogs` on his detection log: 4 Hypixel games kept (DEFEAT/VICTORY), 2 waiting rooms thrown away
  (02:13:41 after 5 s, 16:08:49 after "Play again" and 7 s); all 35 Minemen games of that log unchanged. The file of
  02:13 that is already on disk stays (delete it in the overview if you like).
- 0.9.7, client: "Beim Sumo-Gamemode könnte die 10-Sekunden-Regel zu Problemen führen … Stell die Minimalzeit für
  Games auf 9 Sekunden um und mach nochmal eine extra Regel für Sumo-Games, dass die auch bei kürzeren Zeiten
  aufgenommen werden." His detection log, 16 Dec 20:44–20:45: 7 Sumo games, a round decided 3–5 s after "Match
  started!" – 4 were thrown away, 9.9 / 8.2 / 9.0 / 8.2 s after the match header (5 s of it the countdown). Now
  `SHORT_GAME_MS` = 9 s, and a server's rules can name games that are kept at any length once they began (a marker,
  for Minemen "Match started!"): `"shortGames": ["\\bSumo\\b"]` (regexes on what the game was, `GameInfo.modeLabel`,
  case ignored; Minemen and Hypixel). A match the opponent left during the countdown is still thrown away (no
  "Match started!"). `DetectDebugLog` over his whole detection log: all 7 Sumo games of 16 Dec kept (before 3), the
  forfeit at 20:44:19 (2.5 s, before "Match started!") still thrown away; 468 games kept, 62 thrown away (live, with
  the rules of each day: 461 and 66).

## Video export (M8, spec 9.5, 11, 12.2)

**What the user does**: "Export" in the replay controls (top right, next to "View") or in the recordings overview
opens `ExportScreen`: type (video .mp4 / replay file .grw), part (whole recording or the part marked with the keys
I and O – brackets on the timeline), view (free camera where it is now, your view, any player – the view list opens
from the dialog and comes back), sound (0.8.1), "Minecraft HUD" (player views: hotbar, hearts … as Minecraft shows
them, or only the world like F1 – the button and its mouse-over text say that mod HUDs never go in; the label was
only "HUD" until 0.8.0 and the client took it for OneClient's HUDs), size (window, 720p, 1080p, 1440p), 30/60 fps,
quality (low/medium/high). A warning line appears if Minecraft's master volume is 0 (the video would be silent). The dialog starts with the
"Export" settings tab (which also has encoder, export folder and FFmpeg path); since 0.9.2 (client: "die
Einstellungen [sind] immer das, was standardmäßig ausgewählt wird, aber man kann sich trotzdem durchklicken") size,
fps, quality, sound and HUD are the dialog's own fields – clicking through them changes only this export, never the
settings (until 0.9.1 every click wrote the setting). The waiting clip videos keep using the settings. Below: the video's size and number of frames and the notes that concern the choices (master volume 0, no marks,
leaving the world). Until 0.9.2 also whether FFmpeg was found and which encoder works, or the three steps to get
it – since 0.9.3 all of that is on the second page after "Export", and only if something is not right (see below). From the overview a video opens the replay first (leaving a world, the button says so).

**How a video is made** (`mc.VideoExport`, offline with a fixed time step – spec 11):
- Preparing (background thread): `Ffmpeg.find` (setting, `gamerewind/ffmpeg` up to 4 folders deep – Windows' "Extract
  all" of the gyan.dev zip nests two folders –, PATH, winget/Chocolatey/Scoop/C:\ffmpeg), `ffmpeg -version`, then
  `Ffmpeg.choose`: encoders in the order of spec 11 (NVENC → AMF → QSV → VideoToolbox on Macs → libx264 →
  OpenH264 → MPEG-4), each only if FFmpeg lists it **and a 5-frame test encode with the real arguments and size
  works** – measured: FFmpeg 6.1 lists h264_nvenc on a machine without NVIDIA card and only fails when opening it
  ("Cannot load libcuda.so.1"); the error shown is FFmpeg's first specific line, not its general follow-ups.
- Start (client thread): the replay pauses and jumps to the start, the view is set, the render target is resized to the
  video size if it differs from the window (`MinecraftAccessor.onResolutionChanged` with the video size, Minecraft's
  size fields stay the window's), FFmpeg starts (`VideoEncoder`, raw BGRA from stdin, `vflip` because OpenGL rows
  are bottom-up, H.264 yuv420p, keyframe every 2 s, `+faststart`).
- Held during the export (and restored after): F1-HUD state (free camera: no HUD; player views: setting), no F3,
  perspective, no frame limit (fpsLimit 260) and no V-Sync, sounds silent (`Mixin_SoundManager` takes them before
  Minecraft plays them – see "Sound in the video"), no screens
  (`Mixin_Minecraft.openScreen`), the camera's input is a still `Input` (keys cannot move it), the mouse is never
  grabbed, all OneConfig HUDs and the replay controls hidden (`OtherHuds.hides`), the window size is held
  (`updateWindow` cancelled – a resize would change the video size; afterwards the real window size is applied).
- 0.9.4: **no hit boxes** (client: "dass im Export die Hitbox von Spielern angezeigt wird … Kannst du bitte die
  Hitbox im Export nicht anzeigen"): F3+B is off while exporting (`EntityRenderDispatcher.setRenderHitboxes`, put back
  after) and PolyHitbox's `renderHitboxes` is cancelled (`Mixin_PolyHitbox`, see "Slow motion").
- 0.9.4: **GUI size** (setting "GUI size in the video", `VideoGuiScale`, default Auto; client: "wird beim Export immer
  die GUI-Größe 1x benutzt … Standardmäßig soll da Auto ausgewählt sein, das bedeutet, dass es die gleiche GUI-Größe
  nimmt, die man in Minecraft eingestellt hat"). Measured in his exports: the 720p video had scale 3, the 1440p one 4
  (hotbar 546 and 728 px wide) – Minecraft picks the scale from the picture's height with his setting as the upper
  limit, so a 1440p video from a 1080p window got the window's 4× and its HUD looked a quarter smaller than in the
  game. Auto now keeps the share of the picture: window scale × video height / window height, rounded
  (`VideoExport.guiScaleFor`, tested); 1×–6× fixed. Set as `options.guiScale` during the export (Minecraft still
  lowers it if the picture is smaller than 320 × 240 GUI pixels), put back after; the log says which scale was used.
- 0.9.4: the held options are put back whenever they were changed (`stateSaved`) – before, an export that failed
  after changing them but before its first frame (FFmpeg not starting) left them changed.
- 0.9.4: **notifications clickable in the replay** without the chat (client: "um das anzuklicken muss man irgendwie
  immer in den Chat gehen … dass beim und nach dem Exportieren ich direkt auf diese Meldungen klicken kann"). OneConfig
  1.11's `NotificationsRenderer` looks for the notification under the pointer only when `Platform.screen().current()`
  is not null (`handleInput`: hover, `hitNow`: click), and learns the pointer only from `MouseInputEvent.Moved`, which
  its `LegacyInputEvents.postMouse` posts only with a screen open; the click itself (`consumeMouseButton`, from
  `Mouse.next`) runs without one. In a replay with the cursor free (no screen, Minecraft not holding the mouse, the
  viewer not hiding it – also during the export) `ToastMouse` posts the pointer every frame the way OneConfig does
  (Pylon's framebuffer/window ratio, y from the top) and `Mixin_NotificationsRenderer` (`@Pseudo`, `require = 0`)
  answers "a screen is open" there. A click on a notification is not also a click into the replay
  (`ViewerOverlay.mousePressed` asks `isPointerOverToast`). In a normal game nothing changes (the mouse turns the
  camera there).
- 0.9.7: **free camera from where it is** (client: "Wenn man mit Freecam exportiert, dann soll es die Position der
  Kamera nehmen, in der man aktuell ist. Gerade ist es so, dass es die Position nimmt, bei der die Kamera ganz am
  Anfang vom Recording sein würde. Und lass die auch beim Exportieren nicht mitteleportieren, wenn sich der Spieler
  wegbewegt"). Until 0.9.6 the export jumped to the part's start in the current view and switched to the free camera
  afterwards – from your view the camera then stood at your recorded eyes at the start; and in the free camera a jump
  and every far teleport of your recorded self brought it along (`CameraFollow`). Now the camera's place and turn
  are taken first (also out of a player view: that player's eyes), the free camera is switched on, following is off
  for the whole export (`ReplayPlayer.pinCamera`: no `CameraFollow.onTeleport`, no `afterJump`), and after the jump
  the camera is put back there (same dimension). Following is on again when the export ends, fails or is cancelled.
- 0.9.7: **invisible armor stands are not in the video** (client: "unsichtbare Armorstands nicht angezeigt … bei
  Minemen, wo am Anfang immer so Armorstands spawnen, um Daily Streak und Monthly Wins anzuzeigen. Die sind im Replay
  okay, aber beim Export müssen die weg sein"). The replay's camera is a spectator, and Minecraft draws invisible
  entities see-through (alpha 0.15) for spectators (`LivingEntityRenderer.renderModel`: `isInvisibleTo(camera)`).
  While exporting, `Mixin_Entity` answers `isInvisibleTo` with true for an invisible armor stand: its body is not
  drawn. Its floating name (the leaderboard text) is drawn by `ArmorStandRenderer.shouldRenderNameTag`
  (`isCustomNameVisible`), so it stays – every player saw it in the game. Invisible players are left as they were.
- Warm-up: frames are drawn with the replay paused (at least 1.5 s and 10 frames) until the vanilla chunk compiler is
  idle ("pC: 000, pU: 0, aB: 5" of `ChunkRenderDispatcher.getChunkDebugInfo`, no dirty chunks; at most 15 s). With
  another chunk renderer (the client has Polydium) that dispatcher is not used and the time alone counts.
- Every frame: `Mixin_TickTimer` replaces `TickTimer.advance` – frame `i` gets `floor(i·20/fps)` ticks in total and
  partial tick `(i·20 mod fps)/fps` (`FrameClock`, exact in integers, no drift over an hour – tested); the replay's
  clock steps exactly 50 ms per tick (`ReplayPlayer.setFixedStep`). If a loop drew no frame (a mod skipped
  `GameRenderer.render`), no ticks are given for it. At `GameRenderer.render` start Minecraft's size fields become
  the video size; right before the frame leaves the render target (`runGame`, `RenderTarget.unbindWrite`) it is read
  and the fields are the window's again – so the window shows the frame scaled, and OneConfig's notifications (drawn
  later on the window, `FramebufferRenderEvent`) are never in the video. While exporting, changed chunks in view are
  compiled at once (`Mixin_WorldRenderer.compileChunksUntil`: `rebuildSync` like Minecraft does for chunks next to
  you, uploads taken in completely) – no holes in the video; `require = 0` for other renderers.
- Readback (`GlReadback`): a ring of 3 pixel buffer objects with fences – frame N is copied on the graphics card and
  taken out 2 frames later, the game does not wait; LWJGL is called by reflection with the LWJGL 2 or 3 signature
  (Pylon). Before the first frame a self-test reads the frame both ways; any difference or missing function →
  direct `glReadPixels` (always works: the screenshot key does the same). 4 frame buffers to FFmpeg (bounded: the
  game waits if the encoder is slower). The log gets readback time per frame and the encoder queue every 10 %.
- Graphics card hint (0.9.1 as a notification during the export; since 0.9.3 on the second page before it, see
  below): if the export would run on the processor although OpenGL reports an NVIDIA, AMD or Intel card whose
  encoder failed FFmpeg's test, it says why and what helps (`export.GpuHint`): NVIDIA "driver too old for this FFmpeg" → update the
  driver; on GTX 7xx/9xx/10xx (no drivers after branch 580, Pascal and Maxwell were dropped with 590) → FFmpeg 7.1.1
  (button to its download page at gyan.dev's mirror and to the FFmpeg folder); FFmpeg without that encoder → the
  essentials build; AMD (amfrt64.dll) / Intel (MFX) → update the driver; else FFmpeg's message. Not if the user chose
  the processor himself. His case (log 10 Dec): GTX 1080, "Required: 13.1 Found: 13.0" → FFmpeg 7.1.1.
- **Second page (0.9.3)** – client: "Mach vielleicht doch einen Hinweis vor dem Exportieren … erst dann kommt ein
  zweites Fenster … falls gar kein FFmpeg erkannt wird … falls im FFmpeg-Ordner eine Zip-Datei gefunden wird … andere
  Fehlermeldungen in Bezug auf FFmpeg". The first page says nothing about FFmpeg any more; FFmpeg is checked in the
  background while the choices are made. "Export" asks `FfmpegAdvice` (Minecraft-independent, tested) and opens
  `ExportCheckScreen` only if it has something to say – problems that stop the export (no "Export anyway"): FFmpeg
  not found, plus a packed download in the FFmpeg folder (.zip: unpack it; .7z: Windows often cannot, take the zip;
  .tar.xz/.tar.gz: that is the source code), FFmpeg found but not starting (antivirus, half unpacked, "shared" build),
  no encoder working (minimal build), the export folder not writable; warnings ("Export anyway"): the graphics card
  not used (the hint above, with "the export still works, only slower"), several FFmpeg in the FFmpeg folder (the
  first by name is used – after unpacking 7.1.1 next to the old build the old one would win), less than 500 MB free or
  less than a generous size guess (10 Mbit/s at 1080p60 medium, scaled; his 1440p60 high export: 20 Mbit/s
  measured). Buttons: Export anyway, Check again, FFmpeg folder, Download page / "FFmpeg 7.1.1 laden", Back. A
  warning answered with "Export anyway" is not shown again until the game restarts (except the space). Still
  checking: the page waits and starts the export by itself when all is well. No notification during the export any
  more (only the log line).
- End: the replay stays paused at the end, everything is restored, FFmpeg finishes in the background (with sound:
  the picture goes to `<name>.part.mp4`, the mixed sound to `<name>.part.wav`, FFmpeg puts both into `<name>.mp4` –
  picture copied, sound AAC 192 kbit/s – and the part files are deleted; `ExportNames.unique` treats the part files as
  taken), then "Video saved" with "Play" and "Open folder". If only the sound fails, the video is saved without it
  and the notification says why. Cancel: "Cancel" on the progress notification or Esc twice within 3 s – the
  half file is deleted. Errors show FFmpeg's own message; the whole FFmpeg output goes to the log.

**Replay file** (spec 9.5 "sofort"): the whole file is copied; a marked part is written by `GrwTrim` – the compressed
segments from the last keyframe before the start to the one containing the end, metadata with `viewStartUs`,
`viewEndUs`, `clip` – the copy starts and ends at the marks (`ReplayPlayer` reads `viewEndUs`). Tested.

**Clips as video** (spec 12.2, setting "Also render clips as video", default off): a video cannot be made at once –
it needs the game world, which is busy while you play – so the clip is saved at once as a replay file and waits in
`gamerewind/render-queue.json`. In the main menu (vanilla's title screen, or a mod's own main menu – OneClient has
PolyPlus' – recognised by its class name, which is logged; 5 s without doing anything) a notification says how many clips are
waiting and offers "Not now"; 6 s later each clip is opened, filmed from your view (HUD per setting, size/fps/quality
of the Export tab) and closed again. Cancelling stops the queue for this session; FFmpeg missing stops it too; a clip
that failed is not tried again in the same session. Button "Render waiting clips now" (main menu only).

**Measured here** (container, 2 cores, FFmpeg 6.1.1): the Java → FFmpeg pipe moves 1080p frames at ≈130 fps (so
it is not the limit); libx264 veryfast on a moving noisy 1080p picture ≈37 fps, 1440p ≈21 fps on these 2 cores – a
desktop CPU with 8+ cores or the graphics card's encoder is several times faster. Real export speed (Minecraft's
drawing at the video size + readback) can only be measured on the client's PC: the log line "all N frames drawn in
… s (readback …, … ms/frame)" gives it.

**Sound in the video (0.8.1, client's wish – spec 11 had "no sound in version 1")**: "Nimm für die Sounds 1 zu 1
das, was man auch hören würde, während man im replay ist (auch aus der Perspektive von anderen, auch nach dem
neuen Soundsystem in M9)". So the export does not make sounds itself; it writes down what Minecraft's sound engine
plays:
- **0.9.0**: every sound is taken at `SoundManager.play(sound)` / `play(sound, delay)` (`Mixin_SoundManager` →
  `SoundCapture.offer`) and not played (the export runs at its own pace). 0.8.1 listened inside Minecraft's sound
  engine (`SoundEngine.play`) instead – the client's first videos had an empty sound track ("0 sounds" in his log):
  the mod **SoundFix** (installed in his OneClient) replaces that engine with its own (`SoundManagerMixin` sets
  `SoundManager.engine` to its `Engine`, source checked), so the engine's code never ran. `SoundManager.play` is
  what every engine sits behind.
- So the engine's choices are made the way vanilla's engine makes them (bytecode of `SoundEngine.play`): a random
  file of the sound's pool (`SoundPool.get()`, e.g. `minecraft:sounds/random/bow.ogg`), volume = clamp(sound ×
  file) × category slider × master slider, pitch = clamp(sound × file, 0.5, 2), fade distance 16 blocks ×
  max(1, volume) for linear attenuation, none for `NONE` (GUI sounds); unknown sounds, the missing-sound file,
  master 0 and volume 0 are skipped like vanilla skips them. A delayed sound starts `delay` ticks later. Minecraft's
  background music (`SoundCategory.MUSIC`) is left out (counted in the log). (The old `Mixin_SoundEngine.java`, empty
  since 0.9.0, is deleted since 0.9.2.)
- Time: the tick the sound was played in (`FrameClock.ticksBefore(frame) × 50 ms`) – the replay hands out packets per
  tick, so that is when the replay plays it too; 30 and 60 fps have at most one tick per frame.
- Ears: per drawn frame the listener as `SoundEngine.update` computes it (the camera entity `mc.player`, interpolated
  with the frame's partial tick, eye height, yaw/pitch) – in a player view that is the viewed player's head, so the
  sounds come from where you see them.
- Mixing (`export.AudioMix`, background thread): 48 kHz 16-bit stereo WAV, written in blocks of 1024 samples
  (memory independent of video length). Per sound: linear fade 1 − distance/range (paulscode's linear model),
  pan by the side of the listener (right vector = look × up, equal power; OpenAL's own panning is similar, not
  identical), pitch by resampling (linear interpolation), stereo files unpanned. Loud moments are soft-clipped above
  0.9 instead of cracking. Files are read through Minecraft's resource manager (resource packs count) and decoded by
  the same JOrbis decoder the game uses (`OggDecoder`), each file once.
- Sounds GameRewind adds itself (0.5.3 effects, the far-player sounds of M9) go through the same engine – they are in
  the video without extra work.
- Not reproduced: volume/position changes of moving sounds after they started (minecart, guardian – rare in PvP),
  repeating sounds loop only once, sounds already playing when the export started, SoundFix's own 3-D processing
  (HRTF): the video gets the plain left/right mix. Measured: `AudioMixTest` (timing,
  fade, left/right, pitch length, missing files, real Ogg Vorbis from FFmpeg → WAV → MP4 with AAC, checked with
  ffprobe).

Not in version 1 (spec): the camera "view changes as played" (only one view per video). Proposals below.

## Your own bow, food, sword block in the replay (0.8.1)

Client: "Der Bogen wird irgendwie nicht aufgezogen, schon im Replay". Cause, measured on 25 of his recordings
(`/tmp/bowscan`, not kept): other players' "using an item" flag (entity data byte 0, bit 0x10) is in the file 183
times – the server sends it for them. For yourself the server never sends it (your own game knows it) – 0 times.
The replay's camera copies this flag from the recorded player, so your own bow, eating, drinking and sword blocking
never showed. Fix: `SelfRecorder` writes your own entity data (all entries, with bit 0x10 set from
`isUsingItem()`) whenever the flag changes, as an ordinary Entity Data packet. Only new recordings have it –
recordings made before 0.8.1 cannot get it back (guessing it from arrow speed or food count was considered and left
out: too many wrong cases for a small gain).

Checked at the same time (other items): other players' bow, food, potions and sword block worked (flag recorded).
Fishing rod in a player view: the camera did not take over the viewed player's float, so the rod in hand stayed
"not cast" – `CameraViews` now copies `fishingBobber` too (and clears it when the view ends). Other held items
(blocks, tools, armor) were already right.

## Sounds of far players (M9)

Client (0.8.0 idea, accepted with "auch nach dem neuen Soundsystem in M9"). The server sends a sound only to
players within 16 blocks of it; the replay shows players much farther away. Measured with `devtools/FarSoundScan`
on 33 recordings (31 Minemen, 1 Hypixel, 1 clip), per action of another player, distance from you at that moment:

| Action | Server's sound in the file: near (< 14 blocks) | 14–18 blocks | far (≥ 18) |
|---|---|---|---|
| being hit (status 2) | 431 of 461 (the rest: killing blows – the server sent "die" instead) | 4 of 8 | 0 of 67 |
| block placed (block appears next to a player who swung with a block in hand) | 1 335 of 1 343 | 109 of 153 | 5 of 406 |
| bow shot (arrow appears) | – | – | 0 of 11 (ranked Archer) |
| eating/drinking | no data: nobody else ate in these recordings (bows 13×, sword blocks 177×) | | |

Timing: the hurt sound comes in the same millisecond as the hurt animation; the place sound 10–47 ms *before* the
block (the server sends changed blocks at the end of its tick). **Correction**: 0.8.0's note said being hit was
already heard at any distance – wrong: `LivingEntity.doEvent(2)` calls `PlayerEntity.playSound`, which is silent for
other players on the client (`WorldRenderer.playSound` is empty, checked in the bytecode); 0 of 67 far hits had a sound.

What the replay does (`replay.FarSounds`, `replay.SoundGaps`):
- **Minecraft's own sounds of other players**: `Mixin_PlayerEntity` → `ReplayPlayer.playerSound` sees every
  `PlayerEntity.playSound` – being hit, dying, eating, drinking, splashing into water – with Minecraft's own volume
  and pitch. Played if the recording does not have it.
- **Bow**: an arrow appears (Spawn Object type 60; data = shooter) → "random.bow" at the shooter, volume 1, pitch
  `1/(r·0.4+1.2) + f·0.5` with f = arrow speed / 3 (`ItemBow`).
- **Placed block**: air or liquid becomes a block, and a player who swung within 300 ms, within 5.5 blocks and
  **with a block in hand** (without that check half of the "placements" near you were blocks coming back after a
  refused break, Bridge) → the block's place sound, volume (v+1)/2, pitch × 0.8 (`ItemBlock`). Not if you swung
  there too (yours is recorded). No sound for fire and portals.
- **"Is it in the recording?"** – not guessed by distance (your position on the server differs a little from the
  recorded one; between 14 and 18 blocks it goes both ways): `SoundGaps` remembers the sounds just played from the
  file (2 s) and reads 150 ms ahead in the file; a recorded sound of the same name (any "game.player." sound for
  hurt/die – killing blows) within 2.5 blocks (1.5 for blocks, 3 for the bow) from 250 ms before to 150 ms after
  counts. With this rule on the same 33 recordings: far hits 67 of 67 made, near hits 0 of 461 (no doubles), far
  blocks 403 of 406, near blocks 15 of 1 343 (1 % possible doubles), far arrows 11 of 11.
- **Who hears them**: never in your own view – what you heard is the recording (plus your own sounds). In every
  other view the sound engine fades them like any sound: beyond 16 blocks of the camera they are silent, so they
  appear exactly where that player could be heard (their view, the free camera next to them, the view of someone
  near). Only while the replay plays (paused, Minecraft keeps ticking a player who is still "eating" and would
  repeat the sound), never while jumping. The log line "Replay closed" counts how many were made / already in the recording.
- **More since 0.9.3** (client: "es fehlen sehr viele Sounds, z. B. Abbauen, TNT platzieren, Angel … am besten alle,
  die technisch möglich sind"), each with Minecraft 1.8.9's sound, volume and pitch and the same "is it in the
  recording?" check:
  - **broken block**: a block becomes air with another player's cracks on it (2 s), or next to another player who
    swung within 300 ms (not within 6 blocks of you – yours is recorded) → its break sound, (v+1)/2, × 0.8. Measured
    on his Bridge recordings (`BreakDbg`): Minemen sends no World Event 2001, only the dig sound, within 16 blocks;
  - **fishing rod**: the hook appears (type 90, data = owner) → "random.bow" 0.5, `0.4/(r·0.4+0.8)` at the owner;
    the hook goes while the owner still holds the rod → the same (reeling in). Measured (`FarCensus`, 4 saved
    games): casts near 34 of 34 with the server's sound, far 0 of 6; the hook mostly goes because the player switched
    to the sword (rod combo) – Minecraft makes no sound then, and neither does the replay;
  - **thrown things** (snowball 61, egg 62, ender pearl 65, splash potion 73, bottle o' enchanting 75) → "random.bow"
    0.5 at the nearest player within 2.5 blocks of where it appeared;
  - **TNT** placed and lit at once (type 50 next to a player who swung) → TNT's place sound and the fuse
    "game.tnt.primed" 1.0. Measured: Minemen sends the place sound near you (7 of 7), the fuse never – vanilla servers
    do, so the replay makes it too;
  - **fire** lit with flint and steel ("fire.ignite") or a fire charge ("mob.ghast.fireball");
  - **arrow hitting a block**: Minecraft's own arrow plays "random.bowhit" on the client (`Mixin_Entity` →
    `ReplayPlayer.entitySound`, otherwise silent like players' sounds);
  - **picking up** (Collect Item): items and arrows "random.pop" 0.2, experience "random.orb" 0.1;
  - **burp** after eating up (food in use for ≥ 30 ticks, then not) "random.burp" 0.5;
  - **landing** after a fall of more than 3 blocks: "game.player.hurt.fall.small/big" and the block's step sound;
  - **chests**: the Block Event's number of players looking in goes 0 → more ("random.chestopen") / → 0
    ("random.chestclosed", 250 ms later, when the lid closes);
  - **footsteps** on servers that send them (Hypixel): far players' steps (`PlayerSounds` through `FarSounds`); on
    servers that send none (Minemen) `PlayerSounds` makes them as before.
  Not made: explosions (the server sends them up to 64 blocks – all 64 explosions in his games had their sound),
  fireballs being shot (Minemen sends no sound for that even near), mining hits of others in the free camera
  (Minecraft lets only the miner hear them – in the miner's view they are made, see 0.5.3).
- They go through Minecraft's sound system, so the video export has them too.
- Setting "Add sounds of far-away players" (Viewer tab, default on, 0.9.2): `Replays.onTickStart` hands it to
  `ReplayPlayer.setFarSounds` every tick like the follow range; off, `makesFarSounds()` is false and only the
  recording's sounds play. Its description explains the 16-block range for players who never heard of it.

## Idea checked (0.8.0, implemented in M9 – see above): make the sounds of the viewed player when they are too far from you

Client: "außerhalb der Soundreichweite vom Main-Spieler … dass dann die Sounds künstlich simuliert werden, nur
für die wichtigsten Sachen wie Blöcke platzieren, essen, Bogen, laufen, schlagen". Measured with
`devtools/RangeScan` on 22 Minemen recordings (incl. his ranked Archer match):
- The server sends a sound only to players within 16 blocks of it (measured: 1 093 sounds next to other players
  within 16 blocks of the recording player, 49 farther – those are louder sounds with a larger range). Other players
  stay visible up to 48+ blocks.
- 30 % of the time another player is visible but more than 16 blocks away (summed over all other players; the
  lobby before the match is included). Of their actions 19 % of the arm swings
  (568 of 3 039), 12 % of the block changes next to them (392 of 3 315) and 11 % of the "use item" starts (16 of
  144) happen there – without any sound in the file. In the ranked Archer match every bow shot of the opponent
  (11 arrows) was farther away: no sound at all.
- Already made today for every player at any distance: footsteps, falls, mining (0.5.3), and being hit (Minecraft
  plays the hurt sound itself from the hurt animation).
- Can be made reliably: placing a block (block change next to the player + arm swing → the block's place sound, the
  same rule as the break effects of 0.5.3), eating/drinking ("using" flag + food in hand → the eat sound every 4
  ticks, burp at the end), bow (flag + bow, then the arrow appears → bow sound). Double sounds are avoided by
  checking the file: only when no such sound was recorded near that place (read ahead, as for the player views).
Verdict: worthwhile and low-risk – it fills a real gap (a third of the time, every bow fight at range) with the
rules the viewer already has. About a day of work; proposed for M9. It applies to every camera, not only player
views (the free camera next to a far player has the same gap).

## Idea checked (0.6.1, not implemented): make every sound instead of recording it

Client: "Wie wäre es, wenn wir komplett auf die recordeten Sounds verzichten und einfach bei jeder Aktion selber
den Sound abspielen lassen?" Assessment:
- Works for the sounds that follow from visible actions: steps, falls, block placed/broken, being hit, bow
  shot, eating – about the everyday half.
- Lost: everything the server decides by itself – countdown and kill sounds of the server, menu clicks, level
  ups, note blocks, mob sounds, explosions' extra sounds, custom sounds of resource packs. They exist only as Sound
  Effect packets; a replay without them sounds emptier than the game did.
- Wrong sounds: actions have to be guessed from state changes, and many state changes are no actions – a map
  reset after a Bed Fight round (thousands of block updates), a rejected block placement that the server takes
  back, chunk data when jumping. Each would need a rule, each rule can be wrong.
- No gain in timing or size: sound packets arrive together with the state they belong to and are ~20 bytes.
- The real gap was who hears what: sounds that only one player's own game makes. That is what 0.5.3 solved
  (recorded for you, made for the others, played only in the right view).
Verdict: keep the recorded sounds and make only the missing ones (as now). Possible later if wanted: a setting
"Sounds: as recorded / filled in (default)".

## Open proposals (list of M9, spec 0.1 and 13 – for the client to decide)

All milestones M0–M9 are implemented. Not built, each with pros/cons (details in the M9 report):
1. **FFmpeg download by the mod** – + one click; − a ~113 MB program from a third party (gyan.dev) inside a game
   mod, checksums and updates, antivirus false alarms, the user has to trust it. Today: steps, download page and
   target folder in the dialog. Recommendation: no.
2. (done in 0.9.1: graphics card hint – since 0.9.3 before the export; slow motion – see those sections)
3. **"View changes as played"** in a video – remember which view was watched when and film the switches in one
   video. + a video like your own replay session; − a new recording of the viewer's actions, more UI. Later.
4. **Faster than 1× with real world ticks** (2× / 4× as several world ticks per game tick) – + the same precision as
   slow motion; − ticks the world outside Minecraft's tick. Only if fast playback looks wrong to him.
5. **Setting "Sounds: as recorded / filled in"** – switch off the made sounds (0.5.3 + M9). + choice; − one more
   setting. Partly done in 0.9.2 (asked by the client): a switch for the far players' sounds of M9; the 0.5.3 sounds
   (footsteps, falls, mining heard from the viewed player) stay as they are.
6. (done in 0.9.3: burp after eating, with the other far sounds)
7. **Your own bow/food in recordings before 0.8.1** – guessed from arrow speed / food count. − wrong guesses
   (cancelled draws, item swaps). Not recommended. (0.9.3: the client noticed it in his old ranked Archer game –
   explained that it is not in that file.)
8. **OBS-like video ring buffer** while playing (spec 12.2) – + a clip video at once; − permanent GPU/memory load,
   exactly what the packet design avoids. Not recommended.
9. **Won/lost for recordings made before 0.9.4** (0.9.4) – the file has the chat and titles, so the result rules
   could be run over it once in the background when the overview opens and the answer written into the metadata.
   + old games get their result and kit too; − rewrites files the user may be watching, costs a read of each file
   once. Worth it if the client wants his saved games labelled.
10. **Hypixel game names** (0.9.4) – Hypixel's chat header box names the game ("Bed Wars", "Bed Wars Duels"); a
   label like "Bed Wars (Doubles)" instead of "Bedwars Eight Two" needs one table per Hypixel mode. Small; on request.

Known limitations (to measure/improve):
- One tick back still applies the last keyframe and up to 30 s of packets – in place since 0.5.1 (only
  changed chunks are replaced), so no world reload any more; the time shows in the log line of every jump.
- Jumping back to before the first keyframe of a recording that started with the session (Join Game first,
  no keyframe there) still builds a new world.
- Faster than 1× the replay still only delivers the packets faster (Minecraft ticks at 20/s); slow motion is real
  since 0.9.1 (see "Slow motion").
- The chunk cache lives on the Java heap (measured 1–8 MB, shown in the performance overlay as "cache").
  If Hypixel lobbies show much more, chunks can be kept compressed.
- Video export with another chunk renderer (Polydium): chunks that change during the video are compiled at that
  renderer's pace – possible one-frame gaps when blocks change; to be checked on the client's PC.

## Pause menu integration

- `PauseMenus.kind()`: vanilla = `GameMenuScreen` that still has its own "Back to Game" button (id 4);
  any other `GameMenuScreen` or a screen class named "*pause*" = OneClient's menu. The detected class is logged
  once (`Pause screen … detected as …`) to verify on the user's setup.
- Vanilla: `Mixin_GameMenuScreen` adds three `ButtonWidget`s (ids 7101–7103) at `init` TAIL, handles them in
  `buttonClicked` HEAD (cancellable) and refreshes labels/enabled state in `tick`.
- OneClient: `ClipButtonHud`, `RecordButtonHud`, `LibraryButtonHud` (TextHud + `clickRegion(anyScreen = true)`),
  `shouldShow()` only in OneClient's pause menu; default positions (10,60)/(10,80)/(10,100).

## Translations

`ui/Lang` reads `assets/gamerewind/lang/<code>.json` itself (code from `options.language`, e.g. `de_de`),
falls back to `en_us`. Config options pass the same keys as OneConfig `nameKey`/`descriptionKey`/`categoryKey`.
A new language = one more JSON file with the same 309 keys.

## Performance report (M9, spec 10.1)

Measured with real data: offline here (2 cores, no GPU – the client's desktop is faster) with the real code on his
recordings, and in the game from the 5-minute log lines of his sessions 9–10 Dec (0.5.1–0.8.1: 51 lines while
recording, 20 with a replay open).

| Spec 10.1 target | Measured | Verdict |
|---|---|---|
| Netty thread ≤ ~1 µs per packet, never block, no allocation | `devtools/NettyBench`: the real `CaptureHandler` in a Netty pipeline, 369 837 real packets (31 Minemen + 1 Hypixel recording, 1 034 bytes on average, pooled direct buffers like the game): **0.45 µs per packet** GameRewind's own cost (pipeline alone 45–60 ns), **0 bytes allocated** per packet after warm-up. Never blocks: a full ring drops and counts – the client's logs: "dropped 0" in all 51 lines | met |
| Client thread ≤ 0.2 ms per tick (own player + detection) | his logs: own player **0.003–0.081 ms** per tick (highest in a Hypixel lobby with 437 entities); detection per chat line (`DetectLogs`, 42 133 lines of his chat): median **4 µs**, 99 % 34–57 µs – a few lines per second is < 0.01 ms per tick | met |
| Keyframe marker ≤ 1 ms, no spikes > 2 ms | there is no keyframe work on the client thread: the whole state is rebuilt from the packets on the recorder thread (deviation from spec 5.3.2, since M3) – 2–18 ms there per keyframe (Hypixel lobby, 615 entities: 4.0 MB raw in 13–18 ms). Spikes of the per-tick work: logged since 0.9.0 (99 % and longest per 5 minutes) – to be confirmed with his next session. Offline single detection outliers of 8–22 ms coincided with the measuring tool's own GC pauses and moved to other lines on every run | met for the marker; spikes: awaiting 0.9.0 log |
| Recorder thread < 2 % of one core | `LongSession` (45 simulated minutes, real recorder): Minemen 0.12–0.15 %, Hypixel lobby 0.21–0.31 %. In his logs only one-second samples (0 / 1.56 / 3.12 / 4.67 % – Windows counts thread time in 15.6-ms steps), so 0.9.0 logs the 5-minute average | met |
| GC: no measurable increase | Netty: 0 allocation; recorder thread 0.25 MB/s (Minemen) – 0.62 MB/s (Hypixel lobby) offline. His logs: while recording 14.1 collections and 120 ms of pauses per 5 minutes on average (0.04 % of the time), longest 36 ms; with a replay open (nothing recorded) 16.2 and 154 ms, longest 46 ms – recording adds nothing visible. A strict A/B (mod off) is the FPS/GC test in ANLEITUNG section 18 | met as far as measurable |
| RAM: buffer ≤ limit, rest < 50 MiB heap | buffer 0–2.3 MB in his logs (limit "Max. memory for the buffer", default 256 MiB, enforced by `SegmentRing`); heap of the recorder offline: +4.6 MB (Minemen) / +7.3 MB (Hypixel lobby), of which the chunk cache 0.6–8.3 MB; off-heap: the two rings 12 MiB + the buffer | met |
| Disk: only sequential appends of whole segments | by design: the IO thread appends sealed 5-s segments (`IoWorker`, `DiskSpool`), never per packet | met |
| GPU while playing: zero | GameRewind draws nothing while you play: the pause-menu buttons only in the pause menu, the performance overlay only when switched on; the GPU is used only to watch or export a replay | met |

Export speed on his PC (log 10 Dec 09:20, GTX 1080): 2560 × 1440, 60 fps, quality high: **44 frames/s** (0.74 × real
time), reading a frame back from the graphics card 13.7 ms. The encoder was x264 on the CPU: FFmpeg's test of
`h264_nvenc` said "Driver does not support the required nvenc API version. Required: 13.1 Found: 13.0" – his FFmpeg
(a git build of 7 Dec) is newer than his NVIDIA driver supports.

## Measurements

| Date | Data | Result |
|---|---|---|
| 2026-12-08 | Minemen Club, 112 s | 232 KB/s raw (chunk bulk 24 MB, tab list 1.8 MB) → 13 KB/s on disk (×17.7). Deflate 1: 0.34 ms CPU per s of gameplay; level 3: −4.5 % size at the same CPU; level 6: −12 % at 2× CPU (0.07 % of one core). Proposal: level 3 |
| 2026-12-08 | 2 singleplayer recordings (92 s / 225 s) | 41.6 / 17.4 KB/s raw → 1.9 / 0.9 KB/s on disk (×20). Deflate level 1: 0.06 ms CPU per second of gameplay; level 3 is 4 % smaller for +7 % CPU; level 6: 13 % smaller, 2× CPU. Default stays level 1 until real server (Hypixel) data is measured |
| 2026-12-08 | Keyframes, Minemen Club 112 s (offline, real data) | keyframe 1.5–1.8 MB raw / ~430 KB compressed during the game (98 chunks, 2 entities), 9.3 MB raw / 616 KB in the lobby (121 chunks, 62 entities); written in 1–11 ms on the recorder thread. File with 30 s keyframes 2.65 MB instead of 1.51 MB (+75 %); with 10 s keyframes 6.5 MB. Chunk cache 0.7–8.3 MB |
| 2026-12-08 | Keyframes, singleplayer (offline) | 625 chunks, 3.25 MB raw → ~105 KB compressed per keyframe (×31) |
| 2026-12-08 | Jump (offline, Minemen) | read + decompress + decode (Minecraft) + track 600–4000 packets from the keyframe to the target: 11–68 ms after warm-up |
| 2026-12-09 | Long session (offline, `tools/LongSession`) | the real Minemen recordings fed 45 simulated minutes through the real recorder (rings → segments → world state → keyframes every 30 s → RAM ring): recorder CPU 0.03–0.14 % of one core, allocations ~0.35 MB/s, Java memory after GC flat (42–52 MB incl. the test data), direct memory flat (~31 MB), no growth over time. Keyframes up to 13.7 MB raw in the lobby, written in ≤ 21 ms |
| 2026-12-09 | Lag report (log 00:47–02:01, lag ~01:20–01:55) | the log shows no error and no GameRewind warning; GameRewind's work could not be connected to the lag. `Health` now writes measurements into the log (see below) |
| 2026-12-09 | Teleport distances (4 Minemen recordings) | respawns 6–139 blocks, lobby ↔ match 170 000–1 250 000 blocks → default "Camera follows from" 256 |
| 2026-12-09 | Jumping in place (offline, all 6 real recordings, 180 jumps) | chunks identical to a world built from scratch after every jump; chunks kept per jump: singleplayer 92–93 %, Minemen 3–73 %; reading + applying keyframe + stream (without Minecraft) 2–48 ms |
| 2026-12-09 | Jumping in place in the game (client's log, 0.5.1, Minemen) | 2–45 ms per jump back, also to 0 % in place (121 chunks replaced, 29 ms); a new world (no keyframe yet) 84–94 ms |
| 2026-12-09 | Player views (`ViewScan`, 3 Minemen recordings) | own arm swings recorded (32–142), opponent's 26–143; opponent health in entity data only 0/1, real health as score of "Health-Below" (slot 2, under the name) |
| 2026-12-09 | Client's 0.6.0 session (latest.log, gamerewind-detect.log, `SpanScan` on 6 game recordings) | 30 Minemen duels and 6 Hypixel Bed Wars Duels detected; 22 Minemen games ended by "the next game started" (Play again ~1 s after Match Results); files of such games had view start = file end (0.6.0 bug); Hypixel end title DEFEAT!; OneConfig location events arrive (subscription works) |
| 2026-12-10 | M8: FFmpeg here (6.1.1, 2 cores) | `-encoders` lists h264_nvenc/qsv without the hardware, the test encode fails ("Cannot load libcuda.so.1", "Error creating a MFX session: -9"), h264_amf "Unknown encoder"; libx264 works. Java → FFmpeg pipe ≈130 fps at 1080p; libx264 veryfast on a noisy moving picture ≈37 fps at 1080p, ≈21 fps at 1440p (2 cores). An odd window size (321 × 181) gives an even video (320 × 180), right way up (tested) |
| 2026-12-10 | Sound range (`RangeScan`, 22 Minemen recordings) | sounds reach players within 16 blocks (1 093 near, 49 far); a visible other player is 16+ blocks away 30 % of the time (lobby before the match included); 19 % of their swings, 12 % of block changes, 11 % of item uses happen there without sound; ranked Archer: all 11 enemy arrows out of range |
| 2026-12-10 | M9: far players' sounds (`FarSoundScan`, 33 recordings) | see "Sounds of far players": hurt sound in the file near 93 % / far 0 of 67; placed blocks near 99 % / far 1 %; arrows far 0 of 11; with the replay's rule: far 100 % / 99 % / 100 % made, near 0 % / 1 % |
| 2026-12-10 | M9: Netty thread (`NettyBench`, 369 837 real packets) | 0.45 µs per packet GameRewind's own cost, 0 bytes allocated per packet after warm-up |
| 2026-12-10 | M9: detection cost (`DetectLogs`, 42 133 chat lines) | median 4 µs, 99 % 34–57 µs per chat line |
| 2026-12-10 | M9: long session, Hypixel lobby (`LongSession`, 15–30 simulated min) | recorder 0.21–0.31 % of one core, 0.62 MB/s allocations, heap +7.3 MB, 615 entities, keyframe 4.0 MB raw in 13–18 ms |
| 2026-12-10 | M9: client's export with sound (log 09:20, 0.8.1) | "sound track with 0 sounds": SoundFix replaces Minecraft's sound engine – fixed in 0.9.0 (taken at SoundManager.play); 44 fps at 1440p with x264 (NVENC: driver too old for that FFmpeg) |
| 2026-12-10 | Ranked on Minemen (client's log 10 Dec) | 1 ranked match (Archer, "Ranked Match / … / Rating: 1,408 (+408)") detected and ended by "Match Results"; 36 games of the 9 Dec evening sessions all ended by Match Results, 3 never began |
| 2026-12-10 | 0.9.3: head rotation of other players (`TurnScan`, `TurnSim`, his 4 saved games) | head-look steps never below 4 units (5.6°); gaps 90–110 ms while turning, longer while turning slowly; threshold-aware gliding: stop-and-go ticks 11/14/2/0 → 5/6/1/0, change of turning speed per frame −5…−10 %, flicks unchanged |
| 2026-12-10 | 0.9.3: sounds of actions (`SoundCensus`, `FarCensus`, `BreakDbg`, his 4 saved games) | sounds the servers send: dig.*, random.bow/bowhit/burp/pop/explode, game.player.hurt/die, fireworks, note.hat; no step.*, no game.tnt.primed, no World Event; hook casts near 34/34, far 0/6; arrows far 0/11; TNT place sound near 7/7, fuse 0; explosions all with sound up to 64 blocks |
| 2026-12-10 | 0.9.3: FPS with and without the recording buffer (client, Minemen lobby, F3) | no difference visible |
| 2026-12-15 | 0.9.4: his detection log of 15 days (`DetectDebugLog`, 97,784 lines) | 386 games (342 kept); Minemen: kit message after "Match started!" in 324 of 324 matches, VICTORY!/DEFEAT! in every finished one (215 won, 105 lost), the event detected (Sumo, lost in round 4); "● Wins:" in the sidebar only outside matches (122 × idle/ending, 0 × in a match); Hypixel: 11 won, 8 lost, 3 left before the end |
| 2026-12-15 | 0.9.4: doubled players (`ChunkTrace`, `EntityTrace`, recording of 10 Dec 16:38) | 1,314 chunk unloads, 2 with a player in them (61.42 s, 167.57 s – the opponent); opponent destroyed at 61.50 s, spawned again at 66.80 s; his log at that moment: four list entries of one player, then 224 "removed" lines |
| 2026-12-15 | 0.9.5: turning ahead (`LeadScan`, 47 recordings, 17,856 steps) | arm swings while the camera had already begun a turn the player had not: 316 → 41; time turned earlier than the last 100 ms: 342 s → 134 s; stop-and-go ticks 162 → 106; look packets carry steps of 1–3 units (≈ 30 %), head packets almost never |
| 2026-12-15 | 0.9.5: slow motion in a player view (`SlowSim`, his 5 recordings of 15 Dec) | Minemen: ≈ 70 % of player movement packets are entity teleports; camera jumps at 0.25×: 2,075 / 5,154 / 4,233 / 488 / 12 → 12 / 7 / 5 / 8 / 11; at 0.5×: 1,529 / 4,727 / 1,193 / 423 / 23 → 13 / 8 / 14 / 8 / 23 |
| 2026-12-15 | 0.9.5: detection log with his tournament (`DetectDebugLog`, 1 more day) | 379 games kept; the tournament match detected ("No Debuff (Tournament Match, 16th-Finals)", lost, vs plyb); no other game changed; all 30 games of 15 Dec in his 0.9.4 log had a result |
| 2026-12-16 | 0.9.6: first-person swing in slow motion (`SwingSim`, his 5 recordings of 15 Dec, 60 fps) | frames while swinging that were off by more than 2 % of a swing: 37.6 % at 0.25×, 51.3 % at 0.5× → 0; jumps back 4,701 / 1,567 → 0 (≈ 3 per swing at 0.25×) |
| 2026-12-16 | 0.9.6: another player's view against their head as Minecraft draws it (`HeadSync`, same 5 recordings) | best shift of the camera's yaw −50 ms in 4 of 5 games (−20 ms in one); mean difference 6.6° → 5.1° with the 50-ms delay (best shift then 0 ms in 4 of 5); pitch 8.2° → 5.8° |
| 2026-12-17 | 0.9.7: his detection log with the new minimum (9 s) and `shortGames` (`DetectDebugLog`) | Sumo games of 16 Dec kept: 7 of 7 (before 3); all games: 468 kept, 62 thrown away |
| 2026-12-17 | 0.9.7: the replay of 16 Dec 22:28 (his report of 17 Dec 11:25), recording and log | the opponent is not in the recording from 0 to 11.7 s of the timeline (another arena, then 44 blocks away – Minemen sends players only within its range), 23.3–24.4 s, 38.0–45.9 s and after 63.7 s; you are invisible 20.2–23.1 s (Minemen's respawn); no player was missing from Minecraft's lists (`VisibilityCheck` logged nothing else) |
| 2026-12-09 | M7: Minemen chat of two weeks (`DetectLogs`, 29 Minecraft logs + detection log; `DetectReal`, 12 recordings) | 650 matches (615 queue, 28 party, 7 /duel), countdown 5 s (580) or 6 s (10); 590 began ("Match started!"), 60 never began (opponent forfeited in the countdown 56, own forfeit 4; all ≤ 4 s); ends 643 "Match Results", 6 own forfeits, 1 disconnect; with the 0.7.0 rules: 590 games, each by its real cause, 60 thrown away, none > 10 min |
| 2026-12-09 | Minemen chat for the detection (`ChatScan`, `DetectReal`, 3 recordings, 4 duels) | start "Unranked Match" with map/opponent, kit from the queue message, "Match started!" 5 s later, end "Match Results" + VICTORY!/DEFEAT! title; kills/deaths/beds as chat lines; all 4 duels detected with their details |
| 2026-12-09 | Other players' movement (`MoveScan`, `MotionSim`, 3 Minemen recordings) | positions every 2 ticks (gaps ≤ 105 ms: 75–85 %), head yaw only on change; speed attribute without the sprint bonus (0 of 2–7 packets), sprint only as flag; Minecraft's gliding trails the file by 110–140 ms (0.13–0.63 blocks on average) |
| 2026-12-09 | Sounds/effects (`ViewScan`, `BreakScan`, `SoundScan`, 4 Minemen recordings) | hurt status 2 for both players (self 8–26, opponent 6–23 per recording); cracks only of the opponent (14–105, own cracks never – client-side only); **no World Event at all** (no 2001); dig sounds 66–115, at blocks placed by anyone and at blocks broken by the opponent (6 of 6), not at own breaks; no `step.*` sounds; particle 38 (block dust of landings) 3–19 |

## Performance diagnostics (`Health`)

Written to the normal log, nothing on screen:
- every 5 minutes in a world: Java memory used/max, garbage collections (count, total and longest pause),
  direct memory, freezes > 1 s, and GameRewind's numbers (recorder CPU, RAM buffer, cached chunks/entities and the
  chunk cache's size, client-thread cost per tick, dropped packets);
- M9: the client-thread cost is GameRewind's whole work per tick while a session runs (own player, game detection,
  chat lines in that tick), over all ticks of the 5 minutes: mean, 99 % (histogram, ≤ 25 % high) and the longest
  (`CostStats`) – until 0.8.1 it was the mean of the last second only. The recorder CPU is the average of the 5
  minutes from the thread's total CPU time (`RecorderMetrics.cpuNanosTotal`): Windows counts thread time in steps of
  15.6 ms, so the one-second value of 0.8.1 could only be 0 or 1.56 % or 3.12 % … (the client's logs show exactly
  these values);
- right away (at most every 30 s) when the game froze for more than a second while playing (window focused,
  no menu open), with how much of that time the garbage collector took.
A lag with no freezes in the log points to the server/connection; freezes mostly made of GC point to memory;
freezes without GC point to rendering or another mod. For details, OneClient ships spark
(`/sparkc profiler start` … `/sparkc profiler stop`).

## Blur compatibility

GUI blur mods blur the game behind every open Minecraft screen. Since 0.5.1 the replay controls are no screen
(`ViewerOverlay`), so **no blur mod can blur the replay behind them** – whatever mod it is. Only the replay's
own menus are screens (view list V, recorded inventory E) and the pause menu. For 1.8.9 there are two kinds
of blur mods (searched 2026-12-09: "Blur" by tterrag and the old GUI-blur "PolyBlur" for Forge, the Blur+ port
"LegacyGuiBlur" for Fabric/Ornithe – the one in the client's pack):
- Blur+ style: a list of screen classes the mod leaves alone. `BlurCompat.exclude` looks through the config
  classes of every loaded mod with "blur" in its id or name once, when the first replay opens, and adds the
  view list and the recorded inventory to every static list whose name says "exclusion" (in memory only), so
  the replay stays sharp behind them too. Logged per mod (`Blur compatibility: …`). Confirmed by the client:
  the blur in his pack came from LegacyGuiBlur.
- Original "Blur" style: a blur shader in Minecraft's own post-processing slot, faded out after a menu closes.
  While no screen is open in a replay, `BlurCompat.stopPostBlur` switches off any shader there whose name
  contains "blur" (not "motion"), so it does not linger.

## Licence

GPL-3.0-or-later (0.9.8: the README says so and has a short AI disclosure – the code and these documents were written
with Claude; Modrinth's content rules ask projects with substantial AI-written code to say so; the names of other
players that came from his chat logs are replaced by placeholders in tests and documents, and `.gitignore` keeps
recordings, videos and logs out). This allows reusing proven ReplayMod code (GPLv3) for the replay side (fake connection,
camera) where it saves effort; such code must be marked with its origin. ReplayMod's recording path is not
reused (it decodes every packet and submits one task per packet), the capture path here is written from
scratch for lower overhead. Flashback is All Rights Reserved: concepts only, no code.
