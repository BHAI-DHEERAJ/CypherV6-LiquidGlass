package keystrokesmod.module.impl.legit;

import keystrokesmod.event.player.PreUpdateEvent;
import keystrokesmod.event.render.Render2DEvent;
import keystrokesmod.eventbus.annotations.EventListener;
import keystrokesmod.module.Module;
import keystrokesmod.module.impl.other.RotationHandler;
import keystrokesmod.module.impl.other.SlotHandler;
import keystrokesmod.module.impl.other.anticheats.utils.world.PlayerRotation;
import keystrokesmod.module.setting.impl.ButtonSetting;
import keystrokesmod.module.setting.impl.SliderSetting;
import keystrokesmod.utility.BlockUtils;
import keystrokesmod.utility.Utils;
import keystrokesmod.utility.font.FontManager;
import keystrokesmod.utility.render.Glass;
import keystrokesmod.utility.render.RenderUtils;
import net.minecraft.block.Block;
import net.minecraft.block.BlockAir;
import net.minecraft.block.BlockLiquid;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.network.play.client.C0APacketAnimation;
import net.minecraft.util.*;
import org.apache.commons.lang3.tuple.Triple;
import org.lwjgl.input.Keyboard;

import java.awt.Color;

/**
 * Legit scaffold module that places blocks while sneaking.
 * Features sneak-based edge detection and natural-looking rotations.
 * Builds in a line pattern while shifting at edges.
 */
public class LegitScaffold extends Module {
    private final SliderSetting sneakEveryBlocks = new SliderSetting("Sneak every", 3, 1, 10, 1, "blocks");
    private final SliderSetting sneakTime = new SliderSetting("Sneak time", 150, 50, 400, 10, "ms");
    private final ButtonSetting rotateDown = new ButtonSetting("Rotate down", true, "Look down while placing");
    private final SliderSetting pitchAmount = new SliderSetting("Pitch amount", 85, 60, 90, 1, "degrees");
    private final ButtonSetting autoSwap = new ButtonSetting("Auto swap", true, "Switch to blocks automatically");
    private final ButtonSetting swing = new ButtonSetting("Swing arm", true);
    private final ButtonSetting safeWalk = new ButtonSetting("Safe walk", true, "Prevent falling off edges");
    private final ButtonSetting showBlockCount = new ButtonSetting("Show block count", true);
    private final SliderSetting minRotationSpeed = new SliderSetting("Min rotation speed", 20, 5, 50, 1, "%");
    private final SliderSetting maxRotationSpeed = new SliderSetting("Max rotation speed", 40, 5, 50, 1, "%");

    private int blocksPlaced = 0;
    private long lastSneakTime = 0;
    private boolean sneaking = false;
    private long sneakEndTime = 0;

    public LegitScaffold() {
        super("LegitScaffold", category.legit, "Sneak-based scaffold with natural rotations.");
        this.registerSetting(sneakEveryBlocks, sneakTime, rotateDown, pitchAmount, autoSwap, swing, 
                safeWalk, showBlockCount, minRotationSpeed, maxRotationSpeed);
    }

    @Override
    public void onEnable() {
        blocksPlaced = 0;
        sneaking = false;
        sneakEndTime = 0;
    }

    @Override
    public void onDisable() {
        releaseSneak();
    }

    @EventListener
    public void onPreUpdate(PreUpdateEvent event) {
        if (!Utils.nullCheck()) {
            releaseSneak();
            return;
        }

        // Auto swap to blocks
        if (autoSwap.isToggled()) {
            swapToBlocks();
        }

        // Check if holding blocks
        ItemStack held = SlotHandler.getHeldItem();
        if (held == null || !(held.getItem() instanceof ItemBlock)) {
            releaseSneak();
            return;
        }

        // Handle sneak timing
        long now = System.currentTimeMillis();
        if (sneaking && now >= sneakEndTime) {
            releaseSneak();
        }

        // Check if we should sneak (edge detection)
        if (shouldSneak()) {
            applySneak(now);
        }

        // Rotate down for placement
        if (rotateDown.isToggled() && !sneaking) {
            rotateDown();
        }

        // Try to place block
        if (canPlace()) {
            placeBlock();
        }
    }

    private boolean shouldSneak() {
        if (mc.thePlayer == null || mc.theWorld == null) return false;
        
        // Check if at edge (air below and in front)
        BlockPos playerPos = new BlockPos(mc.thePlayer.posX, mc.thePlayer.posY - 0.1, mc.thePlayer.posZ);
        BlockPos frontPos = getForwardPos(playerPos);
        
        boolean airBelow = mc.theWorld.getBlockState(playerPos.down()).getBlock() instanceof BlockAir;
        boolean airFront = mc.theWorld.getBlockState(frontPos).getBlock() instanceof BlockAir;
        boolean airFrontBelow = mc.theWorld.getBlockState(frontPos.down()).getBlock() instanceof BlockAir;
        
        return (airBelow && airFront) || airFrontBelow;
    }

    private void applySneak(long now) {
        if (sneaking) return;
        
        // Check if we've placed enough blocks since last sneak
        if (blocksPlaced >= (int) sneakEveryBlocks.getInput()) {
            sneaking = true;
            sneakEndTime = now + (long) sneakTime.getInput();
            blocksPlaced = 0;
            KeyBinding.setKeyBindState(mc.gameSettings.keyBindSneak.getKeyCode(), true);
        }
    }

    private void releaseSneak() {
        if (sneaking) {
            sneaking = false;
            KeyBinding.setKeyBindState(mc.gameSettings.keyBindSneak.getKeyCode(), false);
        }
    }

    private BlockPos getForwardPos(BlockPos pos) {
        EnumFacing facing = getMovementFacing();
        return pos.offset(facing);
    }

    private EnumFacing getMovementFacing() {
        float yaw = mc.thePlayer.rotationYaw;
        yaw = yaw % 360;
        if (yaw < 0) yaw += 360;
        
        if (yaw >= 315 || yaw < 45) return EnumFacing.SOUTH;
        if (yaw >= 45 && yaw < 135) return EnumFacing.WEST;
        if (yaw >= 135 && yaw < 225) return EnumFacing.NORTH;
        return EnumFacing.EAST;
    }

    private void rotateDown() {
        float targetPitch = (float) pitchAmount.getInput();
        float currentPitch = mc.thePlayer.rotationPitch;
        
        // Smooth rotation
        float speed = (float) Utils.randomizeDouble((float) minRotationSpeed.getInput(), (float) maxRotationSpeed.getInput());
        float diff = targetPitch - currentPitch;
        float step = diff * speed / 100f;
        
        float newPitch = currentPitch + step;
        if (Math.abs(newPitch - targetPitch) < 0.5f) {
            newPitch = targetPitch;
        }
        
        RotationHandler.setRotationPitch(newPitch);
    }

    private boolean canPlace() {
        ItemStack held = SlotHandler.getHeldItem();
        if (held == null || !(held.getItem() instanceof ItemBlock)) return false;
        
        // Get block below player
        BlockPos below = new BlockPos(mc.thePlayer.posX, mc.thePlayer.posY - 1, mc.thePlayer.posZ);
        Block blockBelow = mc.theWorld.getBlockState(below).getBlock();
        
        if (blockBelow instanceof BlockAir || blockBelow instanceof BlockLiquid) {
            return false;
        }
        
        // Get the block we want to place at
        BlockPos placeAt = new BlockPos(mc.thePlayer.posX, mc.thePlayer.posY - 1.5, mc.thePlayer.posZ);
        
        // Find valid placement
        return findPlacement(placeAt) != null;
    }

    private void placeBlock() {
        BlockPos placeAt = new BlockPos(mc.thePlayer.posX, mc.thePlayer.posY - 1.5, mc.thePlayer.posZ);
        Triple<BlockPos, EnumFacing, Vec3> placement = findPlacement(placeAt);
        
        if (placement == null) return;
        
        BlockPos neighbor = placement.getLeft();
        EnumFacing facing = placement.getMiddle();
        Vec3 hitVec = placement.getRight();
        
        // Place the block
        if (mc.playerController.onPlayerRightClick(mc.thePlayer, mc.theWorld, 
                SlotHandler.getHeldItem(), neighbor, facing, hitVec)) {
            
            if (swing.isToggled()) {
                mc.thePlayer.swingItem();
            } else {
                mc.getNetHandler().addToSendQueue(new C0APacketAnimation());
            }
            
            blocksPlaced++;
        }
    }

    private Triple<BlockPos, EnumFacing, Vec3> findPlacement(BlockPos pos) {
        // Check all faces for valid placement
        for (EnumFacing facing : EnumFacing.values()) {
            BlockPos neighbor = pos.offset(facing);
            Block neighborBlock = mc.theWorld.getBlockState(neighbor).getBlock();
            
            if (neighborBlock == Blocks.air || neighborBlock instanceof BlockLiquid) {
                continue;
            }
            
            // Calculate hit vector
            double hitX = neighbor.getX() + 0.5 - facing.getFrontOffsetX() * 0.5;
            double hitY = neighbor.getY() + 0.5 - facing.getFrontOffsetY() * 0.5;
            double hitZ = neighbor.getZ() + 0.5 - facing.getFrontOffsetZ() * 0.5;
            Vec3 hitVec = new Vec3(hitX, hitY, hitZ);
            
            // Check if we can place here
            Block placeBlock = mc.theWorld.getBlockState(pos).getBlock();
            if (placeBlock instanceof BlockAir || placeBlock instanceof BlockLiquid) {
                return Triple.of(neighbor, facing.getOpposite(), hitVec);
            }
        }
        
        // Try surrounding blocks
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                BlockPos checkPos = pos.add(dx, 0, dz);
                for (EnumFacing facing : EnumFacing.values()) {
                    BlockPos neighbor = checkPos.offset(facing);
                    Block neighborBlock = mc.theWorld.getBlockState(neighbor).getBlock();
                    
                    if (neighborBlock == Blocks.air || neighborBlock instanceof BlockLiquid) {
                        continue;
                    }
                    
                    Block placeBlock = mc.theWorld.getBlockState(checkPos).getBlock();
                    if (placeBlock instanceof BlockAir || placeBlock instanceof BlockLiquid) {
                        double hitX = neighbor.getX() + 0.5 - facing.getFrontOffsetX() * 0.5;
                        double hitY = neighbor.getY() + 0.5 - facing.getFrontOffsetY() * 0.5;
                        double hitZ = neighbor.getZ() + 0.5 - facing.getFrontOffsetZ() * 0.5;
                        Vec3 hitVec = new Vec3(hitX, hitY, hitZ);
                        return Triple.of(neighbor, facing.getOpposite(), hitVec);
                    }
                }
            }
        }
        
        return null;
    }

    private void swapToBlocks() {
        if (mc.thePlayer == null) return;
        
        ItemStack held = SlotHandler.getHeldItem();
        if (held != null && held.getItem() instanceof ItemBlock) {
            return; // Already holding blocks
        }
        
        for (int i = 0; i < 9; i++) {
            ItemStack stack = mc.thePlayer.inventory.getStackInSlot(i);
            if (stack != null && stack.getItem() instanceof ItemBlock) {
                SlotHandler.setCurrentSlot(i);
                return;
            }
        }
    }

    @EventListener
    public void onRender2D(Render2DEvent event) {
        if (!Utils.nullCheck() || !showBlockCount.isToggled()) {
            return;
        }
        
        // Count blocks in hotbar
        int blockCount = 0;
        for (int i = 0; i < 9; i++) {
            ItemStack stack = mc.thePlayer.inventory.getStackInSlot(i);
            if (stack != null && stack.getItem() instanceof ItemBlock) {
                blockCount += stack.stackSize;
            }
        }
        
        if (blockCount == 0) return;
        
        String label = "BLOCKS  " + blockCount;
        if (sneaking) {
            label += "  SNEAK";
        }
        
        ScaledResolution sr = new ScaledResolution(mc);
        float w = (float) FontManager.productSans16.width(label) + 20f;
        float h = 22f;
        float x = sr.getScaledWidth() - w - 10;
        float y = sr.getScaledHeight() - h - 50;
        
        Glass.card(x, y, w, h, h * 0.5f, true);
        FontManager.productSans16.drawCenteredString(label, x + w / 2f, y + 4f,
                new Color(180, 255, 180, 238).getRGB());
    }
}
