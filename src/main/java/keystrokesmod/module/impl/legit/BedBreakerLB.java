package keystrokesmod.module.impl.legit;

import keystrokesmod.event.player.PreUpdateEvent;
import keystrokesmod.eventbus.annotations.EventListener;
import keystrokesmod.module.Module;
import keystrokesmod.module.impl.other.SlotHandler;
import keystrokesmod.module.impl.other.anticheats.utils.world.PlayerRotation;
import keystrokesmod.module.setting.impl.ButtonSetting;
import keystrokesmod.module.setting.impl.SliderSetting;
import keystrokesmod.script.classes.Vec3;
import keystrokesmod.utility.BlockUtils;
import keystrokesmod.utility.Utils;
import keystrokesmod.utility.aim.AimSimulator;
import net.minecraft.block.Block;
import net.minecraft.block.BlockBed;
import net.minecraft.block.properties.IProperty;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.network.play.client.C07PacketPlayerDigging;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.MathHelper;
import net.minecraft.util.MovingObjectPosition;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

public class BedBreakerLB extends Module {
    private final SliderSetting range;
    private final SliderSetting aimSpeed;
    private final SliderSetting accuracy;
    private final SliderSetting breakSpeed;
    private final ButtonSetting autoSwitch;
    private final ButtonSetting autoPath;

    private BlockPos bedFoot;
    private BlockPos currentTarget;
    private EnumFacing currentFace = EnumFacing.UP;
    private Vec3 currentAimPoint;
    private double breakProgress;
    private boolean digging;
    private int lastSlot = -1;
    private long lastScan;

    public BedBreakerLB() {
        super("BedBreakerLB", category.world, "Path mines beds: traces a direct line to the bed, aims and breaks blocking blocks first, then breaks the bed.");
        this.registerSetting(range = new SliderSetting("Range", 4.5, 3.0, 6.0, 0.1));
        this.registerSetting(aimSpeed = new SliderSetting("Aim speed", 30, 1, 180, 1, "Head movement speed"));
        this.registerSetting(accuracy = new SliderSetting("Accuracy", 4, 1, 30, 1, "Degrees before breaking"));
        this.registerSetting(breakSpeed = new SliderSetting("Break speed", 1, 0.5, 2, 0.01, "x"));
        this.registerSetting(autoSwitch = new ButtonSetting("Auto switch tool", true));
        this.registerSetting(autoPath = new ButtonSetting("Path mine defenses", true));
    }

    @Override
    public void onDisable() {
        stopDigging(true);
        bedFoot = null;
        currentTarget = null;
        currentFace = EnumFacing.UP;
        currentAimPoint = null;
        lastSlot = -1;
        breakProgress = 0;
    }

    @Override
    public String getInfo() {
        if (currentTarget == null) {
            return "No target";
        }
        return BlockUtils.getBlock(currentTarget) instanceof BlockBed ? "Bed" : "Path";
    }

    @EventListener
    public void onPreUpdate(PreUpdateEvent event) {
        if (!Utils.nullCheck() || mc.currentScreen != null) {
            return;
        }

        final double maxRange = range.getInput();

        if (bedFoot == null || !isValidBed(bedFoot, maxRange)) {
            if (System.currentTimeMillis() - lastScan >= 150) {
                lastScan = System.currentTimeMillis();
                bedFoot = findNearestBed(maxRange);
            }
            if (bedFoot == null) {
                stopDigging(true);
                currentTarget = null;
                currentAimPoint = null;
                return;
            }
        }

        TargetInfo target = pickPathTarget(maxRange);
        if (target == null || BlockUtils.replaceable(target.pos)) {
            if (!isValidBed(bedFoot, maxRange)) {
                bedFoot = null;
            }
            stopDigging(true);
            currentTarget = null;
            currentAimPoint = null;
            return;
        }

        if (currentTarget == null || !currentTarget.equals(target.pos)) {
            stopDigging(true);
            currentTarget = target.pos;
        }
        currentFace = target.face;
        currentAimPoint = target.aimPoint;

        float breakYaw = PlayerRotation.getYaw(currentAimPoint);
        float breakPitch = PlayerRotation.getPitch(currentAimPoint);

        mc.thePlayer.rotationYaw = AimSimulator.rotMove(breakYaw, mc.thePlayer.rotationYaw, aimSpeed.getInput());
        mc.thePlayer.rotationPitch = AimSimulator.rotMove(breakPitch, mc.thePlayer.rotationPitch, aimSpeed.getInput());

        double yawDiff = MathHelper.wrapAngleTo180_float(mc.thePlayer.rotationYaw - breakYaw);
        double pitchDiff = mc.thePlayer.rotationPitch - breakPitch;
        if (Math.abs(yawDiff) > accuracy.getInput() || Math.abs(pitchDiff) > accuracy.getInput()) {
            return;
        }

        if (autoSwitch.isToggled()) {
            int tool = Utils.getTool(BlockUtils.getBlock(currentTarget));
            if (tool != -1 && tool != mc.thePlayer.inventory.currentItem) {
                if (lastSlot == -1) {
                    lastSlot = mc.thePlayer.inventory.currentItem;
                }
                SlotHandler.setCurrentSlot(tool);
            }
        }

        mine(currentTarget, currentFace);
    }

    private void mine(@NotNull BlockPos pos, @NotNull EnumFacing face) {
        mc.thePlayer.swingItem();

        if (!digging) {
            mc.thePlayer.sendQueue.addToSendQueue(
                    new C07PacketPlayerDigging(C07PacketPlayerDigging.Action.START_DESTROY_BLOCK, pos, face)
            );
            digging = true;
            breakProgress = 0;
        }

        Block block = BlockUtils.getBlock(pos);
        ItemStack held = SlotHandler.getHeldItem();
        double step = BlockUtils.getBlockHardness(block, held, false, false) * breakSpeed.getInput();
        breakProgress += step;

        if (breakProgress >= 1.0) {
            mc.thePlayer.sendQueue.addToSendQueue(
                    new C07PacketPlayerDigging(C07PacketPlayerDigging.Action.STOP_DESTROY_BLOCK, pos, face)
            );
            mc.playerController.onPlayerDestroyBlock(pos, face);
            digging = false;
            breakProgress = 0;
            currentTarget = null;
            currentAimPoint = null;
            restoreSlot();
        }
    }

    private void stopDigging(boolean abort) {
        if (digging && currentTarget != null) {
            C07PacketPlayerDigging.Action action = abort
                    ? C07PacketPlayerDigging.Action.ABORT_DESTROY_BLOCK
                    : C07PacketPlayerDigging.Action.STOP_DESTROY_BLOCK;
            mc.thePlayer.sendQueue.addToSendQueue(new C07PacketPlayerDigging(action, currentTarget, currentFace));
        }
        digging = false;
        breakProgress = 0;
        restoreSlot();
    }

    private void restoreSlot() {
        if (lastSlot != -1) {
            SlotHandler.setCurrentSlot(lastSlot);
            lastSlot = -1;
        }
    }

    private boolean isValidBed(@Nullable BlockPos foot, double maxRange) {
        if (foot == null || !(BlockUtils.getBlock(foot) instanceof BlockBed)) {
            return false;
        }
        Vec3 eye = Utils.getEyePos();
        if (eye.distanceTo(bedCenter(foot)) <= maxRange + 1.0) {
            return true;
        }
        BlockPos head = getBedHead(foot);
        return head != null && eye.distanceTo(bedCenter(head)) <= maxRange + 1.0;
    }

    /**
     * Picks the single next block to break along the direct ray from the player's eyes to the bed.
     * Prefers an unobstructed bed part if either foot or head is directly visible.
     */
    private @Nullable TargetInfo pickPathTarget(double maxRange) {
        if (bedFoot == null) {
            return null;
        }

        BlockPos bedHead = getBedHead(bedFoot);
        Vec3 eye = Utils.getEyePos();

        TargetInfo directBed = null;
        TargetInfo pathBlocker = null;
        double bestBedDist = Double.MAX_VALUE;
        double bestBlockerDist = Double.MAX_VALUE;

        BlockPos[] parts = bedHead != null ? new BlockPos[]{bedFoot, bedHead} : new BlockPos[]{bedFoot};
        for (BlockPos part : parts) {
            if (!(BlockUtils.getBlock(part) instanceof BlockBed)) {
                continue;
            }
            Vec3 center = bedCenter(part);
            double distToBed = eye.distanceTo(center);
            if (distToBed > maxRange + 1.0) {
                continue;
            }

            if (!autoPath.isToggled()) {
                if (distToBed < bestBedDist) {
                    bestBedDist = distToBed;
                    directBed = new TargetInfo(part, bestFacing(eye, center), center);
                }
                continue;
            }

            MovingObjectPosition mop = mc.theWorld.rayTraceBlocks(eye.toVec3(), center.toVec3(), false, true, false);
            if (mop == null || mop.typeOfHit != MovingObjectPosition.MovingObjectType.BLOCK) {
                // Nothing blocking the line to this bed part.
                if (distToBed < bestBedDist) {
                    bestBedDist = distToBed;
                    directBed = new TargetInfo(part, bestFacing(eye, center), center);
                }
                continue;
            }

            BlockPos hitPos = mop.getBlockPos();
            EnumFacing hitFace = mop.sideHit != null ? mop.sideHit : EnumFacing.UP;
            Vec3 hitAim = mop.hitVec != null ? new Vec3(mop.hitVec) : blockCenter(hitPos);

            if (hitPos.equals(bedFoot) || (bedHead != null && hitPos.equals(bedHead))) {
                // Direct line of sight to the bed itself.
                if (distToBed < bestBedDist) {
                    bestBedDist = distToBed;
                    directBed = new TargetInfo(hitPos, hitFace, hitAim);
                }
            } else if (!BlockUtils.replaceable(hitPos) && eye.distanceTo(blockCenter(hitPos)) <= maxRange) {
                // Single blocking defense block on the direct path to the bed.
                double distToBlocker = eye.distanceTo(hitAim);
                if (distToBlocker < bestBlockerDist) {
                    bestBlockerDist = distToBlocker;
                    pathBlocker = new TargetInfo(hitPos, hitFace, hitAim);
                }
            }
        }

        // If either part of the bed is directly visible, break the bed right away.
        return directBed != null ? directBed : pathBlocker;
    }

    private static @NotNull Vec3 bedCenter(@NotNull BlockPos pos) {
        return new Vec3(pos.getX() + 0.5, pos.getY() + 0.3, pos.getZ() + 0.5);
    }

    private static @NotNull Vec3 blockCenter(@NotNull BlockPos pos) {
        return new Vec3(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
    }

    private static @NotNull EnumFacing bestFacing(@NotNull Vec3 eye, @NotNull Vec3 target) {
        double dx = eye.x - target.x;
        double dy = eye.y - target.y;
        double dz = eye.z - target.z;
        double ax = Math.abs(dx);
        double ay = Math.abs(dy);
        double az = Math.abs(dz);
        if (ay >= ax && ay >= az) {
            return dy >= 0 ? EnumFacing.UP : EnumFacing.DOWN;
        }
        if (ax >= az) {
            return dx >= 0 ? EnumFacing.EAST : EnumFacing.WEST;
        }
        return dz >= 0 ? EnumFacing.SOUTH : EnumFacing.NORTH;
    }

    private @Nullable BlockPos getBedHead(BlockPos foot) {
        IBlockState state = mc.theWorld.getBlockState(foot);
        if (state.getBlock() != Blocks.bed || state.getValue((IProperty<?>) BlockBed.PART) != BlockBed.EnumPartType.FOOT) {
            return null;
        }
        return foot.offset((EnumFacing) state.getValue((IProperty<?>) BlockBed.FACING));
    }

    private @Nullable BlockPos findNearestBed(double maxRange) {
        final int r = (int) Math.ceil(maxRange);
        final BlockPos playerPos = mc.thePlayer.getPosition();
        final List<BlockPos> blocks = BlockUtils.getAllInBox(
                playerPos.add(-r, -r, -r),
                playerPos.add(r, r, r)
        );

        final Vec3 eye = Utils.getEyePos();
        BlockPos nearest = null;
        double best = Double.MAX_VALUE;
        for (BlockPos blockPos : blocks) {
            final IBlockState state = mc.theWorld.getBlockState(blockPos);
            if (state.getBlock() == Blocks.bed && state.getValue((IProperty<?>) BlockBed.PART) == BlockBed.EnumPartType.FOOT) {
                double dist = eye.distanceTo(bedCenter(blockPos));
                BlockPos head = getBedHead(blockPos);
                if (head != null) {
                    dist = Math.min(dist, eye.distanceTo(bedCenter(head)));
                }
                if (dist <= maxRange + 1.0 && dist < best) {
                    best = dist;
                    nearest = blockPos;
                }
            }
        }
        return nearest;
    }

    private static final class TargetInfo {
        final BlockPos pos;
        final EnumFacing face;
        final Vec3 aimPoint;

        TargetInfo(BlockPos pos, EnumFacing face, Vec3 aimPoint) {
            this.pos = pos;
            this.face = face;
            this.aimPoint = aimPoint;
        }
    }
}