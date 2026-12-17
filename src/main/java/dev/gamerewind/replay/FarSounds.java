package dev.gamerewind.replay;

import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.block.ChestBlock;
import net.minecraft.block.EnderChestBlock;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.BlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ExperienceOrbEntity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.projectile.ArrowEntity;
import net.minecraft.entity.living.player.PlayerEntity;
import net.minecraft.item.BlockItem;
import net.minecraft.item.FireChargeItem;
import net.minecraft.item.FishingRodItem;
import net.minecraft.item.FlintAndSteelItem;
import net.minecraft.item.FoodItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.network.packet.s2c.play.AddEntityS2CPacket;
import net.minecraft.network.packet.s2c.play.BlockEventS2CPacket;
import net.minecraft.util.math.BlockPos;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Sounds of other players that the recording does not have because they were too far from you (M9, client:
 * "außerhalb der Soundreichweite … dass dann die Sounds künstlich simuliert werden … Blöcke platzieren, essen, Bogen
 * …"; 0.9.3: "es fehlen sehr viele Sounds, z. B. Abbauen, TNT platzieren, Angel … am besten alle, die technisch
 * möglich sind"). The server sends a sound only within 16 blocks; the replay shows players much farther away
 * (measured: 30 % of the time, every arrow of a ranked Archer match). Made here, only where the file has no such
 * sound ({@link SoundGaps}), with the sound, volume and pitch Minecraft 1.8.9 uses:
 * <ul>
 *   <li>everything Minecraft itself plays for another player on the client – being hit, dying, eating, drinking,
 *       splashing into water ({@code PlayerEntity.playSound}, silent for other players in a normal game because the
 *       server sends those);</li>
 *   <li>a bow shot when an arrow appears next to its shooter ("random.bow", pitch from the arrow's speed), and the
 *       arrow hitting a block (the client's arrow plays "random.bowhit" itself, silent in a normal game);</li>
 *   <li>a block placed by a player who swung within reach a moment before with a block in hand (the block's place
 *       sound); fire lit with flint and steel or a fire charge;</li>
 *   <li>a block broken by another player (their cracks on it, or they swung within reach just before): the block's
 *       break sound – Minemen sends only that sound, and only within 16 blocks (measured on the client's Bridge
 *       recordings);</li>
 *   <li>a fishing rod cast (the hook appears) and reeled in (the hook goes while the rod is still in hand):
 *       "random.bow", 0.5;</li>
 *   <li>throwing snowballs, eggs, ender pearls, splash potions and bottles o' enchanting: "random.bow", 0.5;</li>
 *   <li>TNT that a player placed and that was lit at once (Bed Wars, Minemen): the place sound and the fuse
 *       ("game.tnt.primed") – measured: Minemen sends the place sound near you, the fuse never;</li>
 *   <li>picking up items, arrows ("random.pop") and experience ("random.orb");</li>
 *   <li>the burp after eating up, landing after a fall, chests opening and closing;</li>
 *   <li>footsteps on servers that send them (far players') – on the others {@link PlayerSounds} makes them.</li>
 * </ul>
 * Never in your own view: what you heard is exactly the recording (plus your own sounds). Elsewhere Minecraft's
 * sound engine fades them like any sound – beyond 16 blocks of the camera they are silent, so they only appear
 * where that player could be heard: in their view, in the free camera next to them, in the view of someone near.
 * Only while the replay plays, never while jumping (ReplayPlayer#makesFarSounds), and only with the setting
 * "Add sounds of far-away players". Client thread.
 */
final class FarSounds {
    /** The recorded sound comes with the action (hurt: same ms; place: up to 47 ms before; eating drifts a tick). */
    private static final long BEFORE_US = 250_000L, AFTER_US = 150_000L;
    private static final long SWING_US = 300_000L;
    private static final long CRACKS_US = 2_000_000L;
    private static final double REACH = 5.5;
    /** A chest's lid closes a few ticks after the last player left it; the sound comes then. */
    private static final long CHEST_CLOSE_US = 250_000L;
    /** Eating takes 32 ticks; stopped earlier there is no burp. */
    private static final int EAT_TICKS = 30;

    interface Ahead {
        /** The recording's sounds from now to {@code untilUs}. */
        List<SoundGaps.Heard> sounds(long untilUs);
    }

    private record Later(long dueUs, String name, double x, double y, double z, float volume, float pitch, String like,
                         double radius) {}

    private static final class Body {
        double y;
        boolean onGround;
        float fall;
        int eatTicks;
        boolean eating;
    }

    private final Minecraft mc;
    private final SoundGaps gaps = new SoundGaps();
    private final Map<Integer, Long> swings = new HashMap<>();
    /** Fishing hooks and their owners. */
    private final Map<Integer, Integer> hooks = new HashMap<>();
    /** Cracks of other players: where, by whom, when. */
    private final Map<BlockPos, long[]> cracks = new HashMap<>();
    /** How many players have a chest open. */
    private final Map<BlockPos, Integer> chests = new HashMap<>();
    private final Map<Integer, Body> bodies = new HashMap<>();
    private final List<Later> later = new ArrayList<>();
    private final Random random = new Random();
    private long made, skipped;

    FarSounds(Minecraft mc) {
        this.mc = mc;
    }

    void reset() {
        gaps.clear();
        swings.clear();
        hooks.clear();
        cracks.clear();
        bodies.clear();
        later.clear();
        // chests keep their state: the block events that opened them lie behind the jump
    }

    /** Sounds made / not needed (already in the recording) – for the log. */
    long made() {
        return made;
    }

    long skipped() {
        return skipped;
    }

    void recorded(long timeUs, String name, double x, double y, double z) {
        gaps.recorded(timeUs, name, x, y, z);
    }

    void swung(int entityId, long timeUs) {
        if (swings.size() > 256) swings.clear();
        swings.put(entityId, timeUs);
    }

    /** Cracks on a block (Block Break Animation) by another player. */
    void cracked(int breakerId, BlockPos pos, int stage, long timeUs) {
        if (cracks.size() > 256) cracks.clear();
        if (stage < 0 || stage > 9) cracks.remove(pos);
        else cracks.put(pos, new long[] {breakerId, timeUs});
    }

    /**
     * Minecraft plays a sound of another player (hurt, die, eat, drink, splash). A hit that kills: Minecraft plays
     * the hurt sound for the animation, the server sent the death sound instead (measured: every "missing" hurt
     * sound next to you was a killing blow) – so any "game.player." sound there counts.
     */
    void playerSound(Entity player, String name, float volume, float pitch, long timeUs, Ahead ahead) {
        if (name == null || name.isEmpty()) return;
        String like = name.startsWith("game.player.") ? "game.player." : name;
        play(name, player.x, player.y, player.z, volume, pitch, like, 2.5, timeUs, ahead);
    }

    /** Minecraft's own arrow hit a block on the client ({@code ArrowEntity.tick}: "random.bowhit"). */
    void entitySound(Entity entity, String name, float volume, float pitch, long timeUs, Ahead ahead) {
        if (!(entity instanceof ArrowEntity) || !"random.bowhit".equals(name)) return;
        play(name, entity.x, entity.y, entity.z, volume, pitch, "random.bowhit", 4.0, timeUs, ahead);
    }

    /**
     * Something appeared (Spawn Object): an arrow (type 60, data = the shooter), a fishing hook (90, data = the
     * owner), something thrown (snowball 61, egg 62, ender pearl 65, splash potion 73, bottle o' enchanting 75) or
     * lit TNT (50). {@code sound}: make sounds (else only remember the hook's owner).
     */
    void objectSpawned(AddEntityS2CPacket spawn, int selfId, boolean sound, long timeUs, Ahead ahead) {
        ClientWorld world = mc.world;
        if (world == null) return;
        int type = spawn.getType();
        if (type == 90) {
            if (hooks.size() > 256) hooks.clear();
            hooks.put(spawn.getId(), spawn.getData());
        }
        if (!sound) return;
        double x = spawn.getX() / 32.0, y = spawn.getY() / 32.0, z = spawn.getZ() / 32.0;
        switch (type) {
            case 60 -> arrowSpawned(spawn, selfId, timeUs, ahead);
            case 90 -> {
                Entity owner = world.getEntity(spawn.getData());
                if (owner instanceof PlayerEntity && spawn.getData() != selfId) throwSound(owner, timeUs, ahead);
            }
            case 61, 62, 65, 73, 75 -> {
                PlayerEntity thrower = nearestPlayer(world, x, y, z, 2.5, selfId, Long.MIN_VALUE);
                if (thrower != null) throwSound(thrower, timeUs, ahead);
            }
            case 50 -> {
                PlayerEntity placer = nearestPlayer(world, x, y, z, REACH, selfId, timeUs);
                if (placer == null) return; // lit by an explosion or redstone: no player made it
                Block.Sounds s = Blocks.TNT.sounds;
                play(s.getPlaceSound(), x, y, z, (s.getVolume() + 1.0F) / 2.0F, s.getPitch() * 0.8F, "dig.", 1.5, timeUs, ahead);
                play("game.tnt.primed", x, y, z, 1.0F, 1.0F, "game.tnt", 3.0, timeUs, ahead);
            }
            default -> { }
        }
    }

    /** Entities are about to go (Destroy Entities): a fishing hook whose owner still holds the rod was reeled in. */
    void removing(int[] ids, int selfId, boolean sound, long timeUs, Ahead ahead) {
        ClientWorld world = mc.world;
        if (world == null || ids == null) return;
        for (int id : ids) {
            Integer owner = hooks.remove(id);
            if (owner == null || !sound || owner == selfId) continue;
            Entity e = world.getEntity(owner);
            if (e instanceof PlayerEntity p && holds(p, FishingRodItem.class)) throwSound(p, timeUs, ahead);
        }
    }

    /** Someone picked something up (Collect Item) – before the item disappears. */
    void pickedUp(int itemId, int collectorId, int selfId, long timeUs, Ahead ahead) {
        ClientWorld world = mc.world;
        if (world == null || collectorId == selfId) return;
        Entity item = world.getEntity(itemId), collector = world.getEntity(collectorId);
        if (!(collector instanceof PlayerEntity) || item == null) return;
        if (item instanceof ExperienceOrbEntity) {
            float pitch = 0.5F * ((random.nextFloat() - random.nextFloat()) * 0.7F + 1.8F);
            play("random.orb", collector.x, collector.y, collector.z, 0.1F, pitch, "random.orb", 3.0, timeUs, ahead);
        } else if (item instanceof ItemEntity || item instanceof ArrowEntity) {
            float pitch = ((random.nextFloat() - random.nextFloat()) * 0.7F + 1.0F) * 2.0F;
            play("random.pop", collector.x, collector.y, collector.z, 0.2F, pitch, "random.pop", 3.0, timeUs, ahead);
        }
    }

    /** A Block Event: for chests the number of players looking in. */
    void blockEvent(BlockEventS2CPacket event, boolean sound, long timeUs, Ahead ahead) {
        Block block = event.getBlock();
        if (!(block instanceof ChestBlock) && !(block instanceof EnderChestBlock) || event.getType() != 1) return;
        BlockPos pos = event.getPos();
        int before = chests.getOrDefault(pos, 0), now = event.getData();
        if (chests.size() > 256) chests.clear();
        chests.put(pos, now);
        if (!sound) return;
        double x = pos.getX() + 0.5, y = pos.getY() + 0.5, z = pos.getZ() + 0.5;
        float pitch = random.nextFloat() * 0.1F + 0.9F;
        if (before == 0 && now > 0) play("random.chestopen", x, y, z, 0.5F, pitch, "random.chest", 1.5, timeUs, ahead);
        else if (before > 0 && now == 0) {
            later.add(new Later(timeUs + CHEST_CLOSE_US, "random.chestclosed", x, y, z, 0.5F, pitch, "random.chest", 1.5));
        }
    }

    /**
     * Every tick of the replay's world while far sounds are made: sounds that are due, the burp of players who ate
     * up, landing after a fall.
     */
    void tick(int selfId, long timeUs, Ahead ahead) {
        ClientWorld world = mc.world;
        if (world == null) return;
        for (Iterator<Later> it = later.iterator(); it.hasNext(); ) {
            Later l = it.next();
            if (l.dueUs() > timeUs) continue;
            it.remove();
            if (timeUs - l.dueUs() < 1_000_000L) {
                play(l.name(), l.x(), l.y(), l.z(), l.volume(), l.pitch(), l.like(), l.radius(), timeUs, ahead);
            }
        }
        for (PlayerEntity e : world.players) {
            if (e == mc.player || e.removed || e.getNetworkId() == selfId) continue;
            Body b = bodies.get(e.getNetworkId());
            if (b == null) {
                b = new Body();
                b.y = e.y;
                b.onGround = e.onGround;
                bodies.put(e.getNetworkId(), b);
                continue;
            }
            // burp: ItemFood.onItemUseFinish after eating up (the server's sound)
            ItemStack using = e.hasItemInUse() ? e.getItemInUse() : null;
            boolean food = using != null && using.getItem() instanceof FoodItem;
            if (food) b.eatTicks++;
            else {
                if (b.eating && b.eatTicks >= EAT_TICKS) {
                    play("random.burp", e.x, e.y, e.z, 0.5F, random.nextFloat() * 0.1F + 0.9F, "random.burp", 3.0, timeUs,
                        ahead);
                }
                b.eatTicks = 0;
            }
            b.eating = food;
            // landing: LivingEntity.fall – the fall sound and the block landed on (from 4 blocks)
            double dy = e.y - b.y;
            b.y = e.y;
            if (Math.abs(dy) > 8) b.fall = 0; // teleported
            else if (!e.onGround && dy < 0) b.fall -= (float) dy;
            if (e.onGround) {
                if (!b.onGround) landed(world, e, b.fall, timeUs, ahead);
                b.fall = 0;
            }
            b.onGround = e.onGround;
        }
        if (bodies.size() > 256) bodies.clear();
    }

    /** A footstep of another player on a server that sends footsteps (only where the recording has none). */
    void step(PlayerEntity e, String name, float volume, float pitch, long timeUs, Ahead ahead) {
        play(name, e.x, e.y, e.z, volume, pitch, "step.", 2.5, timeUs, ahead);
    }

    private void landed(ClientWorld world, PlayerEntity e, float distance, long timeUs, Ahead ahead) {
        int damage = (int) Math.ceil(distance - 3.0F);
        if (damage <= 0) return;
        play(damage > 4 ? "game.player.hurt.fall.big" : "game.player.hurt.fall.small", e.x, e.y, e.z, 1.0F, 1.0F,
            "game.player.hurt.fall", 3.0, timeUs, ahead);
        Block block = world.getBlockState(new BlockPos((int) Math.floor(e.x), (int) Math.floor(e.y - 0.2),
            (int) Math.floor(e.z))).getBlock();
        if (block.getMaterial() != Material.AIR) {
            Block.Sounds s = block.sounds;
            play(s.getStepSound(), e.x, e.y, e.z, s.getVolume() * 0.5F, s.getPitch() * 0.75F, "step.", 3.0, timeUs, ahead);
        }
    }

    /** An arrow appeared (Spawn Object type 60, data = the shooter's id). */
    private void arrowSpawned(AddEntityS2CPacket arrow, int selfId, long timeUs, Ahead ahead) {
        if (arrow.getData() == selfId || mc.world == null) return;
        Entity shooter = mc.world.getEntity(arrow.getData());
        if (!(shooter instanceof PlayerEntity)) return;
        double vx = arrow.getVelocityX() / 8000.0, vy = arrow.getVelocityY() / 8000.0, vz = arrow.getVelocityZ() / 8000.0;
        float pitch = SoundGaps.bowPitch(Math.sqrt(vx * vx + vy * vy + vz * vz), random.nextFloat());
        play("random.bow", shooter.x, shooter.y, shooter.z, 1.0F, pitch, "random.bow", 3.0, timeUs, ahead);
    }

    /** Throwing something or the fishing rod ({@code FishingRodItem}, {@code SnowballItem} …): "random.bow", 0.5. */
    private void throwSound(Entity thrower, long timeUs, Ahead ahead) {
        float pitch = 0.4F / (random.nextFloat() * 0.4F + 0.8F);
        play("random.bow", thrower.x, thrower.y, thrower.z, 0.5F, pitch, "random.bow", 3.0, timeUs, ahead);
    }

    /**
     * A block changed from {@code before} to what the world has now: placed (a block or fire appeared next to a
     * player who swung within reach a moment before with something to place in hand) or broken (it became air with
     * another player's cracks on it, or next to another player who just swung).
     */
    void blockChanged(BlockPos pos, BlockState before, int selfId, long timeUs, Ahead ahead) {
        ClientWorld world = mc.world;
        if (world == null) return;
        Material was = before.getBlock().getMaterial();
        Block block = world.getBlockState(pos).getBlock();
        Material m = block.getMaterial();
        double x = pos.getX() + 0.5, y = pos.getY() + 0.5, z = pos.getZ() + 0.5;
        if (was != Material.AIR && !was.isLiquid() && m == Material.AIR) {
            broken(world, pos, before, selfId, timeUs, ahead);
            return;
        }
        if (was != Material.AIR && !was.isLiquid()) return;
        if (m == Material.AIR || m.isLiquid() || m == Material.PORTAL) return; // no place sound
        PlayerEntity placer = null;
        for (Map.Entry<Integer, Long> s : swings.entrySet()) {
            if (timeUs - s.getValue() > SWING_US || timeUs < s.getValue()) continue;
            Entity e = world.getEntity(s.getKey());
            if (!(e instanceof PlayerEntity p)) continue;
            double dx = e.x - x, dy = e.y + 1.62 - y, dz = e.z - z;
            if (dx * dx + dy * dy + dz * dz > REACH * REACH) continue;
            if (s.getKey() == selfId) return; // you might have placed it: yours is in the recording
            // a block in hand: blocks that come back after a refused break (Bridge) are no placements – measured
            ItemStack held = p.getItemInHand();
            if (held == null) continue;
            Item item = held.getItem();
            if (m == Material.FIRE ? item instanceof FlintAndSteelItem || item instanceof FireChargeItem
                : item instanceof BlockItem) placer = p;
        }
        if (placer == null) return;
        if (m == Material.FIRE) {
            if (holds(placer, FireChargeItem.class)) {
                play("mob.ghast.fireball", x, y, z, 1.0F, (random.nextFloat() - random.nextFloat()) * 0.2F + 1.0F,
                    "mob.ghast.fireball", 1.5, timeUs, ahead);
            } else {
                play("fire.ignite", x, y, z, 1.0F, random.nextFloat() * 0.4F + 0.8F, "fire.ignite", 1.5, timeUs, ahead);
            }
            return;
        }
        Block.Sounds s = block.sounds;
        play(s.getPlaceSound(), x, y, z, (s.getVolume() + 1.0F) / 2.0F, s.getPitch() * 0.8F, null, 1.5, timeUs, ahead);
    }

    /** {@code WorldRenderer} for World Event 2001: the block's break sound, volume (v+1)/2, pitch × 0.8. */
    private void broken(ClientWorld world, BlockPos pos, BlockState before, int selfId, long timeUs, Ahead ahead) {
        double x = pos.getX() + 0.5, y = pos.getY() + 0.5, z = pos.getZ() + 0.5;
        long[] crack = cracks.remove(pos);
        boolean byOther = crack != null && timeUs - crack[1] <= CRACKS_US && timeUs >= crack[1] && crack[0] != selfId;
        if (!byOther) {
            Entity self = world.getEntity(selfId);
            if (self != null && near(self, x, y, z, 6.0)) return; // maybe yours: your own breaking is recorded
            for (Map.Entry<Integer, Long> s : swings.entrySet()) {
                if (s.getKey() == selfId || timeUs - s.getValue() > SWING_US || timeUs < s.getValue()) continue;
                Entity e = world.getEntity(s.getKey());
                if (e instanceof PlayerEntity && near(e, x, y, z, REACH)) byOther = true;
            }
        }
        if (!byOther) return;
        Block.Sounds s = before.getBlock().sounds;
        play(s.getBreakSound(), x, y, z, (s.getVolume() + 1.0F) / 2.0F, s.getPitch() * 0.8F, "dig.", 1.5, timeUs, ahead);
    }

    /**
     * The player nearest to x/y/z whose eyes are within {@code reach} – only one who swung shortly before
     * {@code swungByUs} unless that is {@code Long.MIN_VALUE}. Null if there is none or it is you.
     */
    private PlayerEntity nearestPlayer(ClientWorld world, double x, double y, double z, double reach, int selfId,
                                       long swungByUs) {
        PlayerEntity best = null;
        double bestD = reach * reach;
        for (PlayerEntity p : world.players) {
            if (p == mc.player || p.removed) continue;
            double dx = p.x - x, dy = p.y + 1.62 - y, dz = p.z - z, d = dx * dx + dy * dy + dz * dz;
            if (d > bestD) continue;
            if (swungByUs != Long.MIN_VALUE) {
                Long t = swings.get(p.getNetworkId());
                if (t == null || swungByUs - t > SWING_US || swungByUs < t) continue;
            }
            best = p;
            bestD = d;
        }
        return best == null || best.getNetworkId() == selfId ? null : best;
    }

    private static boolean near(Entity e, double x, double y, double z, double reach) {
        double dx = e.x - x, dy = e.y + 1.62 - y, dz = e.z - z;
        return dx * dx + dy * dy + dz * dz <= reach * reach;
    }

    private static boolean holds(PlayerEntity p, Class<? extends Item> type) {
        ItemStack held = p.getItemInHand();
        return held != null && type.isInstance(held.getItem());
    }

    /**
     * Plays the sound unless the recording has it: {@code like} = name (prefix) of the recorded one, null = any
     * sound at that place.
     */
    private void play(String name, double x, double y, double z, float volume, float pitch, String like, double radius,
                      long timeUs, Ahead ahead) {
        if (mc.world == null || name == null) return;
        if (gaps.heard(timeUs, like, x, y, z, radius, BEFORE_US, AFTER_US, ahead.sounds(timeUs + AFTER_US))) {
            skipped++;
            return;
        }
        made++;
        mc.world.playSound(x, y, z, name, volume, pitch, false);
    }
}
