package keystrokesmod.module.impl.legit;

import keystrokesmod.event.player.PreUpdateEvent;
import keystrokesmod.eventbus.annotations.EventListener;
import keystrokesmod.module.Module;
import keystrokesmod.module.impl.other.RotationHandler;
import keystrokesmod.module.impl.other.SlotHandler;
import keystrokesmod.module.impl.other.anticheats.utils.phys.Vec2;
import keystrokesmod.module.impl.other.anticheats.utils.world.PlayerRotation;
import keystrokesmod.module.impl.world.Scaffold;
import keystrokesmod.module.setting.impl.ButtonSetting;
import keystrokesmod.module.setting.impl.ModeSetting;
import keystrokesmod.module.setting.impl.SliderSetting;
import keystrokesmod.script.classes.Vec3;
import keystrokesmod.utility.BlockUtils;
import keystrokesmod.utility.ContainerUtils;
import keystrokesmod.utility.RotationUtils;
import keystrokesmod.utility.Utils;
import keystrokesmod.utility.aim.AimSimulator;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.MovingObjectPosition;
import org.apache.commons.lang3.tuple.Triple;

import java.util.List;
import java.util.Optional;

public class GigaLB extends Module {
    private final ModeSetting mode = new ModeSetting("Rotation mode", new String[]{"Block", "Strict"}, 0);
    private final SliderSetting aimSpeed = new SliderSetting("Aim speed", 20, 10, 50, 0.5);
    private final ButtonSetting lookView = new ButtonSetting("Look view", false);

    private static final double PLACE_RANGE = 4.5;
    private static final int SEARCH_RADIUS = 5;
    private static final double EDGE_LOOKAHEAD = 0.75;

    private Vec2 rot;
    private BlockPos predictedEdgeCell;
    private int originalSlot = -1;
    private boolean switchedSlot = false;

    public GigaLB() {
        super("GigaLB", category.world,
                "Block clutch with rotation control.");
        this.registerSetting(mode, aimSpeed, lookView);
    }

    @Override
    public void onDisable() {
        // Restore original slot when disabled
        if (switchedSlot && originalSlot >= 0) {
            SlotHandler.setCurrentSlot(originalSlot);
        }
        rot = null;
        predictedEdgeCell = null;
        originalSlot = -1;
        switchedSlot = false;
    }

    @EventListener(priority = 1)
    public void onPreUpdate(PreUpdateEvent event) {
        if (!shouldClutch()) {
            // Clutch done - restore original slot if we switched
            if (switchedSlot && originalSlot >= 0) {
                SlotHandler.setCurrentSlot(originalSlot);
                switchedSlot = false;
                originalSlot = -1;
            }
            rot = null;
            return;
        }

        if (!hasPlaceableBlock(SlotHandler.getHeldItem())) {
            int slot = Scaffold.getSlot();
            if (slot >= 0) {
                // Save original slot before switching
                if (!switchedSlot) {
                    originalSlot = mc.thePlayer.inventory.currentItem;
                    switchedSlot = true;
                }
                SlotHandler.setCurrentSlot(slot);
            }
        }

        ItemStack heldBlock = SlotHandler.getHeldItem();
        if (!hasPlaceableBlock(heldBlock)) {
            rot = null;
            return;
        }

        if (rot == null) {
            rot = new Vec2(RotationHandler.getRotationYaw(), RotationHandler.getRotationPitch());
        }

        final Vec3 eyePos = Utils.getEyePos();
        final BlockPos position = new BlockPos(mc.thePlayer.posX, mc.thePlayer.posY, mc.thePlayer.posZ);
        final BlockPos desiredSupport = predictedEdgeCell != null ? predictedEdgeCell : position.down();
        final Vec3 groundPos = new Vec3(desiredSupport.getX() + 0.5, desiredSupport.getY() + 0.5,
                desiredSupport.getZ() + 0.5);
        final List<BlockPos> blocks = BlockUtils.getAllInBox(
                position.add(-SEARCH_RADIUS, -SEARCH_RADIUS, -SEARCH_RADIUS),
                position.add(SEARCH_RADIUS, 0, SEARCH_RADIUS));

        double minDistance = Double.MAX_VALUE;
        Triple<BlockPos, EnumFacing, Vec3> bestPlace = null;
        for (BlockPos block : blocks) {
            if (!BlockUtils.replaceable(block) || BlockUtils.isSamePos(block, position)
                    || BlockUtils.isSamePos(block, position.up())) {
                continue;
            }

            final Optional<Triple<BlockPos, EnumFacing, Vec3>> optional = RotationUtils.getPlaceSide(block);
            if (!optional.isPresent()) continue;
            final Triple<BlockPos, EnumFacing, Vec3> place = optional.get();

            final double placeDistance = place.getRight().distanceTo(eyePos);
            if (placeDistance > PLACE_RANGE) continue;

            final float yaw = PlayerRotation.getYaw(place.getRight());
            final float pitch = PlayerRotation.getPitch(place.getRight());
            if (isStrict()) {
                MovingObjectPosition hitResult = RotationUtils.rayCast(PLACE_RANGE, yaw, pitch);
                if (hitResult == null || hitResult.getBlockPos() == null
                        || !BlockUtils.isSamePos(hitResult.getBlockPos(), place.getLeft())) {
                    continue;
                }
            }

            final double blockDistance = place.getRight().distanceTo(groundPos);
            if (blockDistance < minDistance) {
                minDistance = blockDistance;
                bestPlace = place;
            }
        }

        if (bestPlace == null) {
            return;
        }

        final BlockPos pos = bestPlace.getLeft();
        final EnumFacing facing = bestPlace.getMiddle();
        final Vec3 hitPos = bestPlace.getRight();

        final float yaw = PlayerRotation.getYaw(hitPos);
        final float pitch = PlayerRotation.getPitch(hitPos);

        if (aimSpeed.getInput() >= aimSpeed.getMax()) {
            rot.x = yaw;
            rot.y = pitch;
        } else {
            rot.x = AimSimulator.rotMove(yaw, rot.x, (float) aimSpeed.getInput());
            rot.y = AimSimulator.rotMove(pitch, rot.y, (float) aimSpeed.getInput());
        }

        RotationHandler.setRotationYaw(rot.x);
        RotationHandler.setRotationPitch(rot.y);
        if (lookView.isToggled()) {
            mc.thePlayer.rotationYaw = rot.x;
            mc.thePlayer.rotationPitch = rot.y;
        }

        if (isStrict()) {
            MovingObjectPosition hitResult = RotationUtils.rayCast(PLACE_RANGE, rot.x, rot.y);
            if (hitResult == null || hitResult.getBlockPos() == null || hitResult.sideHit == null
                    || !BlockUtils.isSamePos(hitResult.getBlockPos(), pos)
                    || hitResult.sideHit != facing) {
                return;
            }
        } else if (!AimSimulator.yawEquals(rot.x, yaw) || !AimSimulator.yawEquals(rot.y, pitch)) {
            return;
        }

        if (mc.playerController.onPlayerRightClick(mc.thePlayer, mc.theWorld, heldBlock, pos, facing, hitPos.toVec3())) {
            mc.thePlayer.swingItem();
            mc.getItemRenderer().resetEquippedProgress();
        }
    }

    private boolean isStrict() {
        return (int) mode.getInput() == 1;
    }

    private boolean shouldClutch() {
        predictedEdgeCell = null;
        if (mc.thePlayer == null || mc.theWorld == null || mc.currentScreen != null
                || !mc.thePlayer.isEntityAlive() || mc.thePlayer.isSpectator()) {
            return false;
        }

        if (mc.thePlayer.onGround) {
            predictedEdgeCell = findUnsupportedStepAhead();
            return predictedEdgeCell != null;
        }

        if (Utils.overVoid()) {
            return true;
        }

        return mc.thePlayer.fallDistance >= 3.0F;
    }

    private BlockPos findUnsupportedStepAhead() {
        final double forward = mc.thePlayer.moveForward;
        final double strafe = mc.thePlayer.moveStrafing;
        final double yaw = Math.toRadians(RotationHandler.getMovementYaw(mc.thePlayer));
        double dx = -Math.sin(yaw) * forward + Math.cos(yaw) * strafe;
        double dz = Math.cos(yaw) * forward + Math.sin(yaw) * strafe;
        final double magnitude = Math.sqrt(dx * dx + dz * dz);
        if (magnitude < 0.01D) return null;

        dx /= magnitude;
        dz /= magnitude;
        final int supportY = (int) Math.floor(mc.thePlayer.posY - 0.01D);
        for (double distance = 0.25D; distance <= EDGE_LOOKAHEAD + 0.001D; distance += 0.25D) {
            final BlockPos supportCell = new BlockPos(mc.thePlayer.posX + dx * distance, supportY,
                    mc.thePlayer.posZ + dz * distance);
            if (BlockUtils.replaceable(supportCell)) {
                return supportCell;
            }
        }
        return null;
    }

    private boolean hasPlaceableBlock(ItemStack item) {
        return item != null && item.getItem() instanceof ItemBlock
                && ContainerUtils.canBePlaced((ItemBlock) item.getItem());
    }
}
