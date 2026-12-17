package dev.gamerewind.replay;

import dev.gamerewind.format.RecordType;

import java.nio.ByteBuffer;
import java.util.HashMap;

/**
 * The pose of another player for looking out of their eyes, without Minecraft's delay (0.5.4).
 * <p>
 * The server sends where other players are only every 2 ticks (measured: most gaps 100 ms, `devtools/MoveScan`),
 * and Minecraft then glides them over 3 ticks towards each new position ({@code RemoteClientPlayerEntity.lerpSteps})
 * – fine when you watch someone, but from their eyes the view trails their real movement by 100–250 ms and their
 * pitch trails their head turns (client: "leicht versetzt und verzögert"). A live game cannot do better, a replay
 * can: the next position is already in the file. The camera goes from the last position the server sent to the
 * next one, in the time before the next one arrives (at most {@link #MAX_SPAN_US}), the same for head yaw and pitch.
 * <p>
 * 0.9.3 (client: the view "dreht sich immer leicht verzögert"): the server checks every 2 ticks and sends a new
 * position or rotation only if it changed by at least 4 units (1/8 block, 5.6°) – measured on Minemen: no head
 * rotation step below 4 units, gaps of 100 ms while turning and longer ones while turning slowly. A slow turn
 * therefore arrives as 5.6° steps every few hundred ms; gliding each step only in the last 100 ms made the view stop
 * and jump. Now a step after a longer gap is spread over that gap (at most {@link #MAX_SLOW_US}) if it is small
 * enough to have stayed under the threshold until the server's previous check ({@link #glide}); a big step (a quick
 * flick after standing still) still happens in the last 100 ms.
 * <p>
 * 0.9.5 (client: "jetzt habe ich das Gefühl, die Kamera ist dem Gameplay voraus … jemand schaut auf einen Block, dann
 * dreht sich die Kamera in die Luft und dann wird erst der Block platziert"): the threshold alone cannot tell a slow
 * turn from one that began after standing still, and 0.9.3 spread every small step over the whole gap – the camera
 * turned up to 600 ms before the player. Now the steps around it decide ({@link #glideSpan}): the step before (the
 * turn going on?) and the one after (at full speed – it just began; slower – that speed). Measured on 47 of his
 * recordings, 17,856 steps (`devtools LeadScan`): arm swings (placing, hitting) while the camera already began a turn
 * the player had not, 316 → 41; time the camera turned earlier than the last 100 ms, 342 s → 134 s; "stop and go"
 * ticks of slow turns 162 → 106.
 * <p>
 * Minecraft-independent (raw protocol-47 bytes), so it is tested without the game. Client thread only.
 */
final class PlayerMotion implements ReplayStream.RecordVisitor {
    /** The server moves players every 2 ticks: a movement takes place in the 100 ms before its packet. */
    static final long MAX_SPAN_US = 100_000L;
    /** A step after the next one counts for the speed of a turn only this soon after it (0.9.5). */
    static final long NEXT2_MAX_US = 400_000L;
    /**
     * How far ahead the file is read: the next sample and the one after it ({@link #MAX_SLOW_US} + {@link
     * #NEXT2_MAX_US}, so the span of a step never changes while it is glided).
     */
    static final long LOOKAHEAD_US = 1_000_000L;
    /** The server looks at players every 2 ticks. */
    static final long CHECK_US = 100_000L;
    /** A slow change is spread over at most this time before its packet. */
    static final long MAX_SLOW_US = 600_000L;
    /** The server sends a change only from 4 units on (1/32 block, 360/256°). */
    static final double THRESHOLD_UNITS = 4.0;
    /** Farther than this (blocks) is a teleport: no gliding. */
    static final double MAX_GLIDE_BLOCKS = 4.0;

    static final int ADD_PLAYER = 0x0C, DESTROY = 0x13, MOVE = 0x15, LOOK = 0x16, MOVE_LOOK = 0x17, TELEPORT = 0x18,
        HEAD = 0x19, JOIN_GAME = 0x01, RESPAWN = 0x07;

    /** What the server last said about a player (packets applied so far), and its step before (0.9.5). */
    private static final class Known {
        byte pitch, head;
        boolean hasLook, hasHead;
        int x, y, z; // the server's position (1/32 blocks), for the steps
        long posUs = Long.MIN_VALUE, lookUs = Long.MIN_VALUE, headUs = Long.MIN_VALUE;
        // the last step and the one before it: signed units and the time it took (0: none known)
        int stepPitch, stepHead, stepX, stepY, stepZ;
        long stepLookUs, stepHeadUs, stepPosUs;
        int stepPitch2, stepHead2, stepX2, stepY2, stepZ2;
        long stepLookUs2, stepHeadUs2, stepPosUs2;
    }

    /**
     * Slow motion (0.9.5): the world applies the packets up to its own time, the camera's time runs smoothly up to
     * 50 ms behind it ({@code WorldClock.cameraTimeUs}). A packet the world applied ahead of the camera's time used to
     * put the camera there at once and hold it until the next one – it jumped ahead and stopped, several times a
     * second (the view and with it the hand shook, client 0.9.4: "bei Slo-Mo ist das Zittern … immer noch da"). Now
     * the camera stays on the last step until its time has come, with the span the step had before it was applied.
     * Off only for the comparison in {@code devtools SlowSim}.
     */
    static boolean behindLastPacket = true;

    private final HashMap<Integer, Known> known = new HashMap<>();

    // look-ahead state for one player
    private int target;
    private Known targetKnown;
    private int curX, curY, curZ;
    private int aheadX, aheadY, aheadZ; // where the packets read ahead so far put the player
    private boolean inKeyframe;
    private boolean hasNextPos, hasNextLook, hasNextHead;
    private int nextX, nextY, nextZ;
    private byte nextPitch, nextHead;
    private long nextPosUs, nextLookUs, nextHeadUs;
    // the sample after the next one (0.9.5): how the movement goes on
    private boolean hasPos2, hasLook2, hasHead2;
    private int pos2X, pos2Y, pos2Z;
    private byte pitch2, head2;
    private long pos2Us, look2Us, head2Us;
    private int at; // parse position

    void clear() {
        known.clear();
    }

    /** Every packet the replay applies ({@code b} = {@code [VarInt id][fields]}, single-byte ids here). */
    void noteApplied(int id, byte[] b, long timeUs) {
        if (id < ADD_PLAYER || id > HEAD || b.length < 2) return;
        if (id == ADD_PLAYER) { // VarInt id, UUID, int x, y, z, byte yaw, byte pitch …
            at = 1;
            int eid = varInt(b);
            if (at + 30 > b.length) return;
            Known k = new Known();
            ByteBuffer bb = ByteBuffer.wrap(b);
            k.x = bb.getInt(at + 16);
            k.y = bb.getInt(at + 20);
            k.z = bb.getInt(at + 24);
            k.head = b[at + 28];
            k.pitch = b[at + 29];
            k.hasHead = k.hasLook = true;
            k.posUs = k.lookUs = k.headUs = timeUs;
            known.put(eid, k);
            return;
        }
        if (id < MOVE) return;
        at = 1;
        Known k = known.get(varInt(b));
        if (k == null) return; // not a player
        switch (id) {
            case MOVE -> moved(k, b, at, timeUs);
            case LOOK -> look(k, b, at + 1, timeUs);
            case MOVE_LOOK -> {
                moved(k, b, at, timeUs);
                look(k, b, at + 4, timeUs);
            }
            case TELEPORT -> { // Minemen moves players with these (0.9.5: 70 % of their movement packets)
                if (at + 12 <= b.length) {
                    ByteBuffer bb = ByteBuffer.wrap(b);
                    step(k, bb.getInt(at) - k.x, bb.getInt(at + 4) - k.y, bb.getInt(at + 8) - k.z, timeUs);
                }
                look(k, b, at + 13, timeUs);
            }
            case HEAD -> {
                if (at < b.length) {
                    if (k.hasHead && k.headUs != Long.MIN_VALUE) {
                        k.stepHead2 = k.stepHead;
                        k.stepHeadUs2 = k.stepHeadUs;
                        k.stepHead = (byte) (b[at] - k.head);
                        k.stepHeadUs = timeUs - k.headUs;
                    }
                    k.head = b[at];
                    k.hasHead = true;
                    k.headUs = timeUs;
                }
            }
            default -> { }
        }
    }

    private static void moved(Known k, byte[] b, int at, long timeUs) {
        if (at + 3 > b.length) return;
        step(k, b[at], b[at + 1], b[at + 2], timeUs);
    }

    /** A new server position, {@code d*} from the last (a real teleport – too far to glide – leaves no step). */
    private static void step(Known k, int dx, int dy, int dz, long timeUs) {
        k.x += dx;
        k.y += dy;
        k.z += dz;
        boolean far = (double) dx * dx + (double) dy * dy + (double) dz * dz > MAX_GLIDE_BLOCKS * MAX_GLIDE_BLOCKS * 32 * 32;
        k.stepX2 = k.stepX;
        k.stepY2 = k.stepY;
        k.stepZ2 = k.stepZ;
        k.stepPosUs2 = k.stepPosUs;
        k.stepX = far ? 0 : dx;
        k.stepY = far ? 0 : dy;
        k.stepZ = far ? 0 : dz;
        k.stepPosUs = far || k.posUs == Long.MIN_VALUE ? 0 : timeUs - k.posUs;
        k.posUs = timeUs;
    }

    private static void look(Known k, byte[] b, int pitchAt, long timeUs) {
        if (pitchAt >= b.length) return;
        if (k.hasLook && k.lookUs != Long.MIN_VALUE) {
            k.stepPitch2 = k.stepPitch;
            k.stepLookUs2 = k.stepLookUs;
            k.stepPitch = (byte) (b[pitchAt] - k.pitch);
            k.stepLookUs = timeUs - k.lookUs;
        }
        k.pitch = b[pitchAt];
        k.hasLook = true;
        k.lookUs = timeUs;
    }

    /**
     * Starts looking ahead for player {@code id}, whose server position (Minecraft's {@code lastKnownX/Y/Z}, 1/32
     * blocks) is where the packets applied so far put them. Then feed the coming records ({@link #visit}).
     */
    void begin(int id, int serverX, int serverY, int serverZ) {
        target = id;
        targetKnown = known.get(id);
        curX = aheadX = serverX;
        curY = aheadY = serverY;
        curZ = aheadZ = serverZ;
        inKeyframe = false;
        hasNextPos = hasNextLook = hasNextHead = false;
        hasPos2 = hasLook2 = hasHead2 = false;
    }

    @Override
    public boolean visit(byte type, long timeUs, ByteBuffer buf, int index, int length) {
        if (type == RecordType.KEYFRAME_BEGIN) {
            inKeyframe = true; // skipped during playback
            return true;
        }
        if (type == RecordType.KEYFRAME_END) {
            inKeyframe = false;
            return true;
        }
        if (type != RecordType.MC_PACKET || inKeyframe || length < 2) return true;
        int id = buf.get(index) & 0xFF;
        if (id == JOIN_GAME || id == RESPAWN) return false; // another world
        int end = index + length;
        if (id == DESTROY) {
            at = index + 1;
            int n = varInt(buf, end);
            for (int i = 0; i < n && at < end; i++) if (varInt(buf, end) == target) return false; // gone
            return true;
        }
        if (id < MOVE || id > HEAD) return true;
        at = index + 1;
        if (varInt(buf, end) != target) return true;
        switch (id) {
            case MOVE -> {
                if (at + 3 <= end) nextPos(timeUs, buf.get(at), buf.get(at + 1), buf.get(at + 2), false);
            }
            case LOOK -> {
                if (at + 2 <= end) nextLook(timeUs, buf.get(at + 1));
            }
            case MOVE_LOOK -> {
                if (at + 5 <= end) {
                    nextPos(timeUs, buf.get(at), buf.get(at + 1), buf.get(at + 2), false);
                    nextLook(timeUs, buf.get(at + 4));
                }
            }
            case TELEPORT -> {
                if (at + 14 <= end) {
                    nextPos(timeUs, buf.getInt(at), buf.getInt(at + 4), buf.getInt(at + 8), true);
                    nextLook(timeUs, buf.get(at + 13));
                }
            }
            case HEAD -> {
                if (at < end) {
                    if (!hasNextHead) {
                        hasNextHead = true;
                        nextHead = buf.get(at);
                        nextHeadUs = timeUs;
                    } else if (!hasHead2) {
                        hasHead2 = true;
                        head2 = buf.get(at);
                        head2Us = timeUs;
                    }
                }
            }
            default -> { }
        }
        return !(hasPos2 && hasLook2 && hasHead2);
    }

    /** A position read ahead: relative ({@code teleport} false) or absolute. */
    private void nextPos(long timeUs, int x, int y, int z, boolean teleport) {
        if (teleport) {
            aheadX = x;
            aheadY = y;
            aheadZ = z;
        } else {
            aheadX += x;
            aheadY += y;
            aheadZ += z;
        }
        if (!hasNextPos) {
            hasNextPos = true;
            nextX = aheadX;
            nextY = aheadY;
            nextZ = aheadZ;
            nextPosUs = timeUs;
        } else if (!hasPos2) {
            hasPos2 = true;
            pos2X = aheadX;
            pos2Y = aheadY;
            pos2Z = aheadZ;
            pos2Us = timeUs;
        }
    }

    private void nextLook(long timeUs, byte pitch) {
        if (!hasNextLook) {
            hasNextLook = true;
            nextPitch = pitch;
            nextLookUs = timeUs;
        } else if (!hasLook2) {
            hasLook2 = true;
            pitch2 = pitch;
            look2Us = timeUs;
        }
    }

    /**
     * The pose at {@code nowUs} after {@link #begin} and the look-ahead: {@code out[0..2]} eye-less position
     * (blocks), {@code out[3]} head yaw, {@code out[4]} pitch (degrees, -180..180). Yaw/pitch fall back to the given
     * values when the server never sent them.
     */
    void pose(long nowUs, float fallbackYaw, float fallbackPitch, double[] out) {
        Known k = targetKnown;
        double f = 0;
        if (hasNextPos) {
            double dx = nextX - curX, dy = nextY - curY, dz = nextZ - curZ;
            boolean far = dx * dx + dy * dy + dz * dz > MAX_GLIDE_BLOCKS * MAX_GLIDE_BLOCKS * 32 * 32;
            double units = Math.max(Math.abs(dx), Math.max(Math.abs(dy), Math.abs(dz)));
            if (!far) {
                long prevGap = 0, nextGap = 0;
                double prevUnits = 0, nextUnits = 0;
                if (k != null && k.stepPosUs > 0 && k.stepX * dx + k.stepY * dy + k.stepZ * dz > 0) {
                    prevGap = k.stepPosUs;
                    prevUnits = Math.max(Math.abs(k.stepX), Math.max(Math.abs(k.stepY), Math.abs(k.stepZ)));
                }
                if (hasPos2 && !far(pos2X - nextX, pos2Y - nextY, pos2Z - nextZ) && pos2Us - nextPosUs <= NEXT2_MAX_US) {
                    double ex = pos2X - nextX, ey = pos2Y - nextY, ez = pos2Z - nextZ;
                    double dot = ex * dx + ey * dy + ez * dz;
                    nextGap = pos2Us - nextPosUs;
                    nextUnits = dot > 0 ? Math.max(Math.abs(ex), Math.max(Math.abs(ey), Math.abs(ez))) : dot < 0 ? -1 : 0;
                }
                long span = glideSpan(k == null ? Long.MIN_VALUE : k.posUs, nextPosUs, units, prevGap, prevUnits,
                    nextGap, nextUnits);
                f = along(nowUs, nextPosUs, span);
            }
        }
        out[0] = (curX + (hasNextPos ? (nextX - curX) * f : 0)) / 32.0;
        out[1] = (curY + (hasNextPos ? (nextY - curY) * f : 0)) / 32.0;
        out[2] = (curZ + (hasNextPos ? (nextZ - curZ) * f : 0)) / 32.0;
        if (behindLastPacket && k != null && k.stepPosUs > 0 && nowUs < k.posUs) behindPosition(k, nowUs, out);
        float yaw = k != null && k.hasHead ? angle(k.head) : fallbackYaw;
        if (behindLastPacket && k != null && k.hasHead && k.stepHeadUs > 0 && nowUs < k.headUs) {
            byte from = (byte) (k.head - k.stepHead);
            double g = turn(nowUs, k.headUs - k.stepHeadUs, k.headUs, from, k.head, k.stepHead2, k.stepHeadUs2,
                hasNextHead, nextHead, nextHeadUs);
            yaw = lerpAngle(angle(from), angle(k.head), g);
        } else if (hasNextHead) {
            byte from = k != null && k.hasHead ? k.head : nextHead;
            double g = turn(nowUs, k == null ? Long.MIN_VALUE : k.headUs, nextHeadUs, from, nextHead,
                k == null ? 0 : k.stepHead, k == null ? 0 : k.stepHeadUs, hasHead2, head2, head2Us);
            yaw = lerpAngle(yaw, angle(nextHead), g);
        }
        float pitch = k != null && k.hasLook ? angle(k.pitch) : fallbackPitch;
        if (behindLastPacket && k != null && k.hasLook && k.stepLookUs > 0 && nowUs < k.lookUs) {
            byte from = (byte) (k.pitch - k.stepPitch);
            double g = turn(nowUs, k.lookUs - k.stepLookUs, k.lookUs, from, k.pitch, k.stepPitch2, k.stepLookUs2,
                hasNextLook, nextPitch, nextLookUs);
            pitch = lerpAngle(angle(from), angle(k.pitch), g);
        } else if (hasNextLook) {
            byte from = k != null && k.hasLook ? k.pitch : nextPitch;
            double g = turn(nowUs, k == null ? Long.MIN_VALUE : k.lookUs, nextLookUs, from, nextPitch,
                k == null ? 0 : k.stepPitch, k == null ? 0 : k.stepLookUs, hasLook2, pitch2, look2Us);
            pitch = lerpAngle(pitch, angle(nextPitch), g);
        }
        out[3] = yaw;
        out[4] = pitch;
    }

    static boolean far(double dx, double dy, double dz) {
        return dx * dx + dy * dy + dz * dz > MAX_GLIDE_BLOCKS * MAX_GLIDE_BLOCKS * 32 * 32;
    }

    /** The position on the last applied step, at a time before its packet (slow motion, {@link #behindLastPacket}). */
    private void behindPosition(Known k, long nowUs, double[] out) {
        double dx = k.stepX, dy = k.stepY, dz = k.stepZ;
        double units = Math.max(Math.abs(dx), Math.max(Math.abs(dy), Math.abs(dz)));
        if (units == 0) return;
        long prevGap = 0, nextGap = 0;
        double prevUnits = 0, nextUnits = 0;
        if (k.stepPosUs2 > 0 && k.stepX2 * dx + k.stepY2 * dy + k.stepZ2 * dz > 0) {
            prevGap = k.stepPosUs2;
            prevUnits = Math.max(Math.abs(k.stepX2), Math.max(Math.abs(k.stepY2), Math.abs(k.stepZ2)));
        }
        if (hasNextPos && !far(nextX - curX, nextY - curY, nextZ - curZ) && nextPosUs - k.posUs <= NEXT2_MAX_US) {
            double ex = nextX - curX, ey = nextY - curY, ez = nextZ - curZ;
            double dot = ex * dx + ey * dy + ez * dz;
            nextGap = nextPosUs - k.posUs;
            nextUnits = dot > 0 ? Math.max(Math.abs(ex), Math.max(Math.abs(ey), Math.abs(ez))) : dot < 0 ? -1 : 0;
        }
        long span = glideSpan(k.posUs - k.stepPosUs, k.posUs, units, prevGap, prevUnits, nextGap, nextUnits);
        double back = 1 - along(nowUs, k.posUs, span); // how much of the step is still to come
        out[0] = (curX - dx * back) / 32.0;
        out[1] = (curY - dy * back) / 32.0;
        out[2] = (curZ - dz * back) / 32.0;
    }

    /** How far a turn from {@code from} to {@code to} is at {@code nowUs} ({@link #glideSpan} with its neighbours). */
    private static double turn(long nowUs, long lastUs, long nextUs, byte from, byte to, int stepBefore, long stepBeforeUs,
                               boolean hasAfter, byte after, long afterUs) {
        int d = (byte) (to - from);
        long prevGap = 0, nextGap = 0;
        double prevUnits = 0, nextUnits = 0;
        if (stepBeforeUs > 0 && stepBefore != 0 && Integer.signum(stepBefore) == Integer.signum(d)) {
            prevGap = stepBeforeUs;
            prevUnits = Math.abs(stepBefore);
        }
        if (hasAfter && afterUs - nextUs <= NEXT2_MAX_US) {
            int e = (byte) (after - to);
            nextGap = afterUs - nextUs;
            nextUnits = e == 0 ? 0 : Integer.signum(e) == Integer.signum(d) ? Math.abs(e) : -1;
        }
        return along(nowUs, nextUs, glideSpan(lastUs, nextUs, Math.abs(d), prevGap, prevUnits, nextGap, nextUnits));
    }

    /** For the devtools. */
    String debug() {
        Known k = targetKnown;
        return "cur " + curX + "," + curZ + " @" + (k == null ? "-" : k.posUs / 1000.0) + " step " + (k == null ? "-" : k.stepX + "," + k.stepZ + " in " + k.stepPosUs / 1000.0)
            + " next " + (hasNextPos ? nextX + "," + nextZ + " @" + nextPosUs / 1000.0 : "-") + " 2nd " + (hasPos2 ? pos2X + "," + pos2Z + " @" + pos2Us / 1000.0 : "-");
    }


    /** How far the movement towards the next sample is at {@code now}: it happens in the span before that sample. */
    static double fraction(long nowUs, long lastUs, long nextUs) {
        if (nextUs <= nowUs) return 1;
        long span = MAX_SPAN_US;
        if (lastUs != Long.MIN_VALUE && nextUs - lastUs < span) span = nextUs - lastUs;
        if (span <= 0) return 1;
        double f = 1.0 - (double) (nextUs - nowUs) / span;
        return f < 0 ? 0 : f > 1 ? 1 : f;
    }

    /**
     * Like {@link #fraction}, knowing the size of the change ({@code units}, in the packet's units) – the rule of
     * 0.9.3, kept for comparison ({@code devtools LeadScan}): after a gap longer than one server check, a change that
     * stayed under the threshold until the check before its packet (assuming an even speed over the gap, at most
     * {@link #MAX_SLOW_US}) is spread over that gap; otherwise it happened in the last check interval.
     */
    static double glide(long nowUs, long lastUs, long nextUs, double units) {
        return along(nowUs, nextUs, oldSpan(lastUs, nextUs, units));
    }

    static long oldSpan(long lastUs, long nextUs, double units) {
        long gap = lastUs == Long.MIN_VALUE ? CHECK_US : nextUs - lastUs;
        if (gap <= CHECK_US + 15_000L) return Math.min(gap, MAX_SPAN_US + 15_000L);
        long window = Math.min(gap, MAX_SLOW_US);
        double before = units * (window - CHECK_US) / (double) window;
        return before <= THRESHOLD_UNITS ? window : CHECK_US;
    }

    /**
     * How long before its packet a step of {@code units} took place (0.9.5). After a gap of one server check: that
     * check interval. After a longer gap the 4-unit threshold alone cannot tell a slow turn (it crept over the whole
     * gap) from a turn that just began after standing still – 0.9.3 took the slow turn for every small step and
     * turned the camera up to 600 ms early (client: "jemand schaut auf einen Block, dann dreht sich die Kamera in die
     * Luft und dann wird erst der Block platziert"). The steps around it tell: the next step in the same direction
     * ({@code nextGap}, {@code nextUnits}; {@code nextUnits} &lt; 0: it turns back; 0: none in sight) – one server
     * check later means the turn goes on at full speed, so it began in the last check; a slower one gives the speed
     * of the turn. Else the step before ({@code prevGap}, {@code prevUnits}, same direction, 0 if none): a slow turn
     * going on. Nothing like that: it began in the last check interval. The time is the step's size at that speed,
     * at least one check, at most the gap and {@link #MAX_SLOW_US}.
     */
    static long glideSpan(long lastUs, long nextUs, double units, long prevGap, double prevUnits, long nextGap,
                          double nextUnits) {
        long gap = lastUs == Long.MIN_VALUE ? CHECK_US : nextUs - lastUs;
        if (gap <= CHECK_US + 15_000L) return Math.min(gap, MAX_SPAN_US + 15_000L);
        long window = Math.min(gap, MAX_SLOW_US);
        boolean before = prevGap > 0 && prevUnits > 0; // it turned this way up to the last packet
        boolean after = nextGap > 0 && nextUnits > 0;  // and turns on after this one
        // a turn going on at the last packet that stayed under the threshold for a check or two: it slowed down,
        // spread over the gap (it does not begin anything early – it already turned this way)
        if (before && gap <= 3 * CHECK_US + 15_000L) return window;
        double duration;
        if (after) {
            if (nextGap <= CHECK_US + 15_000L) return CHECK_US; // goes on at full speed: it just began
            duration = units * nextGap / nextUnits; // a slow turn: at the speed of the next step
        } else if (before) {
            duration = units * prevGap / prevUnits; // after a pause in a turn: at the speed of the step before
        } else {
            return CHECK_US; // nothing says it was slow: it happened in the last check interval
        }
        return Math.max(CHECK_US, Math.min(window, (long) duration));
    }

    /** How far a change that takes {@code span} before {@code nextUs} is at {@code nowUs}. */
    static double along(long nowUs, long nextUs, long span) {
        if (nextUs <= nowUs || span <= 0) return 1;
        double f = 1.0 - (double) (nextUs - nowUs) / span;
        return f < 0 ? 0 : f > 1 ? 1 : f;
    }

    static float angle(byte b) {
        return b * 360 / 256.0F;
    }

    /** From {@code a} towards {@code b} the short way round (degrees). */
    static float lerpAngle(float a, float b, double f) {
        float d = wrap(b - a);
        return wrap((float) (a + d * f));
    }

    static float wrap(float degrees) {
        float d = degrees % 360.0F;
        if (d >= 180.0F) d -= 360.0F;
        if (d < -180.0F) d += 360.0F;
        return d;
    }

    private int varInt(byte[] b) {
        int v = 0;
        for (int k = 0; k < 5 && at < b.length; k++) {
            int c = b[at++] & 0xFF;
            v |= (c & 0x7F) << (7 * k);
            if ((c & 0x80) == 0) break;
        }
        return v;
    }

    private int varInt(ByteBuffer b, int end) {
        int v = 0;
        for (int k = 0; k < 5 && at < end; k++) {
            int c = b.get(at++) & 0xFF;
            v |= (c & 0x7F) << (7 * k);
            if ((c & 0x80) == 0) break;
        }
        return v;
    }
}
