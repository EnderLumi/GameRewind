# GameRewind – Changelog

Version numbers are `0.<milestone>.<fix>`: the middle number is the development stage (milestone), the last one
counts the fixes after it. Newest version first.

Recordings stay readable in every newer version. Some features only work in recordings made with a version that
has them (marked "new recordings only").

## 0.9.10

- **Logo:** GameRewind has its own icon (a rewind arrow in #18759e on black) – in the mod list, on the OneConfig mod
  card and in the README. The master file is `branding/logo.svg`.

## 0.9.9

- **Fixed:** with "Long lines in the overview move" on, rows of the recordings overview could show above and below the
  list. The moving lines now keep the clipping another mod (or Minecraft) has set.
- **Fixed:** the "Game recorded" / "Recording saved" notification showed a longer time than the overview (it counted
  the lead-in before the game too). It now shows the same length as the overview.

## 0.9.8

- **Long lines in the recordings overview move:** a line that does not fit moves slowly to its end and back, so you
  can read all of it. New setting "Long lines in the overview move" (Viewer tab, on by default; off = cut off as
  before).
- README: table of all keys, AI disclosure. Real player names from chat logs replaced in tests and docs; `.gitignore`
  also keeps recordings, videos and logs out of the repository.

## 0.9.7

- **Free-camera videos start where your camera is** and stay there – the camera no longer jumps to where it was at
  the start of the recording, and it does not follow your player during the export.
- **No invisible armor stands in videos.** Servers use them for floating texts (e.g. the leaderboards on Minemen); in
  the replay they show see-through, in the video only their text is left, as in the game.
- **"Out of range" note:** in another player's view, a grey line at the bottom right says when that player is outside
  the recorded range (the server only sends players near you – the camera waits until they are back).
- **Short games:** games are kept from 9 seconds on (before: 10). **Sumo** games are kept however short they are,
  once the match has started (new rule field `shortGames`).
- **Recordings overview:** a game's line shows only what it was ("Bed Fight (Unranked Match) · Freeze · vs …"),
  without "Game" in front. Manual recordings and clips keep their word.
- **INSTALLATION.md** is much shorter and also explains installing without OneClient. **README** ready for GitHub.

## 0.9.6

- **No more shaking hand in slow motion** – in your view and in other players' views. The swing of the hand (and of
  the item in it) went forward in jumps and, at the end of every swing, swung once more within a moment. It now runs
  exactly like the player's swing in the world. (With OverflowAnimations, as in your mods, it was the same.)
- **Another player's view is one tick (1/20 s) later** and so in time with the game: the view turns when Minecraft
  shows that player's head turning, and their swing no longer comes after the view has already moved. Your own view
  is unchanged.

## 0.9.5

- **The view of another player no longer turns before the player does.** Since 0.9.3 the camera began small turns
  up to 0.6 s early (for example it looked up before the block was placed). Now the steps before and after a turn
  decide when it began.
- **Slow motion in another player's view is smooth** – the view, and with it the hand and the item in it, jumped
  forward and stopped several times a second (on Minemen Club in every tick).
- **Minemen Club tournaments are recorded:** every match of a tournament is a recording of its own, for example
  "No Debuff (Tournament Match, 16th-Finals)", with won/lost and the opponent.
- **Recordings overview:** the open tab is written in white, the others in grey (it was the other way round).
- For new servers: an info rule can count only in the first seconds of a game (`"withinS": 2`).

## 0.9.4

- **Won or lost:** the recordings overview shows on the right of each game whether you won (green), lost (red) or
  played a draw (yellow), and the opponent. The "Game recorded" popup says it too. New recordings only. On Minemen
  Club from the VICTORY!/DEFEAT! title and your forfeits; on Hypixel from VICTORY!, DEFEAT!, GAME OVER! and "You have
  been eliminated!". A game you left before the end has no result.
- **Adding servers is easy now:** a file per server in the folder `config/gamerewind/servers/` is added to the
  shipped rules (and replaces a shipped server of the same name). The rules can now also say how a server tells
  who won (`"result"`) and give fixed details to a game (`"set"`).
- **Minemen Club: the kit of every match** (Bed Fight, Fireball Fight, Block Fight, Bridge, Boxing, Top Fight, Stick
  Fight, Classic, Archer, …), also after "Play again" – until now most matches only said "Unranked Match". The
  overview shows "Bed Fight (Unranked Match)", "Archer (Ranked Match)", "Fireball Fight Duel" and so on.
- **Minemen Club events are recorded** (for example a Sumo event): from joining until you are out or back in the
  lobby. Your own rounds and kills are marked on the timeline.
- **Notifications can be clicked in the replay** without opening the chat – also during and after a video export
  ("Done", "Open folder").
- **New export setting "GUI size in the video"** (Auto by default): Auto makes the hotbar, hearts and crosshair as
  big in the picture as in your game window, also in a bigger video (a 1440p video from a 1080p window used to get a
  smaller HUD). Or choose 1× to 6×.
- **Hit boxes are never in the video** (PolyHitbox and F3+B).
- If a video export fails right at its start (FFmpeg does not start), your settings (HUD hidden, frame limit,
  V-Sync …) now come back too.
- **Slow motion:** PolyHitbox's hit boxes and the frame around the player under the mouse now move as smoothly as
  the players (they jumped back and forth).
- **The item in the hand no longer shakes** in your own view and other players' views (it shook a little all the
  time, more in slow motion).
- **Invisible or doubled players:** Minecraft 1.8 can lose a player when the server unloads the chunk they stand in
  (it happens around teleports and round resets). The replay now repairs this every tick instead of once a second,
  and removes the "ghost" copies Minecraft leaves in its player list.

## 0.9.3

- **The cursor hides with the controls:** when the replay controls hide themselves after a few seconds, the mouse
  cursor and the frame around the player under it go too. Moving the mouse brings everything back.
- **Smoother turning in other players' views:** the server sends a player's head rotation only in steps of 5.6°.
  Slow turns are now spread over the time between two steps instead of stopping and jumping.
- **Slow motion no longer makes players jitter** with mods that draw the entities themselves (they jumped ahead and
  back every game tick).
- **Third person (F5) in a player view:** legs, body and head now move like in the real game.
- **Many more sounds of far-away players:** breaking blocks, the fishing rod (cast and reel in), throwing snowballs,
  eggs, ender pearls and potions, placing TNT and its fuse, lighting fire, arrows hitting blocks, picking up items,
  the burp after eating, landing after a fall, chests opening and closing, and footsteps on servers that send them.
- **Export: a second page before the export, only if something is not right**, with every FFmpeg problem in one
  place: FFmpeg missing, still packed as a zip (or a .7z, or the source code), not starting, without a working
  encoder, not using the graphics card (the export still works, only slower), several FFmpeg copies, the export
  folder not writable, little disk space. The first page no longer shows FFmpeg messages, and there is no note
  during the export any more.

## 0.9.2

- **Export dialog:** video size, frame rate and quality can now be changed right in the export dialog. The dialog
  always starts with what is set in the settings (Export tab). Clicking through the choices changes only this one
  export, never the settings. The same now goes for the sound and Minecraft HUD buttons.
- **New setting "Add sounds of far-away players"** (Viewer tab, on by default). In a real game you only hear what
  happens within about 16 blocks of you, so the recording has no sounds from farther away. With this on, the replay
  adds the missing sounds of other players (being hit, bow shots, eating and drinking, placing blocks) when you watch
  from the free camera or another player's view. Off: you only hear what was really recorded.
- GameRewind now tells Fabric Loader that it needs Java 25, so a too old Java gives a clear message instead of a
  crash.
- Three old, empty source files removed.

## 0.9.1

- **Real slow motion:** at 0.25× and 0.5× the world itself runs slower (players, hits, arrows, particles, the item in
  the hand), smooth instead of jerky. The free camera and the controls keep their normal speed.
- **One tick back / forward** (`,` and `.`) now lands exactly on the game ticks of the recording.
- **Hint during a video export** when the graphics card is not used, with the reason and how to fix it (for example a
  too new FFmpeg for an older NVIDIA driver, with a link to FFmpeg 7.1.1). It appears only once the export runs, not
  in the dialog.
- **Every detected game shorter than 10 seconds is thrown away** (counted from the start of the recording).

## 0.9.0

- **Sounds of far-away players:** bow shots, hits, eating, drinking and placed blocks of players more than 16 blocks
  from you are added in the replay. They are only added where the recording has no such sound, so nothing plays
  twice. Your own view sounds exactly as you heard it.
- **Sound in videos now really works**, also with sound mods like SoundFix (in 0.8.1 the sound track stayed silent
  with SoundFix).
- **Hypixel waiting rooms** are no longer kept as a game recording when you leave before the game starts.
- Short "games" in which nothing happened are thrown away.
- More exact performance numbers in the log every 5 minutes.

## 0.8.1

- **Your own bow, food, drinks and sword blocking** are shown in your own view (new recordings only – the server
  never sends this for yourself, so GameRewind records it now).
- Other players' fishing rods look cast out while the line is out.
- **Videos have sound:** exactly what you hear in the replay, from the chosen view, with your volume sliders.
  Minecraft's background music is left out. New button "Sound: on/off" in the export dialog and a switch "Sound in
  the video" in the settings.
- Clearer "Minecraft HUD" button in the export dialog (mod HUDs never go into the video). A warning appears when your
  master volume is at 0 %.

## 0.8.0 – Video export (M8)

- **Export as MP4** through FFmpeg, from any view: free camera, your own view with HUD, or any other player.
  Uses the graphics card's video encoder if it really works on your PC, otherwise the processor (x264).
- The video is rendered frame by frame with a fixed time step, so it is smooth even on a slow PC.
- Mark a part with **I** and **O** and export only that part. Progress notification, cancel with Esc twice.
- Export a recording or a marked part as a replay file (.grw).
- "Export" button in the recordings overview.
- Optional: clips can get their video automatically later in the main menu.
- The popup after a game can be set to 0 seconds (= no popup).

## 0.7.0 – Minemen Club detection (M7)

- The Minemen rules were checked against two weeks of real chat (650 matches: queue, /duel, Party Split, Bridge
  rounds). Every match is found and ends for the right reason.
- Matches that never began (the opponent leaves during the countdown) are not kept, so they do not push real games
  out of your last 12 recordings.
- Bridge rounds and scores are marked on the timeline.

## 0.6.1

- Games played back to back ("Play again") are no longer 0 seconds long; older broken recordings open again.
- Other OneClient HUDs are hidden in replays again.
- A game recording starts with the camera where you are 1 second after the start, not at the spawn.
- New settings tab "Game Recordings".
- **"Save" button:** moves a recording to the new "Saves" tab, where it is never deleted automatically.
- Hypixel Bed Wars Duels: the DEFEAT! title ends the game.

## 0.6.0 – Automatic game recordings (M6)

- **Games on Hypixel and Minemen Club are recorded automatically**, one recording per game, without pressing
  anything. GameRewind only reads what the game shows anyway (chat, titles, Hypixel's official location info) and
  never sends anything to the server.
- Popup "Game recorded" with "Watch replay" after a game.
- Kills, deaths, destroyed beds and the game start are marked on the timeline.
- The overview shows the mode and map of a game.
- Your own rules for other servers (`rules.json`), and a detection debug log.

## 0.5.4

- Other players' views without delay: the replay already knows where they move next.
- Your chat, titles and sidebar are hidden in other players' views (setting), because they never saw them.
- View bobbing and FOV changes follow your own Minecraft and mod settings.
- Your own view is no longer one tick late.

## 0.5.3

- Players no longer turn invisible after jumping back.
- Your own sounds and your own block breaking are recorded (new recordings only).
- Footsteps, falls and mining of every player are heard from the viewed player's position.
- Player views feel like playing: view bobbing, hurt tilt, sprint FOV, block outline.
- Sneaking in a player view switches to the free camera.
- Clips show only the clip length on the timeline.

## 0.5.2

- Setting for how long the controls stay visible; the hotbar stays at the bottom (switch to move it up).
- Only one crosshair in player views; hearts of other players on Minemen; F5 works in player views.
- First-person sword swing; invisible players are logged and repaired; view switches are logged.

## 0.5.1

- **Jumping back keeps the world:** only the chunks that changed are rebuilt, no world reload (jumps take
  2–45 ms).
- The replay controls are part of the HUD instead of a screen, so no blur mod can blur the replay.

## 0.5.0 – Views (M5)

- **Your own view:** exactly your eyes, hand, hotbar, hearts, hunger, armor and XP; your inventory at any moment
  with E.
- **Other players' views:** click on a player or pick them from the view list (V). Their item in hand, hotbar slot 1,
  armor and hearts (if the server sent them).
- Free camera with F, your own view with P.

## 0.4.1

- The free camera follows far teleports (for example into a match), but not respawns nearby. Setting "Camera follows
  from (blocks)", default 256.
- ±5 seconds everywhere; new keys for one tick back/forward and faster/slower.
- The replay starts exactly from your eyes. Jumping to 0 % no longer closes the replay.
- No more blur behind the controls with the Blur mod.
- A "Health" line in the log every 5 minutes and a message when the game freezes.

## 0.4.0 – Viewer controls (M4)

- **Timeline** like on YouTube: click, drag, hover for the time.
- Play/pause, skip, replay speed 0.25× to 4×, camera speed button, number keys jump to 10–90 %.
- The mouse is free like in a video player; hold the right mouse button to look around.
- The controls hide themselves after a few seconds; F1 hides everything.
- Other OneClient HUDs are hidden in the replay (setting).
- Author and version are shown in the mod list.

## 0.3 – Jumping in time, recordings overview (M3, part of M6)

Early development build (the version was not shown in the game yet).

- **Keyframes:** every 30 seconds GameRewind saves the full game state in the background. Clips became small and the
  viewer can jump back.
- **Recordings overview** like the singleplayer world list: tabs for recordings and clips, watch, rename, delete,
  open the folder. The newest 12 recordings are kept, clips are never deleted.
- Leaving a replay takes you back to the world or server you came from.

## 0.2 – Replay viewer (M2)

Early development build.

- **Watch a recording** in the full game window with a free flying camera, play/pause and skip forward.
- **Clip hotkey F8** saves the last seconds as a clip.
- Buttons and widgets in the pause menu, compression setting, English and German texts.

## 0.1 – Recording (M0, M1)

Early development build.

- Settings page in OneConfig.
- **Recording:** GameRewind records the network packets of the game (not a video) with almost no cost: copied off the
  network thread, compressed in 5-second pieces on a low-priority thread. Start and stop by hand with F9.
- A recording that was cut off (crash, game closed) is repaired at the next start of the game.
- Performance overlay for testing.
