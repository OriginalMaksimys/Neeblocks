package com.maksimys.neeblocks.client;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.maksimys.neeblocks.floatater.FloataterCarrierEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/**
 * Floatater Stage 6: move the local player WITH the carrier, without
 * teleporting or resetting the player's own movement.
 *
 * Requires Stage 5's per-block collision mixin to remain installed.
 * The client predicts the riding offset; the vanilla player packets report
 * the resulting position to the server.  This is a prototype, not complete
 * server-authoritative moving-platform networking.
 */
@EventBusSubscriber(modid = "neeblocks", value = Dist.CLIENT)
public final class FloataterClientRiderSupport {
    // For isolating carry problems. Set false to disable the Stage 6 carry.
    private static final boolean ENABLE_CARRY = true;

    private static final double SHAPE_QUERY_MARGIN = 0.45D;
    private static final double MIN_OVERLAP = 0.025D;
    private static final double FEET_BELOW_TOP = 0.18D;
    private static final double FEET_ABOVE_TOP = 0.13D;
    private static final double JUMPING_UP_THRESHOLD = 0.085D;
    private static final double MAX_SHIFT_PER_TICK = 0.51D;
    // A stair may briefly be between two half-block surfaces while the ship
    // travels under the player. Keep support for at most two such ticks.
    private static final int MAX_STAIR_TRANSITION_TICKS = 2;
    private static final double MAX_TRANSITION_FALL_SPEED = -0.28D;
    // A half-block descent takes roughly four vanilla gravity ticks (0.08,
    // 0.155, 0.23, 0.30). The two-tick UP transition is deliberately untouched.
    private static final int MAX_DESCENDING_STAIR_TICKS = 5;
    private static final double MAX_DESCENDING_FALL_SPEED = -0.48D;

    private static Level trackedLevel;
    private static LocalPlayer trackedPlayer;
    // ClientTickEvent.Post is once per local tick; server time corrections can
    // repeat or jump Level.getGameTime(), so do not use it as our sample clock.
    private static long localSampleTick;
    private record AnchorSample(Vec3 position, long sampleTick) {}

    private static final Map<UUID, AnchorSample> previousAnchors = new HashMap<>();
    private static UUID previousSupportCarrier;
    private static int stairTransitionTicksLeft = 0;
    private static int descendingStairTicksLeft = 0;
    private static boolean previouslyOnStairs = false;
    private static int jumpCarryTicks;
    private static final int MAX_JUMP_CARRY_TICKS = 20;

    private FloataterClientRiderSupport() {}

    private static void clear() {
        previousAnchors.clear();
        previousSupportCarrier = null;
        stairTransitionTicksLeft = 0;
        descendingStairTicksLeft = 0;
        previouslyOnStairs = false;
        localSampleTick = 0L;
        jumpCarryTicks = 0;
    }

    /** Recover a packet backlog atomically with the already-supported rider.
     * This runs before LocalPlayer.tick sends its vanilla movement packet.
     * Normal movement, stairs, sneaking and the Post carry stay unchanged. */
    @SubscribeEvent
    public static void onClientTickPre(ClientTickEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (!ENABLE_CARRY || mc.isPaused() || mc.level == null || player == null
                || trackedPlayer != player || trackedLevel != mc.level
                || previousSupportCarrier == null || player.isSpectator()
                || player.getAbilities().flying || player.isPassenger()) return;
        for (var candidate : mc.level.entitiesForRendering()) {
            if (!(candidate instanceof FloataterCarrierEntity carrier) || !carrier.isAlive()
                    || !carrier.getUUID().equals(previousSupportCarrier)) continue;
            AnchorSample previous = previousAnchors.get(carrier.getUUID());
            Vec3 anchor = carrier.getSmoothRenderPosition(0.0F);
            if (previous == null || previous.sampleTick() != localSampleTick
                    || anchor.distanceToSqr(previous.position()) > 1.0E-8D) return;
            Vec3 recovery = carrier.getClientRecoveryShift();
            if (recovery.lengthSqr() < 1.0E-10D) return;
            AABB box = player.getBoundingBox();
            boolean jumping = !player.onGround() && jumpCarryTicks > 0
                    && jumpCarryTicks < MAX_JUMP_CARRY_TICKS && hasDeckBelow(carrier, box);
            boolean onDeck = standingOnMovingBlock(carrier, box)
                    || carrier.isSteppingOnMovingStairs(box) || carrier.isNearMovingLadder(box)
                    || (previouslyOnStairs && stairTransitionTicksLeft > 0
                        && carrier.isTransitioningAcrossMovingStairs(box))
                    || (previouslyOnStairs && descendingStairTicksLeft > 0
                        && carrier.isDescendingOntoMovingStairs(box));
            // Do not recover a player who has actually jumped off the deck,
            // nor override the vertical reference of a jump on a rising ship.
            if ((!onDeck && !jumping) || (jumping && Math.abs(recovery.y) > 1.0E-8D)) return;
            if (!clearStationaryPath(mc.level, player, carrier, recovery)) return;
            carrier.applyClientRecoveryShift(recovery);
            Vec3 corrected = carrier.getSmoothRenderPosition(0.0F);
            Vec3 applied = corrected.subtract(anchor);
            player.setPos(player.getX() + applied.x, player.getY() + applied.y,
                    player.getZ() + applied.z);
            // The Post handler must count only the next ordinary step.
            previousAnchors.put(carrier.getUUID(), new AnchorSample(corrected, localSampleTick));
            return;
        }
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        Level level = mc.level;
        LocalPlayer player = mc.player;

        if (trackedLevel != level || trackedPlayer != player) {
            trackedLevel = level;
            trackedPlayer = player;
            clear();
        }
        if (level == null || player == null || player.isSpectator()
                || player.getAbilities().flying || player.isPassenger()) {
            clear();
            return;
        }

        long tick = ++localSampleTick;

        AABB playerBox = player.getBoundingBox();
        Set<UUID> seen = new HashSet<>();
        FloataterCarrierEntity supportingCarrier = null;
        Vec3 supportingShift = Vec3.ZERO;
        boolean onMovingLadder = false;
        boolean onMovingStairs = false;
        boolean supportedOnSolidTop = false;
        boolean airborneCarry = false;
        boolean usedStairTransition = false;
        boolean usedDescentTransition = false;
        boolean directStairSupport = false;
        long selectedSampleGap = 1L;

        // Iterate entities already tracked by the client. A spatial query
        // around the tiny carrier hitbox misses players on the far end of a
        // 160-block platform, while a 320-block query every tick is costly.
        for (net.minecraft.world.entity.Entity candidate : mc.level.entitiesForRendering()) {
            if (!(candidate instanceof FloataterCarrierEntity carrier) || !carrier.isAlive()) continue;

            UUID id = carrier.getUUID();
            seen.add(id);

            // Use exactly the same predicted anchor as Stage 5 collisions.
            // Never use the Floatater block's position or the entity's small
            // registration hitbox as a destination for the player's position.
            Vec3 currentAnchor = carrier.getSmoothRenderPosition(0.0F);
            AnchorSample previous = previousAnchors.put(id, new AnchorSample(currentAnchor, tick));
            if (!ENABLE_CARRY) continue;
            long sampleGap = previous == null ? 1L : tick - previous.sampleTick();
            if (sampleGap < 1 || sampleGap > 3) continue;
            Vec3 shift = previous == null ? Vec3.ZERO : currentAnchor.subtract(previous.position());
            double maxExpectedShift = MAX_SHIFT_PER_TICK * sampleGap + 1.0E-6D;
            if (shift.lengthSqr() > maxExpectedShift * maxExpectedShift) continue;
            // A stalled carrier still supports the rider. Keep checking its
            // deck when displacement is zero instead of losing support history.
            if (supportingCarrier != null && !id.equals(previousSupportCarrier)) continue;

            // Post-vanilla player coordinates belong to the PRE-carry frame;
            // the collision shapes already belong to the moved carrier frame.
            // Compare both the current feet and where they will be AFTER the
            // missing carrier displacement. This is a spatial comparison, not
            // an unconditional "magnet" dragging an airborne player along.
            boolean sameCarrier = id.equals(previousSupportCarrier);
            AABB afterCarryBox = playerBox.move(shift);
            boolean climbing = carrier.isNearMovingLadder(playerBox);
            boolean solidTop = standingOnMovingBlock(carrier, playerBox);
            boolean touchingStair = carrier.isSteppingOnMovingStairs(playerBox);
            boolean risingStair = sameCarrier && player.onGround()
                    && carrier.isRisingOntoMovingStairs(playerBox);

            boolean projectedLadder = sameCarrier
                    && carrier.isNearMovingLadder(afterCarryBox);
            boolean projectedSolidTop = sameCarrier
                    && standingOnMovingBlock(carrier, afterCarryBox);
            boolean projectedStair = sameCarrier
                    && (carrier.isSteppingOnMovingStairs(afterCarryBox)
                        || carrier.isRisingOntoMovingStairs(afterCarryBox));

            double speedY = player.getDeltaMovement().y;
            // A jump from this deck retains its horizontal reference frame
            // while the actual deck remains beneath the projected footprint.
            // Do not pull a player back from over the edge or change vertical
            // velocity. Limit the carry to an ordinary jump, not a long fall.
            boolean jumping = !climbing && !projectedLadder && sameCarrier
                    && !player.onGround() && jumpCarryTicks < MAX_JUMP_CARRY_TICKS
                    && (speedY > JUMPING_UP_THRESHOLD || jumpCarryTicks > 0)
                    && hasDeckBelow(carrier, playerBox.move(shift.x, 0.0D, shift.z));
            if (!climbing && !projectedLadder
                    && speedY > JUMPING_UP_THRESHOLD && !jumping) continue;

            boolean stairTransition = sameCarrier
                    && stairTransitionTicksLeft > 0
                    && speedY >= MAX_TRANSITION_FALL_SPEED
                    && carrier.isTransitioningAcrossMovingStairs(afterCarryBox);

            // In a descent, the upper tread can leave the player's feet
            // while the next (lower) tread is still 0.2..0.7 blocks below.
            // Vanilla gravity needs longer than the uphill two-tick bridge.
            // Keep carrying ONLY when the same platform has an actual lower
            // stair tread directly under the projected post-carry footprint.
            // No lower stair => no descent bridging off the edge of the ship.
            boolean descendingStair = sameCarrier
                    && previouslyOnStairs
                    && descendingStairTicksLeft > 0
                    && speedY <= 0.01D
                    && speedY >= MAX_DESCENDING_FALL_SPEED
                    && (carrier.isDescendingOntoMovingStairs(afterCarryBox)
                        || carrier.isCrossingMovingStairDescent(playerBox, afterCarryBox));

            if (climbing || projectedLadder || solidTop || touchingStair
                    || risingStair || projectedSolidTop || projectedStair
                    || stairTransition || descendingStair || jumping) {
                supportingCarrier = carrier;
                supportingShift = jumping ? new Vec3(shift.x, 0.0D, shift.z) : shift;
                airborneCarry = jumping;
                onMovingLadder = climbing || projectedLadder;
                directStairSupport = touchingStair || risingStair || projectedStair;
                onMovingStairs = directStairSupport || stairTransition || descendingStair;
                supportedOnSolidTop = solidTop || projectedSolidTop;
                usedDescentTransition = descendingStair
                        && !directStairSupport && !solidTop && !projectedSolidTop;
                usedStairTransition = stairTransition && !descendingStair
                        && !directStairSupport && !solidTop && !projectedSolidTop;
                selectedSampleGap = sampleGap;
                // Continue sampling all carriers; prefer the previously
                // supporting one if another deck overlaps this one.
            }
        }

        // Remove carrier history only when it leaves the nearby search.
        // Do not accumulate old offsets during chunk unloads / dimension changes.
        previousAnchors.keySet().retainAll(seen);

        if (supportingCarrier == null) {
            previousSupportCarrier = null;
            stairTransitionTicksLeft = 0;
            descendingStairTicksLeft = 0;
            previouslyOnStairs = false;
            jumpCarryTicks = 0;
            return;
        }
        previousSupportCarrier = supportingCarrier.getUUID();
        jumpCarryTicks = airborneCarry ? jumpCarryTicks + 1 : 0;
        if (usedStairTransition) {
            stairTransitionTicksLeft--;
        } else {
            stairTransitionTicksLeft = MAX_STAIR_TRANSITION_TICKS;
        }
        if (directStairSupport) {
            descendingStairTicksLeft = MAX_DESCENDING_STAIR_TICKS;
        } else if (usedDescentTransition) {
            descendingStairTicksLeft--;
        } else if (!onMovingStairs) {
            descendingStairTicksLeft = 0;
        }
        previouslyOnStairs = onMovingStairs;
        if (supportingShift.lengthSqr() < 1.0E-10D) return;

        // WASD, sprint and gravity already ran in vanilla. Preserve the actual
        // grounded flag, and transport the deck component separately instead of
        // calling Entity.move a second time on an unobstructed ordinary deck.
        boolean groundedBeforeCarry = player.onGround();
        double verticalSpeedBeforeCarry = player.getDeltaMovement().y;

        boolean sneakCarry = player.isShiftKeyDown();
        // The extra PISTON move is another vanilla movement pass: it can run
        // auto-step, edge correction, movement bookkeeping and collision pushback.
        // On a supported deck, translate ONLY the carrier component. The player's
        // own walking/velocity already ran this tick, regardless of TPS.
        boolean rigidPlatformCarry = !onMovingLadder
                && (airborneCarry || supportedOnSolidTop || onMovingStairs || selectedSampleGap > 1 || sneakCarry)
                && clearStationaryPath(level, player, supportingCarrier, supportingShift)
                && (onMovingStairs || (!airborneCarry && sneakCarry)
                    || clearOwnDeckDestination(supportingCarrier,player.getBoundingBox().move(supportingShift)));
        if (rigidPlatformCarry) {
            player.setPos(player.getX() + supportingShift.x,
                    player.getY() + supportingShift.y,
                    player.getZ() + supportingShift.z);
        } else if (!airborneCarry && !sneakCarry) {
            player.move(MoverType.PISTON, supportingShift);
        } else {
            // A blocked rigid carry must not run a second sneak/step pass.
            // Vanilla's PISTON path clamps displacement and can move the
            // crouching player backward relative to the deck.
            return;
        }

        // On stairs, don't manufacture grounded state just because a stair CELL
        // is nearby.  Only preserve it if there is a genuine collision top
        // under the player after the carrier has moved. This avoids pushing
        // downhill players through repeated false grounded/auto-step cycles.
        boolean supportedAfter = standingOnMovingBlock(supportingCarrier, player.getBoundingBox());
        if (!airborneCarry && (!rigidPlatformCarry || sneakCarry || !onMovingStairs) && !onMovingLadder && groundedBeforeCarry
                && verticalSpeedBeforeCarry <= 0.0D
                && supportedOnSolidTop && supportedAfter) {
            player.setOnGround(true);
        }
        if (!airborneCarry && !onMovingLadder && (supportedAfter || (onMovingStairs && groundedBeforeCarry))) {
            player.fallDistance = 0.0F;
        }
    }

    private static boolean clearOwnDeckDestination(FloataterCarrierEntity carrier,AABB target) {
        AABB inner = target.deflate(1.0E-5D);
        for (VoxelShape shape : carrier.getMovingCollisionShapes(inner))
            for (AABB box : shape.toAabbs()) if (box.intersects(inner)) return false;
        return true;
    }

    private static boolean clearStationaryPath(Level level, LocalPlayer player, FloataterCarrierEntity support, Vec3 shift) {
        // The regular per-block moving collision Mixin remains unchanged.
        // Check multiple intermediate positions to prevent passing through a
        // real stationary wall when two client samples are merged.
        int segments = Math.max(1, (int) Math.ceil(shift.length() / 0.24D));
        AABB from = player.getBoundingBox();
        for (int i = 1; i <= segments; i++) {
            AABB target = from.move(shift.scale((double) i / segments));
            if (!level.noBlockCollision(player,target)) return false;
            if (level instanceof net.minecraft.client.multiplayer.ClientLevel client) {
                for (var e : client.entitiesForRendering()) {
                    if (e instanceof FloataterCarrierEntity other && other != support && other.isAlive()) {
                        for (var shape : other.getMovingCollisionShapes(target))
                            for (AABB box : shape.toAabbs()) if (box.intersects(target)) return false;
                    }
                }
            }
        }
        return true;
    }

    /** The vanilla movement pass is still in the last sampled deck frame. */
    public static Vec3 pendingDeckShift(LocalPlayer player, FloataterCarrierEntity carrier) {
        if (trackedPlayer != player || trackedLevel != player.level()
                || !carrier.getUUID().equals(previousSupportCarrier)) return Vec3.ZERO;
        AnchorSample previous = previousAnchors.get(carrier.getUUID());
        if (previous == null || previous.sampleTick() != localSampleTick) return Vec3.ZERO;
        Vec3 shift = carrier.getSmoothRenderPosition(0.0F).subtract(previous.position());
        return shift.lengthSqr() <= MAX_SHIFT_PER_TICK * MAX_SHIFT_PER_TICK + 1.0E-6D ? shift : Vec3.ZERO;
    }

    private static boolean hasDeckBelow(FloataterCarrierEntity carrier, AABB playerBox) {
        AABB query = playerBox.expandTowards(0.0D, -1.65D, 0.0D);
        for (VoxelShape shape : carrier.getMovingCollisionShapes(query)) {
            for (AABB box : shape.toAabbs()) {
                double height = playerBox.minY - box.maxY;
                if (height >= -FEET_BELOW_TOP && height <= 1.65D
                        && playerBox.maxX > box.minX + MIN_OVERLAP
                        && playerBox.minX < box.maxX - MIN_OVERLAP
                        && playerBox.maxZ > box.minZ + MIN_OVERLAP
                        && playerBox.minZ < box.maxZ - MIN_OVERLAP) return true;
            }
        }
        return false;
    }

    private static boolean standingOnMovingBlock(FloataterCarrierEntity carrier, AABB playerBox) {
        AABB query = playerBox.inflate(
                SHAPE_QUERY_MARGIN, SHAPE_QUERY_MARGIN, SHAPE_QUERY_MARGIN);
        double feetY = playerBox.minY;

        for (VoxelShape shape : carrier.getMovingCollisionShapes(query)) {
            for (AABB box : shape.toAabbs()) {
                if (playerBox.maxX <= box.minX + MIN_OVERLAP
                        || playerBox.minX >= box.maxX - MIN_OVERLAP
                        || playerBox.maxZ <= box.minZ + MIN_OVERLAP
                        || playerBox.minZ >= box.maxZ - MIN_OVERLAP) {
                    continue;
                }

                // Walkable top surface, NOT a side or the underside of a block.
                double distanceToTop = feetY - box.maxY;
                if (distanceToTop >= -FEET_BELOW_TOP
                        && distanceToTop <= FEET_ABOVE_TOP) {
                    return true;
                }
            }
        }
        return false;
    }
}
