package dev.gamerewind.replay;

import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.block.FenceBlock;
import net.minecraft.block.FenceGateBlock;
import net.minecraft.block.WallBlock;
import net.minecraft.block.material.Material;
import net.minecraft.client.Minecraft;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.entity.living.player.PlayerEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * Sounds a player's own game made for itself and that are therefore not in the recording – played the way
 * Minecraft 1.8.9 makes them (same distances, blocks, volumes, pitches as {@code Entity.move}, {@code playStepSound},
 * {@code LivingEntity.fall} and {@code ClientPlayerInteractionManager.tickBlockMining}):
 * <ul>
 *   <li>footsteps of the other players (heard in their view and in the free camera – unless the server sends
 *       footsteps itself, then they are in the recording already);</li>
 *   <li>the hit sounds while another player mines (from the cracks the server sent), in their view;</li>
 *   <li>the small hit particles while someone mines (every tick, like {@code Minecraft.tickBlockMining} →
 *       {@code ParticleManager.addBlockMiningParticles}), in the miner's view – also for your own mining from
 *       0.5.3 recordings, whose hit sounds are recorded already;</li>
 *   <li>for recordings made before 0.5.3 (own sounds not recorded): your own footsteps and fall sounds.</li>
 * </ul>
 * Client thread, end of every tick while playing. {@link #reset} after every jump.
 */
final class PlayerSounds {
    /** Like vanilla: a mining hit sound every 4 ticks. */
    private static final long MINING_HIT_US = 200_000L;
    /** Cracks that were not updated for this long count as abandoned. */
    private static final long MINING_TIMEOUT_US = 2_000_000L;

    private static final class Walk {
        double x, y, z;
        boolean onGround;
        float moved;
        int nextStep = 1;
        float fall;
    }

    private static final class Mining {
        BlockPos pos;
        long updatedUs;
        long lastHitUs;
        /** The hit sounds are in the recording (own mining since 0.5.3): only particles. */
        boolean soundRecorded;
    }

    /** Plays a footstep of another player if the recording does not have it (FarSounds, 0.9.3). */
    interface FarSteps {
        void step(PlayerEntity e, String name, float volume, float pitch);
    }

    private final Minecraft mc;
    private final Map<Integer, Walk> walks = new HashMap<>();
    private final Map<Integer, Mining> mining = new HashMap<>();

    PlayerSounds(Minecraft mc) {
        this.mc = mc;
    }

    /** After a jump: positions start anew (no sound for the distance jumped), no mining in progress. */
    void reset() {
        walks.clear();
        mining.clear();
    }

    /**
     * A Block Break Animation: someone is mining (stage 0–9) or stopped. {@code soundRecorded}: it is your own
     * (an OWN_EFFECT record, the hit sounds are recorded too).
     */
    void miningProgress(int breakerId, BlockPos pos, int stage, long timeUs, boolean soundRecorded) {
        if (stage < 0 || stage > 9) {
            mining.remove(breakerId);
            return;
        }
        Mining m = mining.computeIfAbsent(breakerId, k -> new Mining());
        if (!pos.equals(m.pos)) m.lastHitUs = timeUs - MINING_HIT_US; // new block: first hit right away
        m.pos = pos;
        m.updatedUs = timeUs;
        m.soundRecorded = soundRecorded;
    }

    /**
     * {@code selfId}: the recording player; {@code ownRecorded}: their own sounds are in the recording;
     * {@code serverSteps}: the server sends footsteps of other players – then {@code far} (if not null) plays those of
     * players too far from you to be in the recording.
     */
    void tick(CameraViews views, int selfId, boolean ownRecorded, boolean serverSteps, FarSteps far, long timeUs) {
        ClientWorld world = mc.world;
        if (world == null) return;
        boolean freecam = views.isFreecam();
        for (PlayerEntity e : world.players) {
            if (e == mc.player || e.removed) continue;
            boolean self = e.getNetworkId() == selfId;
            if (self ? ownRecorded : serverSteps && far == null) {
                walks.remove(e.getNetworkId());
                continue;
            }
            walk(world, e, self, freecam || views.isViewed(e), self ? null : serverSteps ? far : null);
        }
        for (Iterator<Map.Entry<Integer, Mining>> it = mining.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<Integer, Mining> en = it.next();
            Mining m = en.getValue();
            if (timeUs - m.updatedUs > MINING_TIMEOUT_US || timeUs < m.updatedUs) {
                it.remove();
                continue;
            }
            Entity breaker = world.getEntity(en.getKey());
            if (breaker == null || !views.isViewed(breaker)) continue; // only the miner hears and sees these
            Block block = world.getBlockState(m.pos).getBlock();
            if (block.getMaterial() == Material.AIR) continue;
            mc.particleManager.addBlockMiningParticles(m.pos, facingMiner(m.pos, breaker));
            if (m.soundRecorded || timeUs - m.lastHitUs < MINING_HIT_US) continue;
            m.lastHitUs = timeUs;
            Block.Sounds s = block.sounds;
            world.playSound(m.pos.getX() + 0.5, m.pos.getY() + 0.5, m.pos.getZ() + 0.5, s.getStepSound(),
                (s.getVolume() + 1.0F) / 8.0F, s.getPitch() * 0.5F, false);
        }
    }

    /** The side of the block the miner looks at (the one facing their eyes). */
    private static Direction facingMiner(BlockPos pos, Entity miner) {
        return Direction.getNearest((float) (miner.x - (pos.getX() + 0.5)),
            (float) (miner.y + miner.getEyeHeight() - (pos.getY() + 0.5)), (float) (miner.z - (pos.getZ() + 0.5)));
    }

    private void walk(ClientWorld world, PlayerEntity e, boolean self, boolean audible, FarSteps far) {
        Walk w = walks.get(e.getNetworkId());
        if (w == null) {
            w = new Walk();
            w.x = e.x;
            w.y = e.y;
            w.z = e.z;
            w.onGround = e.onGround;
            walks.put(e.getNetworkId(), w);
            return;
        }
        double dx = e.x - w.x, dy = e.y - w.y, dz = e.z - w.z;
        w.x = e.x;
        w.y = e.y;
        w.z = e.z;
        if (dx * dx + dy * dy + dz * dz > 64) { // teleported
            w.fall = 0;
            w.onGround = e.onGround;
            return;
        }
        if (self) { // fall sounds: the server sends them to the others, so only your own are missing
            if (!e.onGround && dy < 0) w.fall -= (float) dy;
            if (e.onGround) {
                if (!w.onGround && audible) landed(world, e, w.fall);
                w.fall = 0;
            }
        }
        w.onGround = e.onGround;
        if (e.abilities.flying || e.vehicle != null || (e.onGround && e.isSneaking())) return;
        w.moved += (float) Math.sqrt(dx * dx + dz * dz) * 0.6F;
        BlockPos pos = new BlockPos(floor(e.x), floor(e.y - 0.2), floor(e.z));
        Block block = world.getBlockState(pos).getBlock();
        if (block.getMaterial() == Material.AIR) {
            Block below = world.getBlockState(pos.down()).getBlock();
            if (below instanceof FenceBlock || below instanceof WallBlock || below instanceof FenceGateBlock) {
                block = below;
                pos = pos.down();
            }
        }
        if (w.moved > w.nextStep && block.getMaterial() != Material.AIR) {
            w.nextStep = (int) w.moved + 1;
            if (audible && !e.isInWater() && !block.getMaterial().isLiquid()) {
                Block.Sounds s = block.sounds;
                if (world.getBlockState(pos.up()).getBlock() == Blocks.SNOW_LAYER) s = Blocks.SNOW_LAYER.sounds;
                if (far != null) far.step(e, s.getStepSound(), s.getVolume() * 0.15F, s.getPitch());
                else world.playSound(e.x, e.y, e.z, s.getStepSound(), s.getVolume() * 0.15F, s.getPitch(), false);
            }
        }
    }

    /** {@code LivingEntity.fall}: fall sound and the sound of the block landed on, from 4 blocks. */
    private static void landed(ClientWorld world, PlayerEntity e, float distance) {
        int damage = (int) Math.ceil(distance - 3.0F);
        if (damage <= 0) return;
        world.playSound(e.x, e.y, e.z, damage > 4 ? "game.player.hurt.fall.big" : "game.player.hurt.fall.small",
            1.0F, 1.0F, false);
        Block block = world.getBlockState(new BlockPos(floor(e.x), floor(e.y - 0.2), floor(e.z))).getBlock();
        if (block.getMaterial() != Material.AIR) {
            Block.Sounds s = block.sounds;
            world.playSound(e.x, e.y, e.z, s.getStepSound(), s.getVolume() * 0.5F, s.getPitch() * 0.75F, false);
        }
    }

    private static int floor(double v) {
        return (int) Math.floor(v);
    }
}
