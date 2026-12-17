package dev.gamerewind.replay;

import dev.gamerewind.core.Log;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.living.player.ClientPlayerEntity;
import net.minecraft.client.entity.living.player.LocalClientPlayerEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.living.LivingEntity;
import net.minecraft.entity.living.attribute.EntityAttributeInstance;
import net.minecraft.entity.living.attribute.EntityAttributes;
import net.minecraft.entity.living.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.resource.Identifier;

import java.util.UUID;

/**
 * The three kinds of view in the replay (spec 8.4):
 * <ul>
 *   <li><b>Freecam</b>: the camera flies freely (WASD, right mouse button to look).</li>
 *   <li><b>My view</b>: the camera sits exactly where your eyes were – position and rotation from the
 *       SELF_CAMERA records (not rounded like packets), interpolated, one tick behind so there is always a
 *       record after it.</li>
 *   <li><b>Another player</b>: the camera sits in that player's eyes, rotation from the head rotation the
 *       server sent (rounded to ~1.4°, 20 times a second – only approximate).</li>
 * </ul>
 * The camera stays the replay's own camera entity; in a player view it is moved there every tick and also
 * takes over what the first-person hand needs (held item, arm swing, eating/blocking, skin). In first person
 * the viewed body is hidden (see the mixins); in third person (F5) the viewed player is drawn and the camera
 * entity is hidden instead. Every switch is logged with its cause.
 *
 * <p>To feel like a screen recording of that player, the camera also gets what Minecraft uses for its own
 * player: view bobbing while walking (computed from their movement like {@code PlayerEntity.tickMovement}),
 * the camera tilt when they are hit, and their speed, sprinting and flying – Minecraft then computes the field of
 * view for the camera like for its own player, so the game's and the mods' settings decide (0.5.4: no bobbing
 * without "View Bobbing", no FOV change if a mod such as FovChanger switches it off).
 *
 * <p>Another player's view follows them without Minecraft's delay ({@link PlayerMotion}, 0.5.4), one tick later
 * like their head and swing are shown ({@link ViewDelay}, 0.9.6), and their body is moved along so F5 shows them
 * exactly where the camera is. Client thread only.
 */
public final class CameraViews {
    public enum Kind { FREECAM, SELF, PLAYER }

    /** Eyes of a sneaking player are this much lower (vanilla 1.8.9). */
    private static final double SNEAK_EYE_DROP = 0.08;
    /**
     * Your view used to follow the recording one tick late (so a record after the shown moment existed); since
     * 0.5.4 the next record is read ahead in the file, so it shows the moment itself.
     */
    private static final long SELF_DELAY_US = 0L;
    /** {@code LivingEntity.SPRINTING_SPEED_MODIFIER_ID} (private in Minecraft). */
    private static final UUID SPRINT_ID = UUID.fromString("662A6B8D-DA3E-4C1C-8813-96EA6097278D");
    /** A player's base movement speed ({@code PlayerEntity.initAttributes}). */
    private static final double PLAYER_SPEED = 0.10000000149011612;

    private final Minecraft mc;
    private final ReplayPlayer replay;

    private Kind kind = Kind.FREECAM;
    private UUID target;
    private String targetName = "";
    private boolean targetMissing;
    private int hiddenId = Integer.MIN_VALUE;
    private Identifier skin;
    private String model;

    // pose shown at the previous tick (start of the render interpolation)
    private boolean hasPrev;
    private double px, py, pz;
    private float pyaw, ppitch;
    private ItemStack shownItem;
    private Object puppetCamera;
    // swing of the viewed player at the last tick end (a new swing starts the camera's own swing too)
    private Object swingSource;
    private boolean sourceSwinging;
    private int sourceSwingTicks;

    private final double[] pos = new double[3];
    private final float[] rot = new float[2];
    private final double[] pose = new double[5];
    /** What the log said last about the viewed player being in the recorded world (null: nothing yet). */
    private Boolean missingLogged;
    /** Another player's view one tick later (0.9.6). */
    private final ViewDelay delay = new ViewDelay();
    // view bobbing of the viewed player, computed from how far the camera was moved this tick
    private double moveX, moveY, moveZ;
    /** F5: the viewed body's animation from the camera's poses (0.9.3). */
    private final BodyAnimation body = new BodyAnimation();
    private Object animated;
    private long animatedUs = Long.MIN_VALUE;
    private double bodyX, bodyY, bodyZ;
    /** Slow motion: the viewed player's swing as Minecraft's last world tick left it (of {@code swingOf}). */
    private float worldLastSwing, worldSwing;
    private Object swingOf;
    private float walkDist, bob, tilt;

    CameraViews(Minecraft mc, ReplayPlayer replay) {
        this.mc = mc;
        this.replay = replay;
    }

    public Kind kind() {
        return kind;
    }

    public boolean isFreecam() {
        return kind == Kind.FREECAM;
    }

    public UUID target() {
        return target;
    }

    public String targetName() {
        return targetName;
    }

    /** In another player's view, that player is currently not loaded (out of range, dead): the camera waits. */
    public boolean targetMissing() {
        return kind == Kind.PLAYER && targetMissing;
    }

    // ------------------------------------------------------------------ switching

    /** Back to the free camera; {@code cause} goes into the log (e.g. "Esc", "F key"). */
    public void freecam(String cause) {
        if (kind == Kind.FREECAM) return;
        Log.info("Replay: view → free camera (" + cause + ")");
        kind = Kind.FREECAM;
        target = null;
        clearPuppet();
    }

    public void self(String cause) {
        Log.info("Replay: view → my view (" + cause + ")");
        kind = Kind.SELF;
        target = null;
        targetName = "";
        restart();
    }

    public void player(UUID uuid, String name, String cause) {
        Log.info("Replay: view → " + name + " (" + cause + ")");
        kind = Kind.PLAYER;
        target = uuid;
        targetName = name == null ? "" : name;
        missingLogged = null;
        restart();
    }

    /** After a jump or a switch: no interpolation from the old place, show the new one right away. */
    public void restart() {
        hasPrev = false;
        body.reset();
        swingOf = null;
        delay.clear();
        targetMissing = false;
        if (kind != Kind.FREECAM) tickEnd(replay.timeUs());
    }

    // ------------------------------------------------------------------ every tick

    /** Client thread, end of every tick (after all entities moved) and right after jumps. */
    void tickEnd(long timeUs) {
        LocalClientPlayerEntity camera = mc.player;
        hiddenId = Integer.MIN_VALUE;
        skin = null;
        model = null;
        if (camera == null || mc.world == null) return;
        if (camera != puppetCamera) {
            puppetCamera = camera; // a jump created a new camera entity
            shownItem = null;
            hasPrev = false;
            body.reset();
            delay.clear();
        }
        switch (kind) {
            case FREECAM -> { }
            case SELF -> showSelf(camera, timeUs);
            case PLAYER -> showPlayer(camera, timeUs);
        }
    }

    private void showSelf(LocalClientPlayerEntity camera, long timeUs) {
        int flags = replay.selfPoseAt(timeUs - SELF_DELAY_US, pos, rot);
        if (flags < 0) return;
        double drop = (flags & 2) != 0 ? SNEAK_EYE_DROP : 0;
        place(camera, pos[0], pos[1] - drop, pos[2], rot[0], rot[1]);
        PlayerEntity self = replay.recordedSelf();
        if (self != null) animate(self, pos[0], pos[1], pos[2], camera.yaw, rot[1], timeUs); // F5: where the camera is
        hiddenId = replay.recordedSelfId();
        speed(camera, self, (flags & 4) != 0, (flags & 8) != 0);
        RecordedSelfState state = replay.selfState();
        float health = state.hasHealth() ? state.health() : self != null ? self.getHealth() : 20f;
        feel(camera, (flags & 1) != 0, self, health);
        ItemStack held = state.hasInventory() ? state.heldItem() : self == null ? null : self.getItemInHand();
        hand(camera, held, self);
        if (self instanceof ClientPlayerEntity c) {
            skin = c.getSkinTextureLocation();
            model = c.getModelType();
        }
    }

    private void showPlayer(LocalClientPlayerEntity camera, long timeUs) {
        PlayerEntity e = target == null ? null : findPlayer(target);
        if (missingLogged == null ? e == null : missingLogged != (e == null)) { // for the log (0.9.7)
            missingLogged = e == null;
            Log.info(String.format(java.util.Locale.ROOT, "Replay: %s is %s at %.1f s", targetName,
                e == null ? "outside the recorded range (not in the world)" : "in the recorded world again",
                replay.positionUs() / 1e6));
        }
        targetMissing = e == null;
        if (e == null) return; // keep the camera where it is until the player is back (e.g. after respawning)
        targetName = e.getName();
        if (delay.isEmpty()) { // a jump or a new view: from where the view was one tick ago
            replay.viewedPose(e, timeUs - ViewDelay.DELAY_US, pose);
            delay.add(timeUs - ViewDelay.DELAY_US, pose);
        }
        replay.viewedPose(e, timeUs, pose); // where they really are now, not where Minecraft glides them
        delay.add(timeUs, pose);
        delay.at(timeUs, pose); // … one tick ago, as their head and swing are shown (0.9.6)
        double x = pose[0], y = pose[1], z = pose[2];
        float yaw = (float) pose[3], pitch = (float) pose[4];
        double drop = e.isSneaking() ? SNEAK_EYE_DROP : 0;
        place(camera, x, y - drop, z, yaw, pitch);
        animate(e, x, y, z, camera.yaw, pitch, timeUs);
        hiddenId = e.getNetworkId();
        speed(camera, e, e.isSprinting(), e.abilities.flying);
        feel(camera, e.onGround, e, e.getHealth());
        hand(camera, e.getItemInHand(), e);
        if (e instanceof ClientPlayerEntity c) {
            skin = c.getSkinTextureLocation();
            model = c.getModelType();
        }
    }

    private PlayerEntity findPlayer(UUID uuid) {
        for (PlayerEntity p : mc.world.players) {
            if (p != mc.player && uuid.equals(p.getUuid()) && !p.removed) return p;
        }
        return null;
    }

    /**
     * The viewed body goes where the camera is (Minecraft would glide it behind, F5 would show the camera ahead of
     * the body), drawn from its last pose to this one with the camera's partial tick, and animated from these poses
     * ({@link BodyAnimation}, 0.9.3): legs, body and head turn like that player's own game showed them. Every value
     * Minecraft draws from is set here, so its own animation of this player (from its gliding) does not matter.
     * {@code yaw}: continuous (the camera's).
     */
    private void animate(PlayerEntity e, double x, double y, double z, float yaw, float pitch, long timeUs) {
        boolean fresh = e != animated || !body.started();
        double ticks = fresh || animatedUs == Long.MIN_VALUE ? 1 : (timeUs - animatedUs) / (double) WorldClock.TICK_US;
        if (e != animated) body.reset();
        animated = e;
        animatedUs = timeUs;
        if (fresh) {
            bodyX = x;
            bodyY = y;
            bodyZ = z;
        }
        e.setPosition(x, y, z);
        e.lastX = e.prevX = bodyX;
        e.lastY = e.prevY = bodyY;
        e.lastZ = e.prevZ = bodyZ;
        bodyX = x;
        bodyY = y;
        bodyZ = z;
        if (ticks > 0) body.step(x, z, yaw, pitch, e.armSwinging, ticks);
        else body.hold();
        e.lastBodyYaw = body.lastBodyYaw;
        e.bodyYaw = body.bodyYaw;
        e.lastHeadYaw = e.lastYaw = body.lastHeadYaw;
        e.headYaw = e.yaw = body.headYaw;
        e.lastPitch = body.lastPitch;
        e.pitch = body.pitch;
        e.lastWalkAnimationSpeed = body.lastLimbSpeed;
        e.walkAnimationSpeed = body.limbSpeed;
        e.walkAnimationProgress = body.limbProgress;
        slowSwing(e);
    }

    /**
     * Slow motion: Minecraft moves the swing only on the world's ticks, the viewed body and the first-person hand
     * (which takes these values, see {@link #hand}) are drawn with the camera's partial tick – so the swing is set to
     * where the world's partial tick would show it now and at the next game tick ({@link SlowSwing}). On a world tick
     * Minecraft recomputes it from its counter, so nothing of this is kept.
     */
    private void slowSwing(PlayerEntity e) {
        if (!replay.slowMotion()) {
            swingOf = null;
            return;
        }
        if (replay.worldTicked() || swingOf != e) { // Minecraft's own values (a world tick, or a new body)
            worldLastSwing = e.lastAttackAnimationProgress;
            worldSwing = e.attackAnimationProgress;
            swingOf = e;
        }
        float from = replay.worldPartial(0f), to = replay.worldPartial(1f);
        e.lastAttackAnimationProgress = SlowSwing.at(worldLastSwing, worldSwing, from);
        e.attackAnimationProgress = SlowSwing.at(worldLastSwing, worldSwing, to);
    }

    /** Moves the camera to the new pose; the render interpolation starts at the pose of the last tick. */
    private void place(LocalClientPlayerEntity camera, double x, double y, double z, float yaw, float pitch) {
        if (hasPrev) yaw = pyaw + PlayerMotion.wrap(yaw - pyaw); // continuous: Minecraft does not wrap the camera
        moveX = hasPrev ? x - px : 0;
        moveY = hasPrev ? y - py : 0;
        moveZ = hasPrev ? z - pz : 0;
        if (!hasPrev) {
            px = x;
            py = y;
            pz = z;
            pyaw = yaw;
            ppitch = pitch;
        }
        camera.setPositionAndAngles(x, y, z, yaw, pitch);
        camera.lastX = camera.prevX = px;
        camera.lastY = camera.prevY = py;
        camera.lastZ = camera.prevZ = pz;
        camera.lastYaw = pyaw;
        camera.lastPitch = ppitch;
        camera.headYaw = yaw;
        camera.lastHeadYaw = pyaw;
        camera.velocityX = camera.velocityY = camera.velocityZ = 0;
        px = x;
        py = y;
        pz = z;
        pyaw = yaw;
        ppitch = pitch;
        hasPrev = true;
    }

    /**
     * View bobbing and hurt tilt of the viewed player for Minecraft's camera code ({@code applyViewBobbing},
     * {@code applyHurtCam} read them from the camera entity). Bobbing like {@code PlayerEntity.tickMovement}: the
     * speed is the distance moved this tick (× 0.546, the velocity after ground friction), capped at 0.1, none in
     * the air; the tilt follows the vertical movement in the air.
     */
    private void feel(LocalClientPlayerEntity camera, boolean onGround, LivingEntity source, float health) {
        float horizontal = (float) Math.sqrt(moveX * moveX + moveZ * moveZ);
        if (horizontal > 4f) horizontal = 0f; // teleported
        boolean alive = health > 0f;
        camera.lastWalkDistance = walkDist;
        walkDist += horizontal * 0.6F;
        camera.walkDistance = walkDist;
        // slow motion (0.9.1): the steps come slower, but the bobbing is as strong as at full speed
        float pace = replay.slowMotion() ? (float) replay.speed() : 1F;
        float speed = Math.min(0.1F, horizontal / pace * 0.546F);
        if (!onGround || !alive || !mc.options.viewBobbing) speed = 0F; // only with "View Bobbing" on
        camera.lastBob = bob;
        bob += (speed - bob) * 0.4F;
        camera.bob = bob;
        float lean = (float) (Math.atan(-moveY / pace * 0.2) * 15.0);
        if (onGround || !alive || Math.abs(moveY) > 4) lean = 0F;
        camera.lastTilt = tilt;
        tilt += (lean - tilt) * 0.8F;
        camera.tilt = tilt;
        if (source != null) {
            camera.damagedTimer = source.damagedTimer;
            camera.damagedTime = source.damagedTime;
            camera.damagedSwingDir = source.damagedSwingDir;
        }
    }

    /**
     * The camera gets the viewed player's speed, sprinting and flying, so Minecraft computes the field of view for
     * it ({@code getFovModifier}, called in {@code GameRenderer.tick} before the camera's own tick) exactly like for
     * its own player – including every mod that changes or switches off that "dynamic FOV". Servers send the
     * sprint flag of others but not the sprint bonus of their speed (measured, `devtools/MoveScan`), so the speed
     * is taken without the bonus and the camera's own {@code setSprinting} adds it. Spectators always fly
     * (Minecraft sets it again while ticking the camera, after the field of view was computed).
     */
    private static void speed(LocalClientPlayerEntity camera, PlayerEntity source, boolean sprinting, boolean flying) {
        camera.abilities.flying = flying;
        if (camera.isSprinting() != sprinting) camera.setSprinting(sprinting);
        double base = PLAYER_SPEED;
        if (source != null) {
            EntityAttributeInstance theirs = source.getAttribute(EntityAttributes.MOVEMENT_SPEED);
            if (theirs != null) {
                base = theirs.get();
                if (theirs.getModifier(SPRINT_ID) != null) base /= 1.3; // the camera's own sprint adds it again
            }
        }
        EntityAttributeInstance mine = camera.getAttribute(EntityAttributes.MOVEMENT_SPEED);
        if (mine != null && mine.getBase() != base) mine.setBase(base);
    }

    /** What the first-person hand shows: the viewed player's item, swing and eating/blocking. */
    private void hand(LocalClientPlayerEntity camera, ItemStack held, PlayerEntity source) {
        ItemStack[] items = camera.inventory.items;
        int slot = camera.inventory.selectedSlot;
        if (!ItemStack.matches(held, shownItem)) {
            shownItem = held == null ? null : held.copy();
            items[slot] = shownItem == null ? null : shownItem.copy();
        }
        if (source == null) return;
        // A new swing of the viewed player also starts the camera's own swing the normal way (swingArm), so mods
        // that animate the first-person swing from that call (instead of from the fields) show it too. The
        // packet the camera would send goes nowhere (the replay connection drops everything outgoing).
        boolean newSwing = source.armSwinging
            && (swingSource != source || !sourceSwinging || source.armSwingingTicks < sourceSwingTicks);
        swingSource = source;
        sourceSwinging = source.armSwinging;
        sourceSwingTicks = source.armSwingingTicks;
        if (newSwing) camera.swingArm();
        camera.armSwinging = source.armSwinging;
        camera.armSwingingTicks = source.armSwingingTicks;
        // in slow motion already set per game tick (slowSwing): drawn with Minecraft's partial tick, by Minecraft
        // and by every mod that draws the first-person swing itself (OverflowAnimations does, 0.9.6)
        camera.lastAttackAnimationProgress = source.lastAttackAnimationProgress;
        camera.attackAnimationProgress = source.attackAnimationProgress;
        // a cast fishing rod: the rod's model in the hand changes when its bobber is out (Minecraft asks the player
        // holding it – here the camera – for its bobber)
        if (camera.fishingBobber != source.fishingBobber) camera.fishingBobber = source.fishingBobber;
        ItemStack using = source.getItemInUse();
        if (using != null && source.getItemUseTimer() > 0 && items[slot] != null) {
            if (camera.getItemInUse() != items[slot]) camera.setItemInUse(items[slot], source.getItemUseTimer());
            // the camera counts down at 20 ticks/s, the viewed player at the replay's pace (slow motion, 0.9.1)
            else ((dev.gamerewind.mixin.PlayerEntityAccessor) camera).gamerewind$setItemUseTimer(source.getItemUseTimer());
        } else if (camera.getItemInUse() != null) {
            camera.setItemInUse(null, 0);
        }
    }

    private void clearPuppet() {
        LocalClientPlayerEntity camera = mc.player;
        hiddenId = Integer.MIN_VALUE;
        skin = null;
        model = null;
        shownItem = null;
        if (camera == null) return;
        camera.inventory.items[camera.inventory.selectedSlot] = null;
        if (camera.getItemInUse() != null) camera.setItemInUse(null, 0);
        camera.fishingBobber = null;
        camera.armSwinging = false;
        camera.attackAnimationProgress = 0;
        camera.lastAttackAnimationProgress = 0;
        camera.lastWalkDistance = camera.walkDistance; // free camera: no bobbing, no tilt
        camera.lastBob = camera.bob = 0;
        camera.lastTilt = camera.tilt = 0;
        camera.damagedTimer = 0;
        bob = tilt = 0;
        speed(camera, null, false, true); // a normal spectator again

    }

    // ------------------------------------------------------------------ queried by the mixins and the HUD

    /** Network id of the entity whose body is hidden (the one we look through), or MIN_VALUE. */
    public int hiddenEntityId() {
        return hiddenId;
    }

    /** True in a player view: the first-person hand is drawn although the camera is a spectator. */
    public boolean showsHand() {
        return kind != Kind.FREECAM && !(kind == Kind.PLAYER && targetMissing);
    }



    /** Skin/model of the viewed player for the first-person arm, or null. */
    public Identifier skin() {
        return skin;
    }

    public String model() {
        return model;
    }

    /** The viewed other player (null in freecam / own view / while not loaded). */
    public PlayerEntity viewedPlayer() {
        if (kind != Kind.PLAYER || target == null || mc.world == null) return null;
        return findPlayer(target);
    }

    /** The player we look through right now (also in F5, where they are drawn). */
    public boolean isViewed(Entity e) {
        return hiddenId != Integer.MIN_VALUE && e != mc.player && e.getNetworkId() == hiddenId;
    }

    /**
     * Entity not drawn in the current view (mixins): in first person the viewed player (we look out of their
     * head); in third person (F5) the camera entity instead, so the viewed player is seen with their own skin,
     * armor and movements.
     */
    public boolean isHidden(Entity e) {
        if (hiddenId == Integer.MIN_VALUE) return false;
        boolean firstPerson = mc.options.perspective == 0;
        if (e == mc.player) return !firstPerson;
        return firstPerson && e.getNetworkId() == hiddenId;
    }
}
