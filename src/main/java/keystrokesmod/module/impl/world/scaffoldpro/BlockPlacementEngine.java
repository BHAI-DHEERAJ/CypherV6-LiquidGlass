package keystrokesmod.module.impl.world.scaffoldpro;

import keystrokesmod.Client;
import keystrokesmod.event.player.ScaffoldPlaceEvent;
import keystrokesmod.module.impl.other.SlotHandler;
import keystrokesmod.utility.BlockUtils;
import keystrokesmod.utility.ContainerUtils;
import keystrokesmod.utility.PacketUtils;
import keystrokesmod.utility.Utils;
import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.network.play.client.C0APacketAnimation;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Random;

/**
 * Handles valid block detection, closest-face prioritization, next-position
 * prediction, placement timing/delays, block counting, auto-selection, and
 * duplicate placement suppression for ScaffoldPro.
 */
public final class BlockPlacementEngine {
    private static final Minecraft mc = Minecraft.getMinecraft();
    private static final EnumFacing[] HORIZONTAL_FACES = new EnumFacing[]{
            EnumFacing.NORTH, EnumFacing.SOUTH, EnumFacing.EAST, EnumFacing.WEST
    };
    private static final EnumFacing[] ALL_FACES = new EnumFacing[]{
            EnumFacing.UP, EnumFacing.NORTH, EnumFacing.SOUTH, EnumFacing.EAST, EnumFacing.WEST, EnumFacing.DOWN
    };

    private static final double MAX_PLACE_RANGE_SQ = 4.65 * 4.65;
    private static final long DUPLICATE_COOLDOWN_MS = 140L;

    private final Random random = new Random();
    private final Map<BlockPos, Long> recentPlacements = new HashMap<>();

    private long lastPlaceTimeMs = 0L;
    private long nextDelayMs = 0L;
    private int placementsCount = 0;

    // Lightweight per-tick cache to avoid redundant world queries
    private long cachedTick = -1L;
    private double cachedBaseY = Double.NaN;
    private @Nullable PlacementTarget cachedTarget = null;
    private @Nullable BlockPos predictedNextPos = null;

    public void reset() {
        recentPlacements.clear();
        lastPlaceTimeMs = 0L;
        nextDelayMs = 0L;
        placementsCount = 0;
        cachedTick = -1L;
        cachedTarget = null;
        predictedNextPos = null;
    }

    public int getPlacementsCount() {
        return placementsCount;
    }

    public @Nullable BlockPos getPredictedNextPos() {
        return predictedNextPos;
    }

    /**
     * Counts all placeable ItemBlock stacks across the hotbar (slots 0-8).
     */
    public int countHotbarBlocks() {
        if (!Utils.nullCheck()) return 0;
        int total = 0;
        for (int i = 0; i < 9; i++) {
            ItemStack stack = mc.thePlayer.inventory.mainInventory[i];
            if (isValidBlockStack(stack)) {
                total += stack.stackSize;
            }
        }
        return total;
    }

    /**
     * Finds the hotbar slot containing the largest valid block stack, or -1 if none.
     */
    public int findBestBlockSlot() {
        if (!Utils.nullCheck()) return -1;
        int bestSlot = -1;
        int bestCount = 0;
        for (int i = 0; i < 9; i++) {
            ItemStack stack = mc.thePlayer.inventory.mainInventory[i];
            if (isValidBlockStack(stack) && stack.stackSize > bestCount) {
                bestCount = stack.stackSize;
                bestSlot = i;
            }
        }
        return bestSlot;
    }

    public boolean selectBlockSlot(boolean autoSelect) {
        if (!autoSelect) {
            return isValidBlockStack(SlotHandler.getHeldItem());
        }
        int best = findBestBlockSlot();
        if (best == -1) {
            return false;
        }
        SlotHandler.setCurrentSlot(best);
        return true;
    }

    public boolean isValidBlockStack(@Nullable ItemStack stack) {
        return stack != null
                && stack.stackSize > 0
                && stack.getItem() instanceof ItemBlock
                && ContainerUtils.canBePlaced((ItemBlock) stack.getItem());
    }

    /**
     * Finds the best valid PlacementTarget for the current tick, optionally using
     * Keep-Y height locking, forward expand, and downward placement.
     */
    public @Nullable PlacementTarget findTarget(double baseY,
                                                boolean keepY,
                                                boolean downward,
                                                double expand,
                                                boolean preferClosestFace,
                                                boolean diagonalBias) {
        if (!Utils.nullCheck()) return null;

        long tick = mc.theWorld.getTotalWorldTime();
        if (cachedTick == tick && Double.compare(cachedBaseY, baseY) == 0 && cachedTarget != null) {
            if (BlockUtils.replaceable(cachedTarget.getTargetPos())) {
                return cachedTarget;
            }
        }

        cleanupExpiredPlacements();

        double px = mc.thePlayer.posX;
        double py = keepY ? baseY : mc.thePlayer.posY;
        double pz = mc.thePlayer.posZ;

        // Forward expansion offset along player's motion or look direction
        double dirX = mc.thePlayer.motionX;
        double dirZ = mc.thePlayer.motionZ;
        double motionLen = Math.hypot(dirX, dirZ);
        if (motionLen > 0.01) {
            dirX /= motionLen;
            dirZ /= motionLen;
        } else {
            double rad = Math.toRadians(mc.thePlayer.rotationYaw);
            dirX = -Math.sin(rad);
            dirZ = Math.cos(rad);
        }

        double targetX = px + dirX * Math.max(0.0, expand);
        double targetZ = pz + dirZ * Math.max(0.0, expand);
        int blockY = (int) Math.floor(py - 1.0);
        if (downward && mc.gameSettings.keyBindSneak.isKeyDown()) {
            blockY = (int) Math.floor(py - 2.0);
        }

        BlockPos desiredPos = new BlockPos(Math.floor(targetX), blockY, Math.floor(targetZ));
        predictedNextPos = new BlockPos(Math.floor(targetX + dirX * 0.65), blockY, Math.floor(targetZ + dirZ * 0.65));

        PlacementTarget target = resolveTargetAt(desiredPos, preferClosestFace, diagonalBias);

        // Fallback search around the player's footprint when moving fast or bridging diagonally
        if (target == null) {
            double bestDistSq = Double.MAX_VALUE;
            int radius = expand > 0.5 ? 2 : 1;
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (dx == 0 && dz == 0) continue;
                    BlockPos candidate = desiredPos.add(dx, 0, dz);
                    PlacementTarget pt = resolveTargetAt(candidate, preferClosestFace, diagonalBias);
                    if (pt != null && pt.getDistanceSq() < bestDistSq) {
                        bestDistSq = pt.getDistanceSq();
                        target = pt;
                    }
                }
            }
        }

        // Secondary fallback one block lower if player dipped slightly (e.g. descending/telly/downward)
        if (target == null && (downward || !keepY)) {
            BlockPos lowerPos = desiredPos.down();
            target = resolveTargetAt(lowerPos, preferClosestFace, diagonalBias);
        }

        cachedTick = tick;
        cachedBaseY = baseY;
        cachedTarget = target;
        return target;
    }

    /**
     * Resolves a solid neighbor block and EnumFacing that can place into targetPos.
     */
    private @Nullable PlacementTarget resolveTargetAt(BlockPos targetPos,
                                                      boolean preferClosestFace,
                                                      boolean diagonalBias) {
        if (!BlockUtils.replaceable(targetPos)) {
            return null;
        }
        Long lastPlaced = recentPlacements.get(targetPos);
        if (lastPlaced != null && (System.currentTimeMillis() - lastPlaced) < DUPLICATE_COOLDOWN_MS) {
            return null;
        }

        Vec3 eyePos = mc.thePlayer.getPositionEyes(1.0F);
        PlacementTarget best = null;
        double bestScore = Double.MAX_VALUE;

        // First pass: direct solid neighbors adjacent to targetPos
        for (EnumFacing faceFromTarget : ALL_FACES) {
            BlockPos support = targetPos.offset(faceFromTarget);
            if (!isSolidSupport(support)) {
                continue;
            }
            EnumFacing placeFace = faceFromTarget.getOpposite();
            Vec3 hitVec = computeHitVec(support, placeFace, eyePos);
            double distSq = eyePos.squareDistanceTo(hitVec);
            if (distSq > MAX_PLACE_RANGE_SQ) {
                continue;
            }

            double score = preferClosestFace ? distSq : 0.0;
            if (diagonalBias && isHorizontal(placeFace)) {
                // Slightly favor horizontal faces that align with diagonal bridging
                score *= 0.92;
            }
            if (placeFace == EnumFacing.UP) {
                // Slight bonus for vertical support when towering
                score *= 0.96;
            }

            if (best == null || score < bestScore) {
                bestScore = score;
                best = new PlacementTarget(support, targetPos, placeFace, hitVec, distSq);
            }
        }

        return best;
    }

    private boolean isHorizontal(EnumFacing facing) {
        for (EnumFacing h : HORIZONTAL_FACES) {
            if (h == facing) return true;
        }
        return false;
    }

    private boolean isSolidSupport(BlockPos pos) {
        if (BlockUtils.replaceable(pos)) return false;
        Block block = mc.theWorld.getBlockState(pos).getBlock();
        if (block == Blocks.air || block == Blocks.water || block == Blocks.flowing_water
                || block == Blocks.lava || block == Blocks.flowing_lava || block == Blocks.fire) {
            return false;
        }
        return !BlockUtils.isInteractable(block) && block.getMaterial().isSolid();
    }

    /**
     * Computes a realistic hit vector on the chosen face clamped within the block's bounds.
     */
    private Vec3 computeHitVec(BlockPos support, EnumFacing facing, Vec3 eyePos) {
        double hx = support.getX() + 0.5;
        double hy = support.getY() + 0.5;
        double hz = support.getZ() + 0.5;

        double dx = facing.getFrontOffsetX();
        double dy = facing.getFrontOffsetY();
        double dz = facing.getFrontOffsetZ();

        hx += dx * 0.5;
        hy += dy * 0.5;
        hz += dz * 0.5;

        // Bias slightly toward the player's eye position along the tangent axes
        if (dx == 0) hx = clamp(eyePos.xCoord, support.getX() + 0.12, support.getX() + 0.88);
        if (dy == 0) hy = clamp(eyePos.yCoord - 0.5, support.getY() + 0.12, support.getY() + 0.88);
        if (dz == 0) hz = clamp(eyePos.zCoord, support.getZ() + 0.12, support.getZ() + 0.88);

        return new Vec3(hx, hy, hz);
    }

    public boolean canAttemptPlace(double minDelayMs, double maxDelayMs) {
        long now = System.currentTimeMillis();
        return (now - lastPlaceTimeMs) >= nextDelayMs;
    }

    public void scheduleNextDelay(double baseDelayMs, double minDelayMs, double maxDelayMs) {
        double low = Math.max(0.0, Math.min(minDelayMs, maxDelayMs));
        double high = Math.max(low, Math.max(minDelayMs, maxDelayMs));
        double spread = high - low;
        double randomized = spread > 0.5 ? (low + random.nextDouble() * spread) : baseDelayMs;
        this.nextDelayMs = Math.round(Math.max(0.0, randomized));
    }

    /**
     * Executes a validated block placement using Minecraft's PlayerControllerMP.
     */
    public boolean place(PlacementTarget target,
                         boolean swingHand,
                         boolean silentSwing,
                         double baseDelayMs,
                         double minDelayMs,
                         double maxDelayMs) {
        if (!Utils.nullCheck() || target == null) return false;
        ItemStack held = SlotHandler.getHeldItem();
        if (!isValidBlockStack(held)) return false;

        MovingObjectPosition mop = target.toMovingObjectPosition();
        ScaffoldPlaceEvent event = new ScaffoldPlaceEvent(mop, false);
        Client.EVENT_BUS.post(event);
        if (event.isCancelled()) return false;

        mop = event.getHitResult();
        boolean placed = mc.playerController.onPlayerRightClick(
                mc.thePlayer,
                mc.theWorld,
                held,
                mop.getBlockPos(),
                mop.sideHit,
                mop.hitVec
        );

        if (placed) {
            long now = System.currentTimeMillis();
            lastPlaceTimeMs = now;
            scheduleNextDelay(baseDelayMs, minDelayMs, maxDelayMs);
            recentPlacements.put(target.getTargetPos(), now);
            cachedTarget = null;
            placementsCount++;

            if (swingHand) {
                if (silentSwing) {
                    PacketUtils.sendPacket(new C0APacketAnimation());
                } else {
                    mc.thePlayer.swingItem();
                }
            }
            return true;
        }
        return false;
    }

    private void cleanupExpiredPlacements() {
        if (recentPlacements.isEmpty()) return;
        long now = System.currentTimeMillis();
        Iterator<Map.Entry<BlockPos, Long>> it = recentPlacements.entrySet().iterator();
        while (it.hasNext()) {
            if (now - it.next().getValue() > DUPLICATE_COOLDOWN_MS * 2L) {
                it.remove();
            }
        }
    }

    private static double clamp(double v, double min, double max) {
        return v < min ? min : Math.min(v, max);
    }
}
