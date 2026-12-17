package dev.gamerewind.mc;

import dev.gamerewind.core.Log;
import dev.gamerewind.export.AudioMix;
import dev.gamerewind.export.Ffmpeg;
import dev.gamerewind.export.FrameClock;
import dev.gamerewind.export.VideoEncoder;
import dev.gamerewind.mixin.MinecraftAccessor;
import dev.gamerewind.replay.CameraViews;
import dev.gamerewind.replay.ReplayPlayer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.TickTimer;
import net.minecraft.client.entity.living.player.Input;
import net.minecraft.client.entity.living.player.KeyboardInput;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.render.Window;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Renders a part of the open replay into a video (spec 11, M8) – offline, with a fixed time step: every video frame
 * is drawn by Minecraft's normal game loop, but the loop's clock is ours ({@link FrameClock}), so frame {@code i}
 * always shows {@code i / fps} seconds of replay, however long it took to draw. The frame is read back right after
 * the world (and, in a player view, the HUD) is drawn – before the window shows it and before OneConfig draws its
 * notifications, so neither the progress notification nor the replay controls end up in the video.
 *
 * <p>Sound (0.8.1): the game plays its sounds as in the replay, but at volume 0; {@link SoundCapture} writes each
 * one down with the time of its tick, and per frame where the ears are. Afterwards they are mixed into a WAV file
 * ({@code AudioMix}) and put into the video by FFmpeg – the picture is copied, not encoded again.
 *
 * <p>What changes while it runs (and comes back afterwards): the replay's clock steps one tick per game tick,
 * GameRewind's controls and every OneConfig HUD are hidden, F1-HUD state as chosen, no F3 screen, sounds silent, no
 * frame limit and no V-Sync (it renders as fast as it can), the window size is fixed (a different video size is
 * drawn at that size and only shown scaled in the window), no screens open, keys and mouse do not move the camera.
 * Esc twice (or "Cancel" on the notification) cancels. Client thread only.
 */
public final class VideoExport {
    /** What to film. Times are positions on the replay timeline (µs from 0:00). */
    /**
     * What to film. {@code guiScale}: size of the HUD in the video (0 = auto: the same share of the picture as in
     * your game window, 0.9.4).
     */
    public record Request(long fromUs, long toUs, int width, int height, int fps, Ffmpeg.Quality quality, View view,
                          boolean hud, boolean sound, Path output, Ffmpeg.Encoder preferred, String ffmpegSetting,
                          Path gamerewindDir, int guiScale) {}

    /** The camera of the video: free camera (where it is), your view, or a player's view. */
    public record View(CameraViews.Kind kind, UUID uuid, String name) {}

    /** What happened, on the client thread. */
    public interface Listener {
        void started(VideoExport export);

        void progress(VideoExport export);

        /** All frames are drawn; FFmpeg finishes the file (and the sound is mixed and added). */
        void finishing(VideoExport export);

        /** {@code soundProblem}: why the video has no sound although it should (it is saved without), else null. */
        void finished(VideoExport export, VideoEncoder.Result result, String soundProblem);

        void failed(VideoExport export, String error, boolean noFfmpeg);

        void cancelled(VideoExport export);
    }

    private enum Phase { PREPARING, WARMUP, RUNNING, DONE }

    private static VideoExport current;

    /** Chunks are compiled at once while drawing (vanilla renderer) – see Mixin_WorldRenderer. */
    private static boolean chunkHookSeen;

    private static final long WARMUP_MIN_MS = 1_500;
    private static final int WARMUP_MIN_FRAMES = 10;
    private static final long WARMUP_MAX_MS = 15_000;
    private static final long ESC_AGAIN_MS = 3_000;

    private final Minecraft mc;
    private final ReplayPlayer replay;
    private final Request request;
    private final Listener listener;
    private Phase phase = Phase.PREPARING;
    private FrameClock clock;
    private VideoEncoder encoder;
    private GlReadback readback;
    private Ffmpeg.Encoder encoderUsed;
    /** Why the encoders before the one used were skipped (FFmpeg's errors) – for the graphics card hint (0.9.1). */
    private java.util.List<String> encoderSkipped = java.util.List.of();
    private String ffmpegVersion;
    private Path ffmpeg;
    /** With sound: the picture goes here first; the finished video (picture + sound) is {@code request.output()}. */
    private Path pictureFile;
    private int width, height;
    private int windowWidth, windowHeight;
    private boolean resized;
    private int frame;
    private int ticksIssuedFor = -1;
    private boolean worldDrawn;
    private long warmupSinceMs;
    private int warmupFrames;
    private int readyFrames;
    private long startNanos;
    private long captureNanos;
    private long lastEscMs;
    private int lastLoggedPercent = -1;

    // what is restored afterwards
    private boolean savedHideGui, savedDebug, savedVsync, savedHitboxes;
    /** The game's options were changed for the export (also when it fails before its first frame). */
    private boolean stateSaved;
    private int savedFpsLimit, savedPerspective, savedGuiScale;
    private int guiScale;
    private Object savedInputOwner;
    private Input savedInput;
    private final Input stillInput = new Input();
    private boolean hideGui;

    private VideoExport(Minecraft mc, ReplayPlayer replay, Request request, Listener listener) {
        this.mc = mc;
        this.replay = replay;
        this.request = request;
        this.listener = listener;
    }

    public static boolean running() {
        return current != null && current.phase != Phase.DONE;
    }

    public static VideoExport current() {
        return current;
    }

    public Request request() {
        return request;
    }

    /** 0…1 of the frames done. */
    public float progress() {
        return clock == null ? 0f : Math.min(1f, frame / (float) clock.frames());
    }

    public int frame() {
        return frame;
    }

    public int frames() {
        return clock == null ? 0 : clock.frames();
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    /**
     * Why the export runs on the processor although the PC's graphics card has an encoder, and what helps – or null
     * (0.9.1). Client thread (asks OpenGL which card it is).
     */
    public dev.gamerewind.export.GpuHint.Hint gpuHint() {
        return dev.gamerewind.export.GpuHint.of(Lwjgl.glString(0x1F00), Lwjgl.glString(0x1F01), encoderUsed,
            request.preferred() != null && !request.preferred().hardware, encoderSkipped);
    }

    public String encoderName() {
        return encoderUsed == null ? "?" : encoderUsed.ffmpegName;
    }

    public boolean hardwareEncoder() {
        return encoderUsed != null && encoderUsed.hardware;
    }

    public boolean preparing() {
        return phase == Phase.PREPARING || phase == Phase.WARMUP;
    }

    /** Seconds still to go, from the speed so far; -1 while unknown. */
    public long secondsLeft() {
        if (phase != Phase.RUNNING || frame < 10) return -1;
        double perFrame = (System.nanoTime() - startNanos) / (double) frame;
        return Math.round(perFrame * (clock.frames() - frame) / 1e9);
    }

    // ------------------------------------------------------------------ starting

    /**
     * Starts an export of the open replay. FFmpeg is looked for and the encoder is tested in the background (a few
     * seconds); then the replay jumps to the start and the frames are drawn.
     */
    public static VideoExport start(Minecraft mc, ReplayPlayer replay, Request request, Listener listener) {
        if (current != null && current.phase != Phase.DONE) throw new IllegalStateException("an export is running");
        VideoExport e = new VideoExport(mc, replay, request, listener);
        current = e;
        int[] size = e.videoSize();
        Thread t = new Thread(() -> e.prepareInBackground(size[0], size[1]), "GameRewind-Export-prepare");
        t.setDaemon(true);
        t.start();
        return e;
    }

    /** The video's size: the request's, or the window's (even numbers – H.264 needs them). */
    private int[] videoSize() {
        int w = request.width() > 0 ? request.width() : mc.width;
        int h = request.height() > 0 ? request.height() : mc.height;
        return new int[] {Math.max(2, w & ~1), Math.max(2, h & ~1)};
    }

    private void prepareInBackground(int w, int h) {
        Path ffmpeg = Ffmpeg.find(request.ffmpegSetting(), request.gamerewindDir());
        if (ffmpeg == null) {
            mc.executeTask(() -> fail("FFmpeg not found", true));
            return;
        }
        String version = Ffmpeg.version(ffmpeg);
        if (version == null) {
            mc.executeTask(() -> fail("FFmpeg does not start: " + ffmpeg, true));
            return;
        }
        Ffmpeg.Choice choice = Ffmpeg.choose(ffmpeg, request.preferred(), request.quality(), w, h, request.fps(), Log::info);
        mc.executeTask(() -> {
            if (current != this || phase != Phase.PREPARING) return; // cancelled meanwhile
            if (choice.encoder() == null) {
                fail("no video encoder works: " + String.join("; ", choice.skipped()), false);
                return;
            }
            ffmpegVersion = version;
            encoderUsed = choice.encoder();
            encoderSkipped = choice.skipped();
            this.ffmpeg = ffmpeg;
            begin(w, h);
        });
    }

    private void begin(int w, int h) {
        try {
            if (mc.world == null || replay != dev.gamerewind.Replays.INSTANCE.current()) {
                fail("the replay was closed", false);
                return;
            }
            width = w;
            height = h;
            windowWidth = mc.width;
            windowHeight = mc.height;
            long originUs = replay.originUs();
            long from = Math.max(0, request.fromUs());
            long to = Math.min(replay.durationUs(), request.toUs());
            if (to <= from) to = replay.durationUs();
            clock = new FrameClock(originUs + from, originUs + to, request.fps());

            if (mc.screen != null) mc.openScreen(null);
            if (mc.focused) mc.unlockMouse();
            saveAndSetGameState();
            mc.getSoundManager().stop(); // what plays now would go on at full volume
            SoundCapture.silence(true);

            replay.setPlaying(false);
            if (request.view().kind() == CameraViews.Kind.FREECAM) {
                // 0.9.7 (client: "Wenn man mit Freecam exportiert, dann soll es die Position der Kamera nehmen, in
                // der man aktuell ist … und lass die auch beim Exportieren nicht mit-teleportieren, wenn sich der
                // Spieler wegbewegt"): the camera where it is now (also out of a player view), and it stays there
                var camera = mc.player;
                double[] at = camera == null ? null : new double[] {camera.x, camera.y, camera.z};
                float yaw = camera == null ? 0 : camera.yaw, pitch = camera == null ? 0 : camera.pitch;
                int dimension = camera == null ? 0 : camera.dimension;
                replay.views().freecam("video export");
                replay.pinCamera(true);
                replay.seekTo(from);
                var now = mc.player;
                if (at != null && now != null && now.dimension == dimension) {
                    now.setPositionAndAngles(at[0], at[1], at[2], yaw, pitch);
                    now.headYaw = yaw;
                }
            } else {
                replay.seekTo(from);
                switch (request.view().kind()) {
                    case SELF -> replay.views().self("video export");
                    case PLAYER -> replay.views().player(request.view().uuid(), request.view().name(), "video export");
                    default -> { }
                }
            }
            if (w != windowWidth || h != windowHeight) {
                setRenderSize(w, h);
                resized = true;
            }
            pictureFile = request.sound() ? partFile(request.output(), ".part.mp4") : request.output();
            encoder = VideoEncoder.start(Ffmpeg.command(ffmpeg, encoderUsed, request.quality(), w, h, request.fps(),
                pictureFile), pictureFile, w, h, 4);
            phase = Phase.WARMUP;
            warmupSinceMs = System.currentTimeMillis();
            Log.info(String.format("Video export: %s, %d×%d, %d fps, %s, %s, %d frames (%s), view %s%s%s → %s",
                ffmpegVersion, w, h, request.fps(), request.quality(), encoderUsed.ffmpegName, clock.frames(),
                dev.gamerewind.replay.ViewerMath.clock(to - from), request.view().kind(),
                request.hud() ? " with HUD" : "", request.sound() ? " with sound" : "", request.output().getFileName()));
            listener.started(this);
        } catch (Throwable t) {
            Log.error("Video export could not start", t);
            fail(String.valueOf(t.getMessage() != null ? t.getMessage() : t), false);
        }
    }

    /** "Fight.mp4" → "Fight.part.mp4" next to it (ExportNames.unique keeps these names taken). */
    public static Path partFile(Path output, String suffix) {
        String name = output.getFileName().toString();
        int dot = name.lastIndexOf('.');
        return output.resolveSibling((dot > 0 ? name.substring(0, dot) : name) + suffix);
    }

    private void saveAndSetGameState() {
        var o = mc.options;
        savedHideGui = o.hideGui;
        savedDebug = o.debugEnabled;
        savedFpsLimit = o.fpsLimit;
        savedPerspective = o.perspective;
        savedVsync = o.vsync;
        savedGuiScale = o.guiScale;
        savedHitboxes = mc.getEntityRenderDispatcher().shouldRenderHitboxes();
        stateSaved = true;
        hideGui = !(request.hud() && request.view().kind() != CameraViews.Kind.FREECAM);
        int windowScale = new Window(mc).getScale(); // the window's size: the video size is set after this
        guiScale = guiScaleFor(request.guiScale(), windowScale, windowHeight, height);
        Log.info("Video export: GUI scale " + guiScale + " (window " + windowScale + "×, setting "
            + (request.guiScale() <= 0 ? "auto" : request.guiScale() + "×") + ")");
        o.fpsLimit = 260; // "unlimited": draw as fast as the graphics card can
        if (o.vsync) Lwjgl.setVSync(false);
        if (mc.player != null) {
            savedInputOwner = mc.player;
            savedInput = mc.player.input;
        }
        enforce();
    }

    /**
     * The GUI scale of the video (0.9.4, client: "wird beim Export immer die GUI-Größe 1x benutzt … Standardmäßig soll
     * da Auto ausgewählt sein, das bedeutet, dass es die gleiche GUI-Größe nimmt, die man in Minecraft eingestellt
     * hat"). Minecraft picks the scale from the picture's height, so a 1440p video from a 1080p window got a smaller
     * HUD than the game showed (his 1440p export: 4× like the window, a quarter smaller in the picture). Auto: the
     * same share of the picture as in the window – window scale × video height / window height, rounded. Minecraft
     * still lowers it if the picture is too small for it (at least 320 × 240 GUI pixels).
     */
    static int guiScaleFor(int setting, int windowScale, int windowHeight, int videoHeight) {
        if (setting > 0) return setting;
        if (windowHeight <= 0 || videoHeight <= 0) return Math.max(1, windowScale);
        return Math.max(1, (int) Math.round(windowScale * (double) videoHeight / windowHeight));
    }

    /** Start of every game loop while exporting: nothing the user presses changes the video. */
    private void enforce() {
        var o = mc.options;
        o.hideGui = hideGui;
        o.debugEnabled = false;
        o.guiScale = guiScale;
        // hit boxes (F3+B, and PolyHitbox – Mixin_PolyHitbox) are never in the video (client 0.9.4)
        if (mc.getEntityRenderDispatcher().shouldRenderHitboxes()) mc.getEntityRenderDispatcher().setRenderHitboxes(false);
        o.perspective = request.view().kind() == CameraViews.Kind.FREECAM ? savedPerspective : 0;
        if (mc.player != null && mc.player.input != stillInput) mc.player.input = stillInput;
        if (mc.screen != null) mc.openScreen(null);
    }

    /** Draws into the render target at {@code w × h}; Minecraft's own size fields keep the window's. */
    private void setRenderSize(int w, int h) {
        int keepW = mc.width, keepH = mc.height;
        mc.width = w;
        mc.height = h;
        ((MinecraftAccessor) mc).gamerewind$onResolutionChanged(); // render target + post shaders
        mc.width = keepW;
        mc.height = keepH;
    }

    // ------------------------------------------------------------------ the game loop (mixins)

    /** {@code TickTimer.advance}: our clock instead of the real one. True = Minecraft's own update is skipped. */
    public static boolean controlTimer(Minecraft mc, TickTimer timer) {
        VideoExport e = current;
        if (e == null || e.phase == Phase.DONE || e.phase == Phase.PREPARING) return false;
        if (timer != ((MinecraftAccessor) mc).gamerewind$timer()) return false;
        if (mc.world == null || e.replay != dev.gamerewind.Replays.INSTANCE.current()) {
            e.fail("the replay was closed", false);
            return false;
        }
        try {
            e.enforce();
        } catch (Throwable t) {
            Log.warn("Video export: could not hold the game state", t);
        }
        if (e.phase != Phase.RUNNING) return false; // warm-up: the replay is paused, ticks run as usual
        if (e.ticksIssuedFor != e.frame) {
            timer.ticksThisFrame = e.clock.ticksThisFrame(e.frame);
            timer.partialTick = e.clock.partialTick(e.frame);
            e.ticksIssuedFor = e.frame;
            // sounds of these ticks: at the time of the (last) tick – 30 and 60 fps have at most one tick per frame
            SoundCapture.frame(e.clock.ticksBefore(e.frame) * FrameClock.TICK_US);
        } else {
            timer.ticksThisFrame = 0; // the last loop drew no frame (another mod skipped it): time stands still
        }
        timer.tickDelta = FrameClock.TICKS_PER_SECOND / (float) e.clock.fps();
        return true;
    }

    /** Start of {@code GameRenderer.render}: draw at the video's size. */
    public static void beforeRender(Minecraft mc) {
        VideoExport e = current;
        if (e == null || (e.phase != Phase.WARMUP && e.phase != Phase.RUNNING)) return;
        e.worldDrawn = false;
        if (e.resized) {
            mc.width = e.width;
            mc.height = e.height;
        }
    }

    /** End of {@code GameRenderer.render}: this loop drew a frame. */
    public static void afterRender() {
        VideoExport e = current;
        if (e != null) e.worldDrawn = true;
    }

    /** In the game loop right after drawing, before the frame goes to the window: read it. */
    public static void onFrameDrawn(Minecraft mc) {
        VideoExport e = current;
        if (e == null || (e.phase != Phase.WARMUP && e.phase != Phase.RUNNING)) return;
        if (e.resized) {
            mc.width = e.windowWidth;
            mc.height = e.windowHeight;
        }
        if (!e.worldDrawn) return;
        e.worldDrawn = false;
        try {
            var target = mc.getRenderTarget();
            if (target != null) target.bindWrite(false); // read the frame we drew, whatever a mod bound last
            if (e.phase == Phase.WARMUP && !e.warmedUp()) return;
            e.capture();
        } catch (Throwable t) {
            Log.error("Video export failed at frame " + e.frame, t);
            String msg = e.encoder != null && e.encoder.failure() != null ? e.encoder.failure() : String.valueOf(t.getMessage());
            e.fail(msg, false);
        }
    }

    /** Is everything drawn (chunks compiled) and has the replay settled at the start? */
    private boolean warmedUp() {
        warmupFrames++;
        long since = System.currentTimeMillis() - warmupSinceMs;
        boolean idle = chunkDispatcherIdle();
        readyFrames = idle ? readyFrames + 1 : 0;
        boolean ready = since >= WARMUP_MIN_MS && warmupFrames >= WARMUP_MIN_FRAMES && readyFrames >= 2;
        if (!ready && since < WARMUP_MAX_MS) return false;
        if (!ready) Log.warn("Video export: chunks still compiling after " + WARMUP_MAX_MS / 1000 + " s, starting anyway");
        Log.info(String.format("Video export: ready after %d ms, %d frames", since, warmupFrames));
        readback = GlReadback.create(width, height);
        phase = Phase.RUNNING;
        frame = 0;
        ticksIssuedFor = 0; // this frame is frame 0: no ticks before it
        replay.setFixedStep(true);
        replay.setPlaying(true);
        if (request.sound()) SoundCapture.start();
        startNanos = System.nanoTime();
        return true;
    }

    /**
     * Vanilla chunk compiling has nothing left to do ("pC: 000, pU: 0, aB: 5" – pending compile tasks, uploads,
     * free buffers). With another renderer (e.g. Polydium) the vanilla dispatcher is not used: then the warm-up
     * time alone counts.
     */
    private boolean chunkDispatcherIdle() {
        try {
            var wr = mc.worldRenderer;
            if (wr == null || !chunkHookSeen) return true;
            String info = ((dev.gamerewind.mixin.WorldRendererAccessor) wr).gamerewind$dispatcher().getChunkDebugInfo();
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("pC: (\\d+), pU: (\\d+), aB: (\\d+)").matcher(info);
            if (!m.find()) return true;
            return Integer.parseInt(m.group(1)) == 0 && Integer.parseInt(m.group(2)) == 0 && Integer.parseInt(m.group(3)) >= 5
                && ((dev.gamerewind.mixin.WorldRendererAccessor) wr).gamerewind$dirtyChunks().isEmpty();
        } catch (Throwable t) {
            return true;
        }
    }

    private final GlReadback.Sink sink = new GlReadback.Sink() {
        @Override
        public ByteBuffer take() throws Exception {
            return encoder.takeBuffer();
        }

        @Override
        public void submit(ByteBuffer frame) throws Exception {
            encoder.submit(frame);
        }
    };

    private void capture() throws Exception {
        if (SoundCapture.capturing()) SoundCapture.ears(mc, frame * 1_000_000L / clock.fps(), clock.partialTick(frame));
        long t0 = System.nanoTime();
        readback.capture(sink);
        captureNanos += System.nanoTime() - t0;
        frame++;
        int percent = (int) (progress() * 100);
        if (percent / 10 != lastLoggedPercent / 10) {
            lastLoggedPercent = percent;
            Log.info(String.format("Video export: %d %% (%d/%d frames, %.1f fps, readback %.1f ms/frame, encoder queue %d)",
                percent, frame, clock.frames(), frame / ((System.nanoTime() - startNanos) / 1e9),
                captureNanos / 1e6 / frame, encoder.queued()));
        }
        listener.progress(this);
        if (frame >= clock.frames()) finish();
    }

    // ------------------------------------------------------------------ the end

    private void finish() throws Exception {
        readback.flush(sink);
        long seconds = (System.nanoTime() - startNanos) / 1_000_000_000L;
        Log.info(String.format("Video export: all %d frames drawn in %d s (readback %s, %.1f ms/frame); FFmpeg finishes the file",
            frame, seconds, readback.name(), captureNanos / 1e6 / Math.max(1, frame)));
        SoundCapture.Track track = request.sound() ? SoundCapture.stop() : null;
        restore();
        listener.finishing(this);
        VideoEncoder enc = encoder;
        long lengthUs = clock.videoUs();
        AudioMix.Decoder decoder = SoundCapture.decoder(mc);
        Thread t = new Thread(() -> {
            VideoEncoder.Result r = enc.finish(120_000);
            String soundProblem = null;
            if (r.ok() && track != null) {
                soundProblem = addSound(track, lengthUs, decoder);
                long size = r.fileBytes();
                try {
                    size = Files.size(request.output());
                } catch (IOException ignored) {
                    // reported below as 0 MB at worst
                }
                r = new VideoEncoder.Result(true, r.frames(), size, null, r.writeNanos());
            }
            VideoEncoder.Result result = r;
            String problem = soundProblem;
            mc.executeTask(() -> {
                if (result.ok()) {
                    Log.info(String.format("Video export: %s written (%.1f MB, %d frames)", request.output().getFileName(),
                        result.fileBytes() / 1e6, result.frames()));
                    listener.finished(this, result, problem);
                } else {
                    Log.warn("Video export: FFmpeg failed: " + result.error() + "\n" + enc.log());
                    listener.failed(this, result.error(), false);
                }
            });
        }, "GameRewind-Export-finish");
        t.setDaemon(true);
        t.start();
    }

    /**
     * Mixes the written-down sounds and puts them into the finished picture (background thread). Null if it worked;
     * otherwise why not – the video is then saved without sound (better than nothing).
     */
    private String addSound(SoundCapture.Track track, long lengthUs, AudioMix.Decoder decoder) {
        Path wav = partFile(request.output(), ".part.wav");
        String problem;
        try {
            long t0 = System.nanoTime();
            AudioMix.Result mix = AudioMix.write(track.played(), track.ears(), lengthUs, decoder, wav);
            SoundCapture.logSummary(track, mix);
            problem = Ffmpeg.muxAudio(ffmpeg, pictureFile, wav, request.output());
            if (problem == null) {
                Log.info(String.format("Video export: sound added in %d ms", (System.nanoTime() - t0) / 1_000_000));
            }
        } catch (Throwable t) {
            Log.warn("Video export: mixing the sound failed", t);
            problem = String.valueOf(t.getMessage() != null ? t.getMessage() : t);
        }
        try {
            Files.deleteIfExists(wav);
            if (problem == null) {
                Files.deleteIfExists(pictureFile);
            } else {
                Log.warn("Video export: saved without sound: " + problem);
                Files.move(pictureFile, request.output(), StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            Log.warn("Video export: tidying up the temporary files failed", e);
        }
        return problem;
    }

    /** Esc during the export: the second press within 3 s cancels. True = Esc is used up. */
    public static boolean escape(Consumer<String> hint) {
        VideoExport e = current;
        if (e == null || e.phase == Phase.DONE) return false;
        long now = System.currentTimeMillis();
        if (now - e.lastEscMs <= ESC_AGAIN_MS) e.cancel();
        else {
            e.lastEscMs = now;
            hint.accept("esc");
        }
        return true;
    }

    /** Stops the export and deletes the half-written video. */
    public void cancel() {
        if (phase == Phase.DONE) return;
        boolean wasPreparing = phase == Phase.PREPARING;
        if (!wasPreparing || stateSaved) restore();
        phase = Phase.DONE;
        current = null;
        VideoEncoder enc = encoder;
        if (enc != null) {
            Thread t = new Thread(enc::cancel, "GameRewind-Export-cancel");
            t.setDaemon(true);
            t.start();
        }
        Log.info("Video export cancelled at frame " + frame + (clock == null ? "" : " of " + clock.frames()));
        listener.cancelled(this);
    }

    private void fail(String error, boolean noFfmpeg) {
        if (phase == Phase.DONE) return;
        if (phase != Phase.PREPARING || stateSaved) restore(); // also if FFmpeg failed to start after the options changed
        phase = Phase.DONE;
        current = null;
        if (encoder != null) {
            VideoEncoder enc = encoder;
            Thread t = new Thread(enc::cancel, "GameRewind-Export-cancel");
            t.setDaemon(true);
            t.start();
        }
        Log.warn("Video export failed: " + error);
        listener.failed(this, error, noFfmpeg);
    }

    /** Everything as it was before the export (the replay stays paused where the video ended). */
    private void restore() {
        SoundCapture.cancel(); // sounds at normal volume again
        if (readback != null) {
            try {
                readback.close();
            } catch (Throwable t) {
                Log.warn("Video export: freeing the readback failed", t);
            }
            readback = null;
        }
        try {
            replay.setFixedStep(false);
            replay.setPlaying(false);
            replay.pinCamera(false);
        } catch (Throwable t) {
            Log.warn("Video export: could not pause the replay", t);
        }
        var o = mc.options;
        o.hideGui = savedHideGui;
        o.debugEnabled = savedDebug;
        o.fpsLimit = savedFpsLimit;
        o.perspective = savedPerspective;
        o.guiScale = savedGuiScale;
        mc.getEntityRenderDispatcher().setRenderHitboxes(savedHitboxes);
        if (savedVsync) Lwjgl.setVSync(true);
        if (mc.player != null && mc.player.input == stillInput) {
            mc.player.input = mc.player == savedInputOwner && savedInput != null ? savedInput : new KeyboardInput(o);
        }
        if (resized) {
            int[] window = Lwjgl.windowSize();
            mc.width = window != null ? window[0] : windowWidth;
            mc.height = window != null ? window[1] : windowHeight;
            try {
                ((MinecraftAccessor) mc).gamerewind$onResolutionChanged();
            } catch (Throwable t) {
                Log.warn("Video export: could not size the window back", t);
            }
            resized = false;
        } else {
            int[] window = Lwjgl.windowSize(); // the window was resized during the export: follow it now
            if (window != null && (window[0] != mc.width || window[1] != mc.height)) {
                mc.width = window[0];
                mc.height = window[1];
                ((MinecraftAccessor) mc).gamerewind$onResolutionChanged();
            }
        }
        if (phase != Phase.DONE) phase = Phase.DONE;
        current = null;
    }

    // ------------------------------------------------------------------ other hooks

    /** No screens while exporting (they would end up in the video). */
    public static boolean blocksScreen(Screen screen) {
        return screen != null && running() && current.phase != Phase.PREPARING;
    }

    /** OneConfig HUDs and GameRewind's controls are not drawn while exporting. */
    public static boolean hidesHuds() {
        return running() && current.phase != Phase.PREPARING;
    }

    /** The window size stays as it is while exporting (the video's size must not change). */
    public static boolean holdsWindowSize() {
        return running() && current.phase != Phase.PREPARING;
    }

    /** Vanilla chunk compiling: everything that changed is compiled at once (no holes in the video). */
    public static boolean compilesAllChunks() {
        chunkHookSeen = true;
        return running() && current.phase != Phase.PREPARING;
    }

    /** In a player view with HUD: the player's hotbar, hearts … are part of the video. */
    public static boolean showsPlayerHud() {
        return running() && current.request.hud() && current.request.view().kind() != CameraViews.Kind.FREECAM;
    }
}
