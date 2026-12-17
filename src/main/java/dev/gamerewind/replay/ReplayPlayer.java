package dev.gamerewind.replay;

import com.mojang.authlib.GameProfile;
import dev.gamerewind.core.Log;
import dev.gamerewind.format.RecordType;
import dev.gamerewind.keyframe.ChunkTouch;
import dev.gamerewind.keyframe.ResetPackets;
import dev.gamerewind.mc.SelfCamera;
import dev.gamerewind.mixin.ClientWorldAccessor;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPromise;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.util.ReferenceCountUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.living.player.ClientPlayerEntity;
import net.minecraft.client.gui.chat.ChatGui;
import net.minecraft.client.network.handler.ClientPlayNetworkHandler;
import net.minecraft.entity.Entity;
import net.minecraft.network.Connection;
import net.minecraft.network.NetworkProtocol;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.network.PacketFlow;
import net.minecraft.network.handler.PacketHandler;
import net.minecraft.network.packet.Packet;
import net.minecraft.entity.living.player.PlayerEntity;
import net.minecraft.network.packet.s2c.play.AddEntityS2CPacket;
import net.minecraft.network.packet.s2c.play.AddPlayerS2CPacket;
import net.minecraft.network.packet.s2c.play.BlockEventS2CPacket;
import net.minecraft.network.packet.s2c.play.EntityPickupS2CPacket;
import net.minecraft.network.packet.s2c.play.RemoveEntitiesS2CPacket;
import net.minecraft.network.packet.s2c.play.EntityAnimationS2CPacket;
import net.minecraft.network.packet.s2c.play.EntityDataS2CPacket;
import net.minecraft.scoreboard.Scoreboard;
import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.BlockState;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.network.packet.s2c.play.BlockMiningProgressS2CPacket;
import net.minecraft.network.packet.s2c.play.BlockUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.SoundEventS2CPacket;
import net.minecraft.network.packet.s2c.play.WorldEventS2CPacket;
import net.minecraft.util.math.BlockPos;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Plays a recording back inside the normal game (spec 8.1/8.2), the way ReplayMod does it: a fake
 * {@link Connection} on an {@link EmbeddedChannel} with a real {@link ClientPlayNetworkHandler}. Recorded
 * packets are decoded on the client thread and handed to that handler as if a server had sent them; anything
 * the client tries to send is dropped. The local player becomes the camera: it gets a fake entity id and
 * spectator mode (free flight, no collisions), while your recorded self is an ordinary player entity.
 *
 * <p>Keyframes (spec 5.3/8.2): during normal playback keyframes are skipped (their state is already there).
 * Jumping backwards (or far forwards) positions the stream at the newest keyframe before the target, applies it
 * and fast-forwards to the target without sounds and particles. If the keyframe belongs to the world the replay
 * is in, the world is kept ("in place"): entities, tab list, scoreboard, weather and HUD state are reset and only
 * the chunks that changed since the keyframe are replaced ({@link ChunkHistory}) – no loading, no full garbage
 * collection, the camera stays. Otherwise (other dimension) the world is unloaded and built from scratch.
 */
public final class ReplayPlayer {
    /** Drops everything the replay client tries to send to the (non-existing) server. */
    private static final class DropOutbound extends ChannelOutboundHandlerAdapter {
        @Override
        public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) {
            ReferenceCountUtil.release(msg);
            promise.setSuccess();
        }
    }

    /**
     * True while the world is rebuilt for a jump. Minecraft's loading screen and the screen changes of Join Game
     * ("Downloading terrain") and Player Position (closing it) are suppressed meanwhile (see mixins), so a jump
     * neither flashes the dirt background nor moves the mouse cursor (which would break dragging the timeline).
     */
    private static volatile boolean rebuilding;

    public static boolean isRebuilding() {
        return rebuilding;
    }

    /** Forward jumps longer than this load a keyframe instead of applying everything in between. */
    private static final long FORWARD_VIA_KEYFRAME_US = 60_000_000L;
    private static final int PLAYER_LIST_ITEM = 0x38;

    // applying a keyframe (rebuildFrom): first its Join Game decides whether the world can stay
    private static final int KF_NONE = 0;
    private static final int KF_DECIDE = 1;
    private static final int KF_IN_PLACE = 2;
    private static final int KF_FRESH = 3;
    private static final int SPAWN_PLAYER = 0x0C;

    private final Minecraft mc;
    private final Path file;
    private final ReplayStream stream;
    private final PlaybackCursor cursor;
    private final PlaybackCursor.PacketSink apply = this::applyPacket;
    private final PlaybackCursor.PacketSink selfCamera = this::applySelfCamera;
    private final long startUs;
    private final long endUs;
    private final long viewStartUs;

    // the fake connection; a new one after every jump backwards
    private EmbeddedChannel channel;
    private Connection connection;
    private ClientPlayNetworkHandler handler;

    // playback state of the current connection
    private boolean allowPositionPacket = true;
    private boolean joined;
    private int recordedSelfId = Integer.MIN_VALUE;
    private int dimension = Integer.MIN_VALUE;
    /** Spawn packets whose player is not in the tab list yet (vanilla 1.8.9 would crash on them). */
    private final List<AddPlayerS2CPacket> pendingSpawns = new ArrayList<>();
    /** Fast-forwarding: sounds/particles packets are skipped, the rest is applied as usual. */
    private boolean fastForward;
    /** Building the start state or jumping: teleports do not move the camera, the end of the jump decides. */
    private boolean seeking;
    /** Stream time of the first Join Game: nothing before it can be shown (jumps are limited to it). */
    private long firstJoinUs = Long.MIN_VALUE;
    /** Which world the replay client is in (dimension, level type, hardcore), see PlaybackFilter. */
    private String worldKey;
    /** When which chunk changed (jumping back in place). */
    private final ChunkHistory chunkHistory = new ChunkHistory();
    /** Entities that showed block cracks (removed again when jumping back in place). */
    private final Set<Integer> blockBreakers = new HashSet<>();
    private int keyframeMode = KF_NONE;
    private long keyframeUs;
    private boolean keyframeReplaceAll;
    private boolean lastSeekInPlace;

    /**
     * Your recorded self as the recording client saw it (SELF_CAMERA, exact, every tick) – independent of the
     * smoothed position of the entity, which lags behind right after a jump.
     */
    private final double[] self = new double[3];
    private float selfYaw;
    private float selfPitch;
    private boolean selfKnown;
    private final byte[] selfScratch = new byte[33];
    /** The last SELF_CAMERA records (time, x, y, z, yaw, pitch, flags) for the interpolated own view. */
    private static final int HISTORY = 8;
    private final long[] histTime = new long[HISTORY];
    private final double[][] histPos = new double[HISTORY][3];
    private final float[][] histRot = new float[HISTORY][2];
    private final int[] histFlags = new int[HISTORY];
    private int histCount;
    private int histNext;

    /** Your own HUD state (health, hunger, XP, hotbar, inventory) at the current moment. */
    private final RecordedSelfState selfState = new RecordedSelfState();
    /** Entities whose health the server sent (only then the hearts of another player are shown). */
    private final Set<Integer> healthKnown = new HashSet<>();
    private final CameraViews views;
    /** Keeps players drawable every tick (1.8 chunk-list bug, doubled/removed players) and logs why one is not. */
    private final VisibilityCheck visibility;
    /** Footsteps, fall and mining sounds that players' own games made (not in the recording). */
    private final PlayerSounds sounds;
    private final FarSounds farSounds;
    /** Kills, deaths, game start … on the timeline (read in the background). */
    private final TimelineMarkers markers;
    /** Where the server put players and will put them next (the view of another player without delay). */
    private final PlayerMotion motion = new PlayerMotion();
    /** The recording holds your own sounds/effects (OWN_EFFECT records, recordings from 0.5.3 on). */
    private final boolean ownEffectsRecorded;
    /** A clip or a detected game: the timeline starts at its start (the part before only builds the world). */
    private final boolean clip;
    /** A detected game (metadata type "game"). */
    private final boolean gameRecording;
    /** 0 on the timeline: the clip start, otherwise the start of the file. */
    private final long originUs;
    /** The server of this recording sends footsteps of other players (then they are in the recording). */
    private boolean serverSendsSteps;
    /** Where the server sent a block-break effect (World Event 2001) recently: someone else broke that block. */
    private final java.util.HashMap<BlockPos, Long> recentBreakEvents = new java.util.HashMap<>();
    /** Who the server last showed cracks on a block for, and when: {@code [player id, time µs]}. */
    private final java.util.HashMap<BlockPos, long[]> recentCracks = new java.util.HashMap<>();
    /** An OWN_EFFECT record is being applied (not a packet of the server). */
    private boolean applyingOwn;
    /** Setting "Camera follows from" (blocks), see {@link CameraFollow}. */
    private double followRange = CameraFollow.DEFAULT_RANGE;
    /** Setting "Sounds of far-away players" (0.9.2): off = only what the recording has. */
    private boolean farSoundsOn = true;

    /** Fly speed of the free camera; kept across jumps (a jump creates a new camera entity). */
    private float cameraFlySpeed = ViewerMath.NORMAL_FLY_SPEED;
    private Object cameraEntity;

    private long timeUs;
    private boolean started;
    private boolean playing = true;
    private boolean reachedEnd;
    private double speed = 1.0;
    private long lastNanos;
    private boolean fixedStep;
    // slow motion (0.9.1): below 1× the world ticks only every 1/speed game ticks
    private final WorldClock clock = new WorldClock();
    private long packets;
    private long errors;
    private int seeks;
    private long lastSeekMillis;
    private boolean closed;

    private ReplayPlayer(Minecraft mc, Path file, ReplayStream stream, long viewStartUs, long viewEndUs, boolean clip,
                         boolean gameRecording, boolean ownEffectsRecorded) {
        this.mc = mc;
        this.file = file;
        this.stream = stream;
        this.cursor = new PlaybackCursor(stream);
        this.cursor.setOwnEffects(this::applyOwnEffect);
        this.startUs = stream.firstUs();
        this.viewStartUs = dev.gamerewind.library.ReplayInfo.usableViewStart(viewStartUs, startUs, stream.lastUs());
        // a part exported as a replay file (M8) ends where the part ended, not at the end of its last segment
        this.endUs = viewEndUs > this.viewStartUs && viewEndUs < stream.lastUs() ? viewEndUs : stream.lastUs();
        this.gameRecording = gameRecording;
        this.clip = (clip || gameRecording) && this.viewStartUs != startUs;
        this.originUs = this.clip ? this.viewStartUs : startUs;
        this.ownEffectsRecorded = ownEffectsRecorded;
        this.timeUs = startUs;
        this.views = new CameraViews(mc, this);
        this.visibility = new VisibilityCheck(mc);
        this.sounds = new PlayerSounds(mc);
        this.farSounds = new FarSounds(mc);
        this.markers = TimelineMarkers.load(file);
        openConnection();
        this.lastNanos = System.nanoTime();
    }

    private void openConnection() {
        connection = new Connection(PacketFlow.CLIENTBOUND);
        channel = new EmbeddedChannel(new DropOutbound(), connection); // fires channelActive
        connection.setProtocol(NetworkProtocol.PLAY);
        GameProfile camera = new GameProfile(UUID.nameUUIDFromBytes("gamerewind-camera".getBytes()), "GameRewind");
        handler = new ClientPlayNetworkHandler(mc, null, connection, camera);
        connection.setListener(handler);
        allowPositionPacket = true;
        joined = false;
        dimension = Integer.MIN_VALUE;
        pendingSpawns.clear();
        selfState.clear(); // rebuilt from the keyframe
        healthKnown.clear();
        motion.clear();
        worldKey = null;
        chunkHistory.clear();
        blockBreakers.clear();
    }

    private static final Pattern VIEW_START = Pattern.compile("\"viewStartUs\"\\s*:\\s*(-?\\d+)");
    private static final Pattern VIEW_END = Pattern.compile("\"viewEndUs\"\\s*:\\s*(-?\\d+)");
    private static final Pattern CLIP = Pattern.compile("\"clip\"\\s*:\\s*true");
    /** A detected game (M6): like a clip, the timeline starts where the game started (countdown included). */
    private static final Pattern GAME = Pattern.compile("\"type\"\\s*:\\s*\"game\"");
    private static final Pattern OWN_EFFECTS = Pattern.compile("\"ownEffects\"\\s*:\\s*[1-9]");

    /**
     * Must be called on the client thread while no world is loaded. Playback starts where the recording was
     * started (metadata {@code viewStartUs}); everything before only rebuilds the world.
     */
    public static ReplayPlayer start(Minecraft mc, Path file) throws IOException {
        ReplayStream stream = ReplayStream.open(file);
        try {
            String meta = stream.metadataJson();
            Matcher m = VIEW_START.matcher(meta);
            long viewStart = m.find() ? Long.parseLong(m.group(1)) : Long.MIN_VALUE;
            Matcher e = VIEW_END.matcher(meta);
            long viewEnd = e.find() ? Long.parseLong(e.group(1)) : Long.MAX_VALUE;
            return new ReplayPlayer(mc, file, stream, viewStart, viewEnd, CLIP.matcher(meta).find(), GAME.matcher(meta).find(),
                OWN_EFFECTS.matcher(meta).find());
        } catch (RuntimeException e) {
            stream.close();
            throw e;
        }
    }

    public Path file() {
        return file;
    }

    /**
     * Client thread, at the start of every tick. Advances the replay clock and applies all records up to it.
     * Returns false once the replay was left (world closed) and the player should be discarded.
     */
    public boolean tick() {
        if (closed) return false;
        if (!started) {
            started = true;
            clearChat(); // the chat of the server you just left does not belong to the replay
            long t0 = System.nanoTime();
            seeking = true;
            try {
                applyUntil(viewStartUs, true); // world before the view start: build it quickly and silently
            } finally {
                seeking = false;
            }
            if (gameRecording) placeCameraAtSelfAt(viewStartUs + GAME_CAMERA_DELAY_US);
            else placeCameraAtSelf(); // the replay starts with your own view at that moment
            afterFastForward();
            timeUs = viewStartUs;
            lastNanos = System.nanoTime();
            Log.info(String.format("Replay started at %.1f s (%d packets, %.0f ms to build the start state)",
                (viewStartUs - startUs) / 1e6, packets, (System.nanoTime() - t0) / 1e6));
        } else if (joined && mc.world == null) {
            close(); // left via the pause menu
            return false;
        } else {
            long now = System.nanoTime();
            // slow motion (0.9.1): the world moves on by one tick every 1/speed game ticks and stands still in
            // between – other players, arrows, swings and particles run at that pace, drawn smoothly with their own
            // partial tick; the camera, keys and menus keep Minecraft's 20 ticks per second. Video export (M8):
            // exactly one tick of replay time per game tick, however long the frames take.
            timeUs = clock.tick(timeUs, playing, fixedStep, speed, now - lastNanos);
            lastNanos = now;
            if (timeUs >= endUs) {
                timeUs = endUs;
                if (playing) reachedEnd = true;
                playing = false;
            }
            applyUntil(timeUs, false);
        }
        if (!joined && cursor.atEnd()) {
            Log.warn("Replay contains no Join Game packet, cannot be played: " + file.getFileName());
            close();
            return false;
        }
        syncCameraSpeed();
        return true;
    }

    /**
     * The camera's fly speed: our value is applied to a new camera entity (after a world change). The mouse wheel
     * is Minecraft's own (a spectator changes its fly speed by 0.005 per notch); such a change is turned into one
     * step of the viewer's camera speeds (0.25× … 4×, the same as the − / + buttons).
     */
    private void syncCameraSpeed() {
        var camera = mc.player;
        if (camera == null) return;
        if (camera != cameraEntity) {
            cameraEntity = camera;
            camera.abilities.setFlySpeed(cameraFlySpeed);
        } else {
            float now = camera.abilities.getFlySpeed();
            if (now != cameraFlySpeed) {
                setCameraSpeed(ViewerMath.step(ViewerMath.CAMERA_SPEEDS, cameraSpeed(), now > cameraFlySpeed ? 1 : -1));
            }
        }
    }

    /** Camera speed as a multiple of Minecraft's normal spectator speed. */
    public double cameraSpeed() {
        return cameraFlySpeed / ViewerMath.NORMAL_FLY_SPEED;
    }

    public void setCameraSpeed(double multiple) {
        double m = Math.max(0.25, Math.min(4.0, multiple));
        cameraFlySpeed = (float) (m * ViewerMath.NORMAL_FLY_SPEED);
        if (mc.player != null) mc.player.abilities.setFlySpeed(cameraFlySpeed);
    }

    // ------------------------------------------------------------------ records

    private void applyUntil(long targetUs, boolean fast) {
        fastForward = fast;
        try {
            cursor.applyUntil(targetUs, apply, selfCamera);
        } finally {
            fastForward = false;
        }
    }

    /** SELF_CAMERA: {@code float yaw, float pitch, double x, y, z, u8 flags}, big-endian. */
    private void applySelfCamera(ByteBuffer buf, int index, int len) {
        if (len < selfScratch.length) return;
        buf.get(index, selfScratch, 0, selfScratch.length);
        ByteBuffer b = ByteBuffer.wrap(selfScratch);
        selfYaw = b.getFloat(0);
        selfPitch = b.getFloat(4);
        self[0] = b.getDouble(8);
        self[1] = b.getDouble(16);
        self[2] = b.getDouble(24);
        selfKnown = true;
        int i = histNext;
        histTime[i] = stream.timeUs();
        histPos[i][0] = self[0];
        histPos[i][1] = self[1];
        histPos[i][2] = self[2];
        histRot[i][0] = selfYaw;
        histRot[i][1] = selfPitch;
        histFlags[i] = b.get(32) & 0xFF;
        histNext = (i + 1) % HISTORY;
        if (histCount < HISTORY) histCount++;
    }

    /**
     * Your recorded pose at {@code timeUs}, interpolated between the SELF_CAMERA records around it: position into
     * {@code pos}, yaw/pitch into {@code rot}. Returns the flags (1 on ground, 2 sneaking, 4 sprinting, 8 flying since 0.5.4) of the
     * record before, or −1 if nothing is known yet.
     */
    int selfPoseAt(long timeUs, double[] pos, float[] rot) {
        if (histCount > 0 && !fastForward) {
            int newest = (histNext - 1 + HISTORY) % HISTORY;
            if (histTime[newest] <= timeUs && nextSelfCamera(timeUs)) { // the next record is still in the file
                double f = nextSelfUs > histTime[newest]
                    ? Math.min(1.0, (double) (timeUs - histTime[newest]) / (nextSelfUs - histTime[newest])) : 1.0;
                for (int a = 0; a < 3; a++) pos[a] = histPos[newest][a] + (nextSelfPos[a] - histPos[newest][a]) * f;
                rot[0] = (float) (histRot[newest][0] + (nextSelfRot[0] - histRot[newest][0]) * f);
                rot[1] = (float) (histRot[newest][1] + (nextSelfRot[1] - histRot[newest][1]) * f);
                return histFlags[newest];
            }
        }
        int before = -1, after = -1;
        for (int k = 0; k < histCount; k++) {
            int i = (histNext - 1 - k + HISTORY) % HISTORY; // newest first
            if (histTime[i] <= timeUs) {
                before = i;
                break;
            }
            after = i;
        }
        if (before < 0) {
            if (after < 0) return -1;
            before = after; // older than everything we keep: show the oldest
            after = -1;
        }
        double f = 0;
        if (after >= 0 && histTime[after] > histTime[before]) {
            f = (double) (timeUs - histTime[before]) / (histTime[after] - histTime[before]);
        }
        int b2 = after >= 0 ? after : before;
        for (int a = 0; a < 3; a++) pos[a] = histPos[before][a] + (histPos[b2][a] - histPos[before][a]) * f;
        rot[0] = (float) (histRot[before][0] + (histRot[b2][0] - histRot[before][0]) * f);
        rot[1] = (float) (histRot[before][1] + (histRot[b2][1] - histRot[before][1]) * f);
        return histFlags[before];
    }

    // the next SELF_CAMERA record after the playback position (look-ahead), see selfPoseAt
    private final double[] nextSelfPos = new double[3];
    private final float[] nextSelfRot = new float[2];
    private long nextSelfUs;
    private boolean nextSelfFound, nextSelfInKeyframe;
    private final ReplayStream.RecordVisitor nextSelfVisitor = (type, t, buf, index, length) -> {
        if (type == RecordType.KEYFRAME_BEGIN) nextSelfInKeyframe = true;
        else if (type == RecordType.KEYFRAME_END) nextSelfInKeyframe = false;
        else if (type == RecordType.SELF_CAMERA && !nextSelfInKeyframe && length >= SelfCamera.SIZE) {
            nextSelfRot[0] = buf.getFloat(index);
            nextSelfRot[1] = buf.getFloat(index + 4);
            nextSelfPos[0] = buf.getDouble(index + 8);
            nextSelfPos[1] = buf.getDouble(index + 16);
            nextSelfPos[2] = buf.getDouble(index + 24);
            nextSelfUs = t;
            nextSelfFound = true;
            return false;
        }
        return true;
    };

    /** Finds the SELF_CAMERA record that comes after {@code timeUs} (your view without a delay, 0.5.4). */
    private boolean nextSelfCamera(long timeUs) {
        nextSelfFound = false;
        nextSelfInKeyframe = false;
        stream.lookAhead(timeUs + 150_000L, nextSelfVisitor);
        return nextSelfFound;
    }

    private void clearSelfHistory() {
        histCount = 0;
        histNext = 0;
    }

    /**
     * A detected game (0.6.1, client: "die Kamera dahin, wo der Spieler 1 Sekunde nach dem Start ist"): at the
     * start of a game the server often teleports you from the spawn to your place a moment later – too soon for
     * the camera to be taken along. So the camera starts where you are one second into the game.
     */
    static final long GAME_CAMERA_DELAY_US = 1_000_000L;

    private final double[] aheadSelfPos = new double[3];
    private final float[] aheadSelfRot = new float[2];
    private boolean aheadSelfFound, aheadSelfInKeyframe;
    private final ReplayStream.RecordVisitor lastSelfVisitor = (type, t, buf, index, length) -> {
        if (type == RecordType.KEYFRAME_BEGIN) aheadSelfInKeyframe = true;
        else if (type == RecordType.KEYFRAME_END) aheadSelfInKeyframe = false;
        else if (type == RecordType.SELF_CAMERA && !aheadSelfInKeyframe && length >= SelfCamera.SIZE) {
            aheadSelfRot[0] = buf.getFloat(index);
            aheadSelfRot[1] = buf.getFloat(index + 4);
            aheadSelfPos[0] = buf.getDouble(index + 8);
            aheadSelfPos[1] = buf.getDouble(index + 16);
            aheadSelfPos[2] = buf.getDouble(index + 24);
            aheadSelfFound = true;
        }
        return true; // the last one up to the time counts
    };

    /** The camera where your recorded self is at {@code timeUs} (read ahead in the file), else where it is now. */
    private void placeCameraAtSelfAt(long timeUs) {
        var camera = mc.player;
        if (camera == null) return;
        aheadSelfFound = false;
        aheadSelfInKeyframe = false;
        stream.lookAhead(timeUs, lastSelfVisitor, true);
        if (!aheadSelfFound) {
            placeCameraAtSelf();
            return;
        }
        camera.setPositionAndAngles(aheadSelfPos[0], aheadSelfPos[1], aheadSelfPos[2], aheadSelfRot[0], aheadSelfRot[1]);
    }

    private void placeCameraAtSelf() {
        var camera = mc.player;
        if (camera == null || !selfKnown) return;
        camera.setPositionAndAngles(self[0], self[1], self[2], selfYaw, selfPitch);
    }

    private void applyPacket(ByteBuffer buf, int index, int len) {
        int id = 0;
        int idLen = 0;
        for (int k = 0; k < 5 && k < len; k++) {
            byte b = buf.get(index + k);
            id |= (b & 0x7F) << (7 * k);
            idLen++;
            if ((b & 0x80) == 0) break;
        }
        if (keyframeMode == KF_DECIDE && id != PlaybackFilter.JOIN_GAME) startFreshWorld(); // damaged keyframe
        boolean ownState = RecordedSelfState.handles(id); // own HUD: never for the camera, kept for the views
        if (!ownState && PlaybackFilter.drop(id)) return;
        if (fastForward && PlaybackFilter.isEffectOnly(id)) return;
        if (id == PlaybackFilter.PLAYER_POSITION) {
            // the first one after joining/respawning places the camera and closes "Downloading terrain";
            // later ones teleport the recorded player – the camera goes along (see CameraFollow)
            if (!allowPositionPacket) {
                byte[] raw = new byte[len];
                buf.get(index, raw);
                followTeleport(ByteBuffer.wrap(raw), idLen); // packet fields are big-endian
                return;
            }
            allowPositionPacket = false;
        }
        byte[] bytes = new byte[len];
        buf.get(index, bytes);
        switch (id) {
            case PlaybackFilter.JOIN_GAME -> {
                if (firstJoinUs == Long.MIN_VALUE) firstJoinUs = stream.timeUs();
                String key = PlaybackFilter.joinWorldKey(bytes, idLen);
                if (keyframeMode == KF_DECIDE) {
                    if (joined && mc.world != null && key.equals(worldKey)) {
                        recordedSelfId = PlaybackFilter.readInt(bytes, idLen);
                        resetInPlace(bytes[idLen + 6] & 0xFF);
                        return; // the world stays: no new world, no new camera
                    }
                    startFreshWorld();
                }
                recordedSelfId = PlaybackFilter.patchJoinGame(bytes, idLen);
                dimension = bytes[idLen + 5]; // signed byte in Join Game
                worldKey = key;
                chunkHistory.clear(); // the client creates a new world
                allowPositionPacket = true;
                joined = true;
            }
            case PlaybackFilter.RESPAWN -> {
                int dim = PlaybackFilter.readInt(bytes, idLen);
                // Same dimension = the recorded player died and respawned. That must not reset the camera.
                // Different dimension = real world change (also how proxies switch servers): apply it.
                if (dim == dimension) return;
                dimension = dim;
                worldKey = PlaybackFilter.respawnWorldKey(bytes, idLen, PlaybackFilter.isHardcoreKey(worldKey));
                chunkHistory.clear();
                PlaybackFilter.patchRespawn(bytes, idLen);
                allowPositionPacket = true;
            }
            case PlaybackFilter.CHANGE_GAME_STATE -> {
                if (PlaybackFilter.isGameModeChange(bytes, idLen)) return;
            }
            case PlaybackFilter.EXPLOSION -> PlaybackFilter.patchExplosion(bytes);
            default -> { }
        }
        if (!joined) return; // nothing before Join Game can be applied
        if (keyframeMode == KF_IN_PLACE && ChunkTouch.mayTouch(id)) {
            bytes = chunkHistory.keyframePacket(bytes, this::unloadChunk); // only chunks that changed since
            if (bytes == null) return;
        }
        deliver(id, bytes, ownState);
    }

    /** Decodes a packet ({@code [VarInt id][fields]}) and hands it to the replay client. */
    private void deliver(int id, byte[] bytes, boolean ownState) {
        if (!ownState) motion.noteApplied(id, bytes, stream.timeUs());
        delivering = true;
        try {
            PacketByteBuf pb = new PacketByteBuf(Unpooled.wrappedBuffer(bytes));
            pb.readVarInt();
            Packet<?> packet = NetworkProtocol.PLAY.createPacket(PacketFlow.CLIENTBOUND, id);
            if (packet == null) return;
            packet.read(pb);
            if (ownState) {
                selfState.accept(packet);
                packets++;
                return;
            }
            chunkHistory.track(bytes, trackUs());
            int breaker = ResetPackets.blockBreakerId(bytes);
            if (breaker != Integer.MIN_VALUE) blockBreakers.add(breaker);
            if (!applyingOwn) noteServerEffect(packet);
            else if (packet instanceof BlockMiningProgressS2CPacket own) { // particles while you mine, in your view
                sounds.miningProgress(own.getPlayerId(), own.getPos(), own.getProgress(), stream.timeUs(), true);
            }
            if (packet instanceof EntityDataS2CPacket data) noteHealth(data.getId(), data.getDataEntries());
            if (isSpawn(id)) purgeEntityWithId(readVarInt(bytes, 1)); // a new entity under an id still in use
            if (packet instanceof AddPlayerS2CPacket spawn) {
                noteHealth(spawn.getId(), spawn.getDataEntries());
                if (handler.getOnlinePlayer(spawn.getUuid()) == null) {
                    pendingSpawns.add(spawn); // e.g. the own player, synthesized before the tab entry arrived
                    return;
                }
                spawnPlayer(spawn);
            } else if (packet instanceof BlockUpdateS2CPacket update && mc.world != null) {
                BlockState before = mc.world.getBlockState(update.getPos());
                handle(packet);
                if (!applyingOwn) {
                    blockGone(update.getPos(), before);
                    if (makesFarSounds()) farSounds.blockChanged(update.getPos(), before, recordedSelfId, eventUs(), ahead);
                }
            } else if (packet instanceof AddEntityS2CPacket spawn) {
                handle(packet);
                farSounds.objectSpawned(spawn, recordedSelfId, makesFarSounds(), eventUs(), ahead);
            } else if (packet instanceof RemoveEntitiesS2CPacket remove) {
                farSounds.removing(remove.getIds(), recordedSelfId, makesFarSounds(), eventUs(), ahead); // still there
                handle(packet);
            } else if (packet instanceof EntityPickupS2CPacket pickup) {
                if (makesFarSounds()) farSounds.pickedUp(pickup.getId(), pickup.getCollectorId(), recordedSelfId, eventUs(), ahead);
                handle(packet);
            } else if (packet instanceof BlockEventS2CPacket event) {
                handle(packet);
                farSounds.blockEvent(event, makesFarSounds(), eventUs(), ahead);
            } else {
                handle(packet);
            }
            packets++;
            if (id == PLAYER_LIST_ITEM && !pendingSpawns.isEmpty()) retryPendingSpawns();
        } catch (Throwable t) {
            if (errors++ < 5) Log.warn(String.format("Replay: packet 0x%02X could not be applied", id), t);
        } finally {
            delivering = false;
        }
    }

    /** True while a recorded packet is handed to the client (its effects happen at the packet's time). */
    private boolean delivering;

    /** Time of what happens now: the packet being applied, else the replay clock (Minecraft's own ticks). */
    private long eventUs() {
        return delivering ? stream.timeUs() : timeUs;
    }

    /**
     * An OWN_EFFECT record: something the recording player's own game made for itself (own sounds, block
     * breaking, cracks). Sounds and particles are skipped while fast-forwarding; a step-like own sound (footsteps,
     * mining hits) is heard only where that player would have heard it ({@link SoundPerspective}).
     */
    private void applyOwnEffect(ByteBuffer buf, int index, int len) {
        if (!joined || len < 2 || closed) return;
        byte[] bytes = new byte[len];
        buf.get(index, bytes);
        int id = bytes[0];
        if (id < 0) return; // all own effects have 1-byte ids
        if (fastForward && id != Proto25.BLOCK_BREAK_ANIMATION) return; // cracks are state, sounds are not
        if (id == Proto25.SOUND) {
            String name = SoundPerspective.soundName(bytes);
            boolean viewingSelf = views.kind() == CameraViews.Kind.SELF;
            if (name == null || !SoundPerspective.ownSoundAudible(name, viewingSelf, views.isFreecam(), serverSendsSteps)) {
                return;
            }
        }
        applyingOwn = true;
        try {
            deliver(id, bytes, false);
        } finally {
            applyingOwn = false;
        }
    }

    /** Packet ids used for own effects and sounds (protocol 47). */
    private static final class Proto25 {
        static final int BLOCK_BREAK_ANIMATION = 0x25;
        static final int SOUND = 0x29;
    }

    /** What packets of the server tell about sounds that are (not) in the recording. */
    private void noteServerEffect(Packet<?> packet) {
        if (packet instanceof EntityAnimationS2CPacket swing && swing.getAction() == 0) {
            farSounds.swung(swing.getId(), stream.timeUs());
        } else if (packet instanceof SoundEventS2CPacket sound) {
            String name = sound.getSound();
            farSounds.recorded(stream.timeUs(), name, sound.getX(), sound.getY(), sound.getZ());
            if (!serverSendsSteps && name != null && name.startsWith("step.")) {
                serverSendsSteps = true;
                Log.info("Replay: this server sends footsteps – they are played from the recording");
            }
        } else if (packet instanceof WorldEventS2CPacket event && event.getEvent() == 2001) {
            if (recentBreakEvents.size() > 256) recentBreakEvents.clear();
            recentBreakEvents.put(event.getPos(), stream.timeUs());
        } else if (packet instanceof BlockMiningProgressS2CPacket progress && mc.world != null) {
            sounds.miningProgress(progress.getPlayerId(), progress.getPos(), progress.getProgress(), stream.timeUs(), false);
            farSounds.cracked(progress.getPlayerId(), progress.getPos(), progress.getProgress(), stream.timeUs());
            if (recentCracks.size() > 256) recentCracks.clear();
            recentCracks.put(progress.getPos(), new long[] {progress.getPlayerId(), stream.timeUs()});
        }
    }

    /**
     * A block of the server's world became air. Who broke it decides which effects the breaker's own game showed:
     * <ul>
     *   <li>the server sent the break effect (World Event 2001, vanilla servers): nothing to add;</li>
     *   <li>another player's cracks were on it (some servers, e.g. Minemen, send only the dig sound to the
     *       others): the break particles their game showed – in their view and in the free camera;</li>
     *   <li>otherwise, in recordings before 0.5.3: probably your own block ({@link #maybeOwnBlockBreak}).</li>
     * </ul>
     */
    private void blockGone(BlockPos pos, BlockState before) {
        if (fastForward || seeking || mc.world == null) return;
        if (before.getBlock().getMaterial() == Material.AIR) return;
        if (mc.world.getBlockState(pos).getBlock().getMaterial() != Material.AIR) return;
        long[] crack = recentCracks.get(pos);
        switch (BreakEffects.whoBroke(stream.timeUs(), recentBreakEvents.get(pos), crack == null ? null : crack[1])) {
            case SERVER_SENT -> { }
            case OTHER_PLAYER -> {
                Entity breaker = mc.world.getEntity((int) crack[0]);
                if (breaker != null && (views.isFreecam() || views.isViewed(breaker))) {
                    mc.particleManager.addBlockMiningParticles(pos, before);
                }
            }
            case UNKNOWN -> maybeOwnBlockBreak(pos, before);
        }
    }

    /**
     * Recordings before 0.5.3 do not have your own block breaking (the server sends the break effect only to the
     * others). A block that disappears within your reach without such an effect was broken by you: sound and
     * particles like in the game.
     */
    private void maybeOwnBlockBreak(BlockPos pos, BlockState before) {
        if (ownEffectsRecorded) return; // then your own breaking is in the recording
        PlayerEntity self = recordedSelf();
        if (self == null) return;
        double dx = self.x - (pos.getX() + 0.5), dy = self.y + 1.62 - (pos.getY() + 0.5), dz = self.z - (pos.getZ() + 0.5);
        if (dx * dx + dy * dy + dz * dz > 36) return; // farther than you can reach
        mc.world.doEvent(2001, pos, Block.serialize(before));
    }

    /** Should the client-side sounds of this entity be heard? Only your own in recordings before 0.5.3. */
    public boolean voices(Entity entity) {
        return !ownEffectsRecorded && !fastForward && !seeking && joined && entity != mc.player
            && entity.getNetworkId() == recordedSelfId;
    }

    /**
     * Minecraft plays a sound of a player in the replay ({@code PlayerEntity.playSound} – silent for other players in
     * a normal game). Your recorded self in recordings before 0.5.3: heard. Another player: heard if the recording
     * does not have it ({@link FarSounds}, M9).
     */
    public void playerSound(Entity entity, String name, float volume, float pitch) {
        if (name == null || name.isEmpty() || mc.world == null) return;
        if (voices(entity)) {
            mc.world.playSound(entity.x, entity.y, entity.z, name, volume, pitch, false);
        } else if (entity != mc.player && entity.getNetworkId() != recordedSelfId && makesFarSounds()) {
            farSounds.playerSound(entity, name, volume, pitch, eventUs(), ahead);
        }
    }

    /** Footsteps of other players on servers that send them, where the recording has none (0.9.3). */
    private final PlayerSounds.FarSteps stepSink = this::farStep;

    private void farStep(PlayerEntity e, String name, float volume, float pitch) {
        farSounds.step(e, name, volume, pitch, timeUs, ahead);
    }

    /**
     * Minecraft plays a sound of another entity in the replay ({@code Entity.playSound}, silent on the client):
     * an arrow hitting a block, when the recording does not have it (0.9.3).
     */
    public void entitySound(Entity entity, String name, float volume, float pitch) {
        if (name == null || mc.world == null || !makesFarSounds()) return;
        farSounds.entitySound(entity, name, volume, pitch, eventUs(), ahead);
    }

    /**
     * Far players' sounds: only while playing (paused, Minecraft keeps ticking a player who is still "eating" and
     * would repeat the sound), not while jumping, never in your own view (what you heard is the recording).
     */
    private boolean makesFarSounds() {
        return farSoundsOn && joined && !closed && playing && !fastForward && !seeking && views.kind() != CameraViews.Kind.SELF;
    }

    // the recording's sounds just ahead of the playback position, for FarSounds
    private final List<SoundGaps.Heard> aheadSounds = new ArrayList<>();
    private boolean aheadInKeyframe;
    private final ReplayStream.RecordVisitor aheadSoundVisitor = (type, t, buf, index, length) -> {
        if (type == RecordType.KEYFRAME_BEGIN) aheadInKeyframe = true;
        else if (type == RecordType.KEYFRAME_END) aheadInKeyframe = false;
        else if (type == RecordType.MC_PACKET && !aheadInKeyframe) {
            SoundGaps.Heard h = SoundGaps.parse(t, buf, index, length);
            if (h != null) aheadSounds.add(h);
        }
        return true;
    };
    private final FarSounds.Ahead ahead = this::soundsAhead;

    private List<SoundGaps.Heard> soundsAhead(long untilUs) {
        aheadSounds.clear();
        aheadInKeyframe = false;
        stream.lookAhead(untilUs, aheadSoundVisitor);
        return aheadSounds;
    }

    private static boolean isSpawn(int id) {
        return id == 0x0C || id == 0x0E || id == 0x0F || id == 0x10 || id == 0x11;
    }

    private static int readVarInt(byte[] b, int at) {
        int v = 0;
        for (int k = 0; k < 5 && at + k < b.length; k++) {
            int c = b[at + k] & 0xFF;
            v |= (c & 0x7F) << (7 * k);
            if ((c & 0x80) == 0) return v;
        }
        return v;
    }

    private void purgeEntityWithId(int id) {
        ClientWorld world = mc.world;
        if (world == null) return;
        Entity old = world.getEntity(id);
        if (old != null && old != mc.player) purgeEntity(world, old);
    }

    /**
     * Removes an entity from the client world completely and right now. Minecraft compares entities by their id
     * ({@code Entity.equals}): a removed entity is normally cleaned up at the next tick, and if an entity with the
     * same id was added meanwhile, that cleanup takes the NEW entity out of its chunk's list (Minecraft 1.8 draws
     * entities only through those lists) – it stays invisible until it walks into another chunk. Jumping back in
     * place respawns every entity with its old id, which made players invisible (client's report 0.5.1/0.5.2).
     */
    private void purgeEntity(ClientWorld world, Entity e) {
        world.removeEntity(e.getNetworkId()); // id lookup, set of server entities, "removed"
        world.removeEntityNow(e);             // chunk list, entity list, listeners – while no other entity has the id
        try {
            ((ClientWorldAccessor) world).gamerewind$pendingEntities().remove(e);
        } catch (Throwable t) {
            if (errors++ < 5) Log.warn("Replay: could not reach the waiting entities", t);
        }
    }

    /** A packet made by the replay itself (to reset state), applied like a recorded one. Ids are below 0x80. */
    private void applySynthetic(byte[] bytes) {
        deliver(bytes[0], bytes, false);
    }

    private void unloadChunk(long key) {
        applySynthetic(ChunkTouch.unloadPacket(ChunkTouch.keyX(key), ChunkTouch.keyZ(key)));
    }

    /**
     * Stream time a packet changes chunks at. A keyframe's packets carry the state just before the keyframe time
     * (packets at the same time after it are newer), so jumping to the same keyframe again keeps those chunks.
     */
    private long trackUs() {
        return keyframeMode == KF_NONE ? stream.timeUs() : keyframeUs - 1;
    }

    /** Remembers that the server sent the health (synced data index 6) of an entity. */
    private void noteHealth(int entityId, List<? extends net.minecraft.entity.data.SyncedData.Entry> entries) {
        if (entries == null) return;
        for (var e : entries) {
            if (e.getId() == 6) {
                healthKnown.add(entityId);
                return;
            }
        }
    }

    /**
     * Player Position: {@code double x, y, z, float yaw, pitch, byte flags} (flags: relative axes). Your
     * recorded self is teleported; the free camera goes along only for far teleports (see {@link CameraFollow}).
     */
    private void followTeleport(ByteBuffer buf, int o) {
        if (seeking) return; // a jump decides at its end
        double[] before = selfPosition();
        if (before == null) return;
        double[] target = CameraFollow.target(before, buf.getDouble(o), buf.getDouble(o + 8), buf.getDouble(o + 16),
            buf.get(o + 32));
        var camera = mc.player;
        if (camera != null && views.isFreecam() && !cameraPinned) { // in a player view the camera is wherever that player is
            double[] moved = CameraFollow.onTeleport(new double[] {camera.x, camera.y, camera.z}, before, target,
                followRange);
            if (moved != null) camera.setPositionAndAngles(moved[0], moved[1], moved[2], camera.yaw, camera.pitch);
        }
        // the recording client is there now (servers often send the same teleport twice in a row; the second
        // one must not count as another jump)
        if (selfKnown) System.arraycopy(target, 0, self, 0, 3);
    }

    /**
     * Position of your recorded self: the exact recorded one, or (recordings without it) the entity's, or null.
     */
    private double[] selfPosition() {
        if (selfKnown) return self.clone();
        if (mc.world == null || recordedSelfId == Integer.MIN_VALUE) return null;
        Entity e = mc.world.getEntity(recordedSelfId);
        return e == null ? null : new double[] {e.x, e.y, e.z};
    }

    /** Setting "Camera follows from" in blocks (free camera only). */
    /** Setting "Sounds of far-away players" (0.9.2), set every tick like the follow range. */
    public void setFarSounds(boolean on) {
        farSoundsOn = on;
    }

    public void setFollowRange(double blocks) {
        followRange = Math.max(1.0, blocks);
    }

    /**
     * Video export from the free camera (0.9.7): the camera stays where it was put – it does not go along with
     * your recorded self, neither on far teleports nor after the export's jump to its start ({@link CameraFollow}).
     */
    private boolean cameraPinned;

    public void pinCamera(boolean on) {
        cameraPinned = on;
    }

    /**
     * Spawns a player and makes it remember its tab list entry (skin) right away. The live client does that
     * on the first frame it renders the player; servers often remove the entry of NPCs a moment after
     * spawning them, which in a replay can happen within the same tick – the NPC would lose its skin.
     */
    private void spawnPlayer(AddPlayerS2CPacket spawn) {
        purgeEntityWithId(spawn.getId());
        handle(spawn);
        if (mc.world == null) return;
        Entity e = mc.world.getEntity(spawn.getId());
        if (e instanceof ClientPlayerEntity player) player.getSkinTextureLocation();
    }

    private void retryPendingSpawns() {
        for (int i = pendingSpawns.size() - 1; i >= 0; i--) {
            AddPlayerS2CPacket spawn = pendingSpawns.get(i);
            if (handler.getOnlinePlayer(spawn.getUuid()) == null) continue;
            pendingSpawns.remove(i);
            try {
                spawnPlayer(spawn);
                packets++;
            } catch (Throwable t) {
                if (errors++ < 5) Log.warn("Replay: delayed player spawn failed", t);
            }
        }
    }

    @SuppressWarnings("unchecked")
    private void handle(Packet<?> packet) {
        ((Packet<PacketHandler>) packet).handle(handler);
    }

    /** After applying many packets at once: no burst of sounds, no leftover particles. */
    private void afterFastForward() {
        try {
            mc.getSoundManager().stop();
            if (mc.world != null) mc.particleManager.setWorld(mc.world);
        } catch (Throwable t) {
            Log.warn("Could not silence the replay after jumping", t);
        }
    }

    /** Clears received chat lines but keeps your own sent-message history (arrow-up in the chat). */
    private void clearChat() {
        try {
            ChatGui chat = mc.gui.getChat();
            List<String> sent = new ArrayList<>(chat.getRecentMessages());
            chat.clear();
            for (String s : sent) chat.addRecentMessage(s);
        } catch (Throwable t) {
            Log.warn("Could not clear the chat", t);
        }
    }

    // ------------------------------------------------------------------ controls (client thread)

    /** Video export (M8): the clock advances by exactly one tick per game tick instead of by real time. */
    public void setFixedStep(boolean on) {
        fixedStep = on;
        lastNanos = System.nanoTime();
    }

    public void setPlaying(boolean on) {
        if (on && timeUs >= endUs) return;
        playing = on;
        reachedEnd = false;
        lastNanos = System.nanoTime();
    }

    /** Has the replay started (the world up to the view start is built)? */
    public boolean isStarted() {
        return started && joined;
    }

    public void togglePause() {
        if (!playing && timeUs >= endUs) return;
        playing = !playing;
        reachedEnd = false;
        lastNanos = System.nanoTime();
    }

    /** Jumps by {@code deltaUs} (negative = back). */
    public void seekRelative(long deltaUs) {
        seekTo(timeUs - originUs + deltaUs);
    }

    /**
     * One tick back or forward; pauses first (spec 8.6, keys , and .). 0.9.1 (client: "immer an die festen Gameticks
     * anheften"): it lands on the recorded game ticks – the times of the SELF_CAMERA records, one per tick of the
     * recording player's game – so every step shows exactly one more (or one less) tick of what that game received.
     * Without such a record near (before 0.2.x, or while not in a world) on a 50-ms grid from the timeline's start.
     */
    public void stepTick(int direction) {
        playing = false;
        reachedEnd = false;
        long target = direction > 0 ? nextRecordedTick() : previousRecordedTick();
        seekTo(target - originUs);
    }

    private static final long TICK = dev.gamerewind.export.FrameClock.TICK_US;
    /** A recorded tick farther than this is no neighbour (paused game, no world): the grid instead. */
    private static final long TICK_SEARCH_US = 250_000L;
    private long stepFound;
    private boolean stepInKeyframe;
    private final ReplayStream.RecordVisitor nextTickVisitor = (type, t, buf, index, length) -> {
        if (type == RecordType.KEYFRAME_BEGIN) stepInKeyframe = true;
        else if (type == RecordType.KEYFRAME_END) stepInKeyframe = false;
        else if (type == RecordType.SELF_CAMERA && !stepInKeyframe && t > timeUs) {
            stepFound = t;
            return false;
        }
        return true;
    };

    private long nextRecordedTick() {
        stepFound = Long.MIN_VALUE;
        stepInKeyframe = false;
        stream.lookAhead(timeUs + TICK_SEARCH_US, nextTickVisitor);
        if (stepFound != Long.MIN_VALUE) return stepFound;
        return ViewerMath.nextGridTick(timeUs, originUs, TICK, 1);
    }

    private long previousRecordedTick() {
        for (int k = 0; k < histCount; k++) {
            int i = (histNext - 1 - k + HISTORY) % HISTORY; // newest first
            if (histTime[i] < timeUs) {
                if (timeUs - histTime[i] <= TICK_SEARCH_US) return histTime[i];
                break;
            }
        }
        return ViewerMath.nextGridTick(timeUs, originUs, TICK, -1);
    }

    /** Jumps to {@code percent} % of the replay (keys 0–9). */
    public void seekToPercent(int percent) {
        seekTo(durationUs() * Math.max(0, Math.min(100, percent)) / 100);
    }

    public String metadataJson() {
        return stream.metadataJson();
    }

    /**
     * Jumps to {@code positionUs} on the timeline (0 = start of the file). Forwards: applies everything in
     * between at once. Backwards (or far forwards): rebuilds the world from the newest keyframe before the
     * target and fast-forwards from there (spec 8.2).
     */
    public void seekTo(long positionUs) {
        if (closed || !started) return;
        long target = Math.max(originUs, Math.min(endUs, originUs + positionUs));
        if (firstJoinUs != Long.MIN_VALUE) target = Math.max(target, firstJoinUs); // before it there is no world
        long t0 = System.nanoTime();
        int keyframe = stream.keyframeSegmentAtOrBefore(target);
        boolean viaKeyframe = target < timeUs
            || keyframe >= 0 && stream.segmentStartUs(keyframe) > timeUs && target - timeUs > FORWARD_VIA_KEYFRAME_US;
        Pose pose = Pose.of(mc);
        double[] selfBefore = selfPosition();
        clearSelfHistory(); // refilled up to the target while applying
        seeking = true;
        try {
            lastSeekInPlace = false;
            if (viaKeyframe) {
                lastSeekInPlace = rebuildFrom(Math.max(0, keyframe), target);
                if (closed) return;
                if (!lastSeekInPlace && pose != null) pose.restore(mc); // new camera entity: put it back
            } else {
                applyUntil(target, true);
            }
        } finally {
            seeking = false;
        }
        if (pose != null && views.isFreecam()) keepCameraAfterJump(pose, selfBefore);
        views.restart(); // a player view shows the new moment right away
        sounds.reset();
        farSounds.reset();
        afterFastForward();
        timeUs = target;
        lastNanos = System.nanoTime();
        if (reachedEnd && target < endUs) playing = true; // like a video: jumping back after the end plays again
        reachedEnd = false;
        seeks++;
        lastSeekMillis = (System.nanoTime() - t0) / 1_000_000;
        String how;
        if (!viaKeyframe) how = "forward";
        else if (lastSeekInPlace) how = String.format("keyframe in segment %d, world kept: %d chunks kept, %d replaced",
            Math.max(0, keyframe), chunkHistory.keptCount(), chunkHistory.replacedCount());
        else how = "keyframe in segment " + Math.max(0, keyframe) + ", new world";
        Log.info(String.format("Replay: jumped to %.1f s in %d ms (%s)", (target - originUs) / 1e6, lastSeekMillis, how));
    }

    /**
     * Applies the keyframe of {@code segment} and plays on to {@code target}. Its Join Game decides: same world
     * as now → the world stays ({@link #resetInPlace}); otherwise the world is unloaded and built anew. Returns
     * true if the world stayed.
     */
    private boolean rebuildFrom(int segment, long target) {
        rebuilding = true;
        keyframeUs = stream.segmentStartUs(segment);
        keyframeReplaceAll = keyframeUs > timeUs; // forwards: what changed up to the keyframe was never applied
        boolean inPlace = false;
        try {
            cursor.restartAt(segment);
            keyframeMode = KF_DECIDE;
            fastForward = true;
            cursor.applyKeyframe(apply, selfCamera);
            if (keyframeMode == KF_IN_PLACE) {
                for (long k : chunkHistory.endKeyframe()) unloadChunk(k); // not in the keyframe: not loaded then
                inPlace = true;
            } else if (keyframeMode == KF_DECIDE) {
                startFreshWorld(); // no keyframe here (start of a session): played from its Join Game
            }
            keyframeMode = KF_NONE;
            applyUntil(target, true);
        } finally {
            rebuilding = false;
            keyframeMode = KF_NONE;
            fastForward = false;
        }
        if (mc.world == null) {
            // damaged keyframe: never leave the game without world and without screen
            Log.warn("Replay: the world could not be rebuilt from segment " + segment + "; closing the replay");
            close();
            mc.openScreen(new net.minecraft.client.gui.screen.menu.TitleScreen());
        }
        return inPlace && !closed;
    }

    /** Unloads the world and opens a fresh connection; the keyframe's Join Game then creates world and camera. */
    private void startFreshWorld() {
        keyframeMode = KF_FRESH;
        channel.close();
        clearChat();
        mc.setWorld(null);
        openConnection();
    }

    /**
     * Makes the current world ready for a keyframe of the same world: everything the keyframe sends again is
     * removed first (entities except the camera, tab list, scoreboard, weather, border, title, block cracks, own
     * HUD state). Chunks are handled per packet by {@link ChunkHistory}.
     */
    private void resetInPlace(int difficulty) {
        keyframeMode = KF_IN_PLACE;
        clearChat();
        var world = mc.world;
        Set<Entity> entities = new HashSet<>(world.entities);
        try {
            entities.addAll(((ClientWorldAccessor) world).gamerewind$forcedEntities());
        } catch (Throwable t) {
            if (errors++ < 5) Log.warn("Replay: could not list the waiting entities", t);
        }
        entities.remove(mc.player);
        for (Entity e : entities) purgeEntity(world, e); // now: the keyframe adds entities with the same ids

        List<UUID> tab = new ArrayList<>();
        for (var info : handler.getOnlinePlayers()) tab.add(info.getProfile().getId());
        if (!tab.isEmpty()) applySynthetic(ResetPackets.tabRemove(tab));
        try {
            mc.gui.resetPlayerTabOverlay(); // header and footer (no packet can empty them in 1.8)
        } catch (Throwable t) {
            if (errors++ < 5) Log.warn("Replay: could not reset the tab list header", t);
        }

        try {
            Scoreboard scoreboard = world.getScoreboard(); // removing an objective removes its scores and slots
            for (var objective : new ArrayList<>(scoreboard.getObjectives())) scoreboard.removeObjective(objective);
            for (var team : new ArrayList<>(scoreboard.getTeams())) scoreboard.removeTeam(team);
        } catch (Throwable t) {
            if (errors++ < 5) Log.warn("Replay: could not clear the scoreboard", t);
        }

        applySynthetic(ResetPackets.gameState(2, 0)); // not raining (sets the strength to 1) ...
        applySynthetic(ResetPackets.gameState(7, 0)); // ... rain 0
        applySynthetic(ResetPackets.gameState(8, 0)); // thunder 0
        applySynthetic(ResetPackets.defaultWorldBorder());
        applySynthetic(ResetPackets.clearTitle());
        applySynthetic(ResetPackets.difficulty(difficulty));
        List<Integer> breakers = new ArrayList<>(blockBreakers);
        for (int breaker : breakers) applySynthetic(ResetPackets.clearBlockBreaking(breaker));
        blockBreakers.clear();

        selfState.clear();
        healthKnown.clear();
        pendingSpawns.clear();
        sounds.reset();
        farSounds.reset();
        recentBreakEvents.clear();
        recentCracks.clear();
        allowPositionPacket = false; // the keyframe's placement must not move the camera
        chunkHistory.beginKeyframe(keyframeUs, keyframeReplaceAll);
    }

    /**
     * After a jump the camera stays where it was; only if your recorded self is now out of range it is brought
     * back (see {@link CameraFollow#afterJump}). Not after a change of dimension: there the keyframe placed it.
     */
    private void keepCameraAfterJump(Pose pose, double[] selfBefore) {
        var camera = mc.player;
        if (camera == null || camera.dimension != pose.dimension || cameraPinned) return;
        double[] moved = CameraFollow.afterJump(new double[] {camera.x, camera.y, camera.z}, selfBefore,
            selfPosition(), followRange);
        if (moved != null) camera.setPositionAndAngles(moved[0], moved[1], moved[2], camera.yaw, camera.pitch);
    }

    /** Camera position to keep across a rebuild (same dimension only). */
    private record Pose(double[] camera, float yaw, float pitch, int dimension) {
        static Pose of(Minecraft mc) {
            var p = mc.player;
            return p == null ? null : new Pose(new double[] {p.x, p.y, p.z}, p.yaw, p.pitch, p.dimension);
        }

        void restore(Minecraft mc) {
            var p = mc.player;
            if (p == null || p.dimension != dimension) return;
            p.setPositionAndAngles(camera[0], camera[1], camera[2], yaw, pitch);
        }
    }

    public void setSpeed(double speed) {
        this.speed = Math.max(0.25, Math.min(4.0, speed));
    }

    public double speed() {
        return speed;
    }

    public boolean isPlaying() {
        return playing;
    }

    /** Position on the timeline in microseconds from the start of the file. */
    public long positionUs() {
        return Math.max(0, timeUs - originUs);
    }

    public long durationUs() {
        return endUs - originUs;
    }

    /** Timeline markers; their times are session times (subtract {@link #originUs()}). */
    public java.util.List<TimelineMarkers.Marker> markers() {
        return markers.markers();
    }

    /** Session time of 0:00 on the timeline. */
    public long originUs() {
        return originUs;
    }

    public int recordedSelfId() {
        return recordedSelfId;
    }

    /**
     * Pose of another player at {@code nowUs} for looking out of their eyes: between the last position the server
     * sent and the next one in the file ({@link PlayerMotion}). {@code out}: x, y, z, head yaw, pitch.
     */
    void viewedPose(PlayerEntity e, long nowUs, double[] out) {
        motion.begin(e.getNetworkId(), e.lastKnownX, e.lastKnownY, e.lastKnownZ);
        if (!fastForward && !seeking) stream.lookAhead(nowUs + PlayerMotion.LOOKAHEAD_US, motion);
        motion.pose(nowUs, e.headYaw, e.pitch, out);
    }

    /** Your recorded self as an entity in the replay world, or null while it is not there. */
    public PlayerEntity recordedSelf() {
        if (mc.world == null || recordedSelfId == Integer.MIN_VALUE) return null;
        return mc.world.getEntity(recordedSelfId) instanceof PlayerEntity p ? p : null;
    }

    /** Session time of the replay clock (µs). */
    long timeUs() {
        return timeUs;
    }

    public RecordedSelfState selfState() {
        return selfState;
    }

    /** Did the server send this entity's health? (Otherwise another player's hearts are not shown.) */
    public boolean isHealthKnown(int entityId) {
        return healthKnown.contains(entityId);
    }

    public CameraViews views() {
        return views;
    }

    /** The replay's tab list (players with name and skin, also those out of view distance). */
    public java.util.Collection<net.minecraft.client.network.PlayerInfo> tabList() {
        return handler.getOnlinePlayers();
    }

    /** Client thread, end of every tick: a player view moves the camera into that player. */
    // ------------------------------------------------------------------ slow motion (0.9.1), asked by the mixins

    /** This game tick the replay's world stands still (slow motion between two of its ticks). */
    public boolean freezesWorld() {
        return clock.slow() && !clock.worldTick() && !closed;
    }

    /** Entities drawn with the world's partial tick in slow motion – for the log (0.9.3: is the hook reached?). */
    private long slowDraws;

    public void countSlowDraw() {
        slowDraws++;
    }

    /** The replay's world ticked in this game tick (always outside slow motion). */
    boolean worldTicked() {
        return clock.worldTick();
    }

    public boolean slowMotion() {
        return clock.slow() && !closed;
    }

    /**
     * The partial tick to draw the replay's world with: in slow motion how far it is between its last and its next
     * tick, otherwise Minecraft's.
     */
    public float worldPartial(float gamePartial) {
        return clock.worldPartial(gamePartial, speed);
    }

    /**
     * Replay time the camera is placed at, at the end of a game tick: in slow motion the time the world will show at
     * the end of the coming game tick, so the camera (moved every game tick) and the world (drawn with
     * {@link #worldPartial}) show the same moment; otherwise the replay clock.
     */
    long cameraTimeUs() {
        return clock.cameraTimeUs(timeUs, speed);
    }

    public void tickEnd() {
        if (closed || !started) return;
        views.tickEnd(cameraTimeUs());
        visibility.tick();
        if (playing && !seeking) {
            try {
                if (clock.worldTick()) {
                    sounds.tick(views, recordedSelfId, ownEffectsRecorded, serverSendsSteps, makesFarSounds() ? stepSink : null,
                        timeUs);
                    if (makesFarSounds()) farSounds.tick(recordedSelfId, timeUs, ahead);
                }
            } catch (RuntimeException e) {
                if (errors++ < 5) Log.warn("Replay: player sounds failed", e);
            }
        }
    }

    public long appliedPackets() {
        return packets;
    }

    public long errors() {
        return errors;
    }

    public long lastSeekMillis() {
        return lastSeekMillis;
    }

    public int seeks() {
        return seeks;
    }

    /** Did the last jump keep the world (instead of loading it anew)? */
    public boolean lastSeekInPlace() {
        return lastSeekInPlace;
    }

    /** Releases everything. The world is closed by the caller (or already was, via the pause menu). */
    public void close() {
        if (closed) return;
        closed = true;
        stream.close();
        channel.close();
        clearChat();
        Log.info("Replay closed (" + packets + " packets applied, " + errors + " errors, " + seeks + " jumps; sounds of far "
            + "players: " + farSounds.made() + " made, " + farSounds.skipped() + " already in the recording; slow motion: "
            + slowDraws + " entity draws at the world's time; players put back into their chunk: " + visibility.repaired()
            + ", stale player entries: " + visibility.stale() + "): " + file.getFileName());
    }
}
