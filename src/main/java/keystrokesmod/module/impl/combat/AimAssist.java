package keystrokesmod.module.impl.combat;

import keystrokesmod.event.player.PreUpdateEvent;
import keystrokesmod.eventbus.annotations.EventListener;
import keystrokesmod.module.Module;
import keystrokesmod.module.impl.other.RotationHandler;
import keystrokesmod.module.impl.world.AntiBot;
import keystrokesmod.module.setting.impl.ButtonSetting;
import keystrokesmod.module.setting.impl.ModeSetting;
import keystrokesmod.module.setting.impl.SliderSetting;
import keystrokesmod.module.setting.utils.ModeOnly;
import keystrokesmod.utility.Utils;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemSword;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.Vec3;

import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;

/**
 * AimAssist - Assists aiming towards nearby targets
 * 
 * Normal mode: Smooth rotation towards target's bounding box
 * LockOn mode: Targeted rotation with safe zone detection and noise
 */
public class AimAssist extends Module {
    private final ModeSetting mode = new ModeSetting("Mode", new String[]{"Normal", "LockOn"}, 0);
    
    // Normal mode settings
    private final SliderSetting hSpeed = new SliderSetting("Horizontal speed", 3.0F, 0.0F, 10.0F, 0.1F, "×");
    private final SliderSetting vSpeed = new SliderSetting("Vertical speed", 0.0F, 0.0F, 10.0F, 0.1F, "×");
    private final SliderSetting smoothing = new SliderSetting("Smoothing", 50.0F, 0.0F, 100.0F, 1.0F, "%", 
            new ModeOnly(mode, 0));
    
    // LockOn mode settings
    private final ModeSetting safeZone = new ModeSetting("Safe zone", new String[]{"Head", "Torso", "Feet"}, 1,
            new ModeOnly(mode, 1));
    private final ButtonSetting noiseEnabled = new ButtonSetting("Noise", false,
            new ModeOnly(mode, 1), "Add random noise to rotation");
    private final SliderSetting noiseMinYaw = new SliderSetting("Noise min yaw", 0.0F, 0.0F, 5.0F, 0.1F, "°",
            new ModeOnly(mode, 1));
    private final SliderSetting noiseMaxYaw = new SliderSetting("Noise max yaw", 1.0F, 0.0F, 5.0F, 0.1F, "°",
            new ModeOnly(mode, 1));
    private final SliderSetting noiseMinPitch = new SliderSetting("Noise min pitch", 0.0F, 0.0F, 5.0F, 0.1F, "°",
            new ModeOnly(mode, 1));
    private final SliderSetting noiseMaxPitch = new SliderSetting("Noise max pitch", 1.0F, 0.0F, 5.0F, 0.1F, "°",
            new ModeOnly(mode, 1));
    private final SliderSetting noiseSpeed = new SliderSetting("Noise speed", 1.0F, 0.1F, 10.0F, 0.1F, "Hz",
            new ModeOnly(mode, 1));
    
    // Common settings
    private final SliderSetting range = new SliderSetting("Range", 4.5F, 3.0F, 8.0F, 0.1F, "blocks");
    private final SliderSetting fov = new SliderSetting("FOV", 90, 30, 360, 1, "°");
    private final ButtonSetting weaponOnly = new ButtonSetting("Weapons only", true);
    private final ButtonSetting allowTools = new ButtonSetting("Allow tools", false,
            "Also work with axes, pickaxes, etc.");
    private final ButtonSetting botChecks = new ButtonSetting("Bot check", true);
    private final ButtonSetting teamCheck = new ButtonSetting("Team check", true);
    
    // Noise state
    private double noiseYaw = 0;
    private double noisePitch = 0;
    private long lastNoiseTime = 0;
    
    private long timer = 0;

    public AimAssist() {
        super("AimAssist", category.combat, "Assists your aim by subtly adjusting your view towards nearby targets.");
        this.registerSetting(mode, hSpeed, vSpeed, smoothing, safeZone, noiseEnabled,
                noiseMinYaw, noiseMaxYaw, noiseMinPitch, noiseMaxPitch, noiseSpeed,
                range, fov, weaponOnly, allowTools, botChecks, teamCheck);
    }

    @EventListener
    public void onPreUpdate(PreUpdateEvent event) {
        if (!Utils.nullCheck() || mc.currentScreen != null) return;
        
        if (mode.getInput() == 0) {
            tickNormal();
        } else {
            tickLockOn();
        }
    }

    // ==================== Normal Mode ====================
    private void tickNormal() {
        if (weaponOnly.isToggled() && !hasWeapon()) return;
        
        boolean attacking = mc.gameSettings.keyBindAttack.isKeyDown();
        boolean lookingAtBlock = mc.objectMouseOver != null && 
                mc.objectMouseOver.typeOfHit == MovingObjectPosition.MovingObjectType.BLOCK;
        
        if (!attacking || !lookingAtBlock) {
            if (attacking || System.currentTimeMillis() - timer < 350) {
                EntityPlayer target = selectTarget();
                if (target != null && distanceTo(target) > 0.0) {
                    AxisAlignedBB box = target.getEntityBoundingBox();
                    float[] rotations = getRotationsToBox(box);
                    
                    if (rotations != null) {
                        float yaw = Math.min(Math.abs((float) hSpeed.getInput()), 10.0F);
                        float pitch = Math.min(Math.abs((float) vSpeed.getInput()), 10.0F);
                        float smoothFactor = (float) smoothing.getInput() / 100.0F;
                        
                        float targetYaw = mc.thePlayer.rotationYaw + (rotations[0] - mc.thePlayer.rotationYaw) * 0.1F * yaw;
                        float targetPitch = mc.thePlayer.rotationPitch + (rotations[1] - mc.thePlayer.rotationPitch) * 0.1F * pitch;
                        
                        // Apply smoothing
                        float finalYaw = mc.thePlayer.rotationYaw + (targetYaw - mc.thePlayer.rotationYaw) * smoothFactor;
                        float finalPitch = mc.thePlayer.rotationPitch + (targetPitch - mc.thePlayer.rotationPitch) * smoothFactor;
                        
                        RotationHandler.setRotationYaw(finalYaw);
                        RotationHandler.setRotationPitch(finalPitch);
                    }
                }
            }
        }
        
        if (mc.gameSettings.keyBindAttack.isKeyDown()) {
            timer = System.currentTimeMillis();
        }
    }

    // ==================== LockOn Mode ====================
    private void tickLockOn() {
        if (!mc.gameSettings.keyBindAttack.isKeyDown()) return;
        if (mc.objectMouseOver != null && 
            mc.objectMouseOver.typeOfHit == MovingObjectPosition.MovingObjectType.BLOCK) return;
        if (weaponOnly.isToggled() && !hasWeapon()) return;
        
        EntityPlayer target = selectTarget();
        if (target == null) return;
        
        // Split bounding box into head/torso/feet
        AxisAlignedBB fullBox = target.getEntityBoundingBox();
        double bbHeight = fullBox.maxY - fullBox.minY;
        double headSize = bbHeight / 4.5;
        double torsoSize = bbHeight / 2.75;
        
        AxisAlignedBB headBox = new AxisAlignedBB(
                fullBox.minX, fullBox.maxY - headSize, fullBox.minZ,
                fullBox.maxX, fullBox.maxY, fullBox.maxZ);
        AxisAlignedBB torsoBox = new AxisAlignedBB(
                fullBox.minX, fullBox.minY + torsoSize, fullBox.minZ,
                fullBox.maxX, fullBox.maxY - headSize, fullBox.maxZ);
        AxisAlignedBB feetBox = new AxisAlignedBB(
                fullBox.minX, fullBox.minY, fullBox.minZ,
                fullBox.maxX, fullBox.minY + torsoSize, fullBox.maxZ);
        
        // Select safe zone based on setting
        AxisAlignedBB safeBox;
        int zone = (int) safeZone.getInput();
        if (zone == 0) safeBox = headBox;
        else if (zone == 2) safeBox = feetBox;
        else safeBox = torsoBox;
        
        // Project safe zone to screen and check if crosshair is inside
        if (isCrosshairInBox(safeBox)) {
            return; // In safe zone, no assist
        }
        
        // Outside safe zone - aim towards it
        float[] rotations = getRotationsToBox(safeBox);
        if (rotations == null) return;
        
        float yaw = Math.min(Math.abs((float) hSpeed.getInput()), 10.0F);
        float pitch = Math.min(Math.abs((float) vSpeed.getInput()), 10.0F);
        float smoothFactor = (float) smoothing.getInput() / 100.0F;
        
        float targetYaw = mc.thePlayer.rotationYaw + (rotations[0] - mc.thePlayer.rotationYaw) * 0.1F * yaw;
        float targetPitch = mc.thePlayer.rotationPitch + (rotations[1] - mc.thePlayer.rotationPitch) * 0.1F * pitch;
        
        // Apply noise
        if (noiseEnabled.isToggled()) {
            updateNoise();
            targetYaw += (float) noiseYaw;
            targetPitch += (float) noisePitch;
        }
        
        // Apply smoothing
        float finalYaw = mc.thePlayer.rotationYaw + (targetYaw - mc.thePlayer.rotationYaw) * smoothFactor;
        float finalPitch = mc.thePlayer.rotationPitch + (targetPitch - mc.thePlayer.rotationPitch) * smoothFactor;
        
        RotationHandler.setRotationYaw(finalYaw);
        RotationHandler.setRotationPitch(finalPitch);
    }

    private boolean isCrosshairInBox(AxisAlignedBB box) {
        // Get 8 corners of the box
        Vec3[] corners = new Vec3[]{
                new Vec3(box.minX, box.minY, box.minZ),
                new Vec3(box.maxX, box.minY, box.minZ),
                new Vec3(box.minX, box.minY, box.maxZ),
                new Vec3(box.maxX, box.minY, box.maxZ),
                new Vec3(box.minX, box.maxY, box.minZ),
                new Vec3(box.maxX, box.maxY, box.minZ),
                new Vec3(box.minX, box.maxY, box.maxZ),
                new Vec3(box.maxX, box.maxY, box.maxZ)
        };
        
        // Project corners to screen coordinates
        double minScreenX = Double.MAX_VALUE;
        double maxScreenX = -Double.MAX_VALUE;
        double minScreenY = Double.MAX_VALUE;
        double maxScreenY = -Double.MAX_VALUE;
        
        for (Vec3 corner : corners) {
            double[] screenPos = worldToScreen(corner);
            if (screenPos == null) continue;
            
            minScreenX = Math.min(minScreenX, screenPos[0]);
            maxScreenX = Math.max(maxScreenX, screenPos[0]);
            minScreenY = Math.min(minScreenY, screenPos[1]);
            maxScreenY = Math.max(maxScreenY, screenPos[1]);
        }
        
        // Check if center of screen (crosshair) is inside the projected box
        double screenCenterX = mc.displayWidth / 2.0;
        double screenCenterY = mc.displayHeight / 2.0;
        
        return minScreenX != Double.MAX_VALUE &&
                screenCenterX >= minScreenX && screenCenterX <= maxScreenX &&
                screenCenterY >= minScreenY && screenCenterY <= maxScreenY;
    }

    private double[] worldToScreen(Vec3 worldPos) {
        Vec3 cameraPos = new Vec3(
                mc.thePlayer.lastTickPosX + (mc.thePlayer.posX - mc.thePlayer.lastTickPosX) * 1.0,
                mc.thePlayer.lastTickPosY + (mc.thePlayer.posY - mc.thePlayer.lastTickPosY) * 1.0 + mc.thePlayer.getEyeHeight(),
                mc.thePlayer.lastTickPosZ + (mc.thePlayer.posZ - mc.thePlayer.lastTickPosZ) * 1.0
        );
        
        float yaw = mc.thePlayer.rotationYaw;
        float pitch = mc.thePlayer.rotationPitch;
        
        double dx = worldPos.xCoord - cameraPos.xCoord;
        double dy = worldPos.yCoord - cameraPos.yCoord;
        double dz = worldPos.zCoord - cameraPos.zCoord;
        
        double yawRad = Math.toRadians(yaw);
        double pitchRad = Math.toRadians(pitch);
        
        // Rotate by yaw
        double cosYaw = Math.cos(-yawRad);
        double sinYaw = Math.sin(-yawRad);
        double x1 = dx * cosYaw - dz * sinYaw;
        double z1 = dx * sinYaw + dz * cosYaw;
        double y1 = dy;
        
        // Rotate by pitch
        double cosPitch = Math.cos(-pitchRad);
        double sinPitch = Math.sin(-pitchRad);
        double x2 = x1;
        double y2 = y1 * cosPitch - z1 * sinPitch;
        double z2 = y1 * sinPitch + z1 * cosPitch;
        
        if (z2 <= 0) return null; // Behind camera
        
        // Project to screen
        double fov = 70.0;
        double fovRad = Math.toRadians(fov);
        double aspect = (double) mc.displayWidth / (double) mc.displayHeight;
        double tanHalfFov = Math.tan(fovRad / 2.0);
        
        double screenX = (x2 / z2) / (tanHalfFov * aspect) * (mc.displayWidth / 2.0) + mc.displayWidth / 2.0;
        double screenY = (y2 / z2) / tanHalfFov * (mc.displayHeight / 2.0) + mc.displayHeight / 2.0;
        
        return new double[]{screenX, screenY};
    }

    private void updateNoise() {
        long now = System.currentTimeMillis();
        long interval = (long) (1000.0 / noiseSpeed.getInput());
        
        if (now - lastNoiseTime >= interval) {
            lastNoiseTime = now;
            
            double minYaw = noiseMinYaw.getInput();
            double maxYaw = noiseMaxYaw.getInput();
            double minPitch = noiseMinPitch.getInput();
            double maxPitch = noiseMaxPitch.getInput();
            
            noiseYaw = minYaw + Math.random() * (maxYaw - minYaw);
            if (Math.random() < 0.5) noiseYaw = -noiseYaw;
            
            noisePitch = minPitch + Math.random() * (maxPitch - minPitch);
            if (Math.random() < 0.5) noisePitch = -noisePitch;
        }
    }

    // ==================== Target Selection ====================
    private EntityPlayer selectTarget() {
        List<EntityPlayer> inRange = mc.theWorld.loadedEntityList.stream()
                .filter(entity -> entity instanceof EntityPlayer)
                .map(entity -> (EntityPlayer) entity)
                .filter(this::isValidTarget)
                .filter(entity -> mc.thePlayer.getDistanceToEntity(entity) <= range.getInput())
                .filter(entity -> angleToEntity(entity) <= fov.getInput())
                .sorted(Comparator.comparingDouble(mc.thePlayer::getDistanceToEntity))
                .collect(Collectors.toList());
        
        if (inRange.isEmpty()) return null;
        return inRange.get(0);
    }

    private boolean isValidTarget(EntityPlayer player) {
        if (player == mc.thePlayer) return false;
        if (player.isDead) return false;
        if (Utils.isFriended(player)) return false;
        if (teamCheck.isToggled() && Utils.isTeamMate(player)) return false;
        if (botChecks.isToggled() && AntiBot.isBot(player)) return false;
        return true;
    }

    private double distanceTo(EntityPlayer player) {
        return mc.thePlayer.getDistanceToEntity(player);
    }

    private float angleToEntity(EntityPlayer player) {
        double dx = player.posX - mc.thePlayer.posX;
        double dz = player.posZ - mc.thePlayer.posZ;
        float angle = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90);
        
        float diff = Math.abs(angle - mc.thePlayer.rotationYaw) % 360;
        if (diff > 180) diff = 360 - diff;
        return diff;
    }

    private float[] getRotationsToBox(AxisAlignedBB box) {
        double playerX = mc.thePlayer.posX;
        double playerY = mc.thePlayer.posY + mc.thePlayer.getEyeHeight();
        double playerZ = mc.thePlayer.posZ;
        
        // Get center of box
        double centerX = (box.minX + box.maxX) / 2.0;
        double centerY = (box.minY + box.maxY) / 2.0;
        double centerZ = (box.minZ + box.maxZ) / 2.0;
        
        double dx = centerX - playerX;
        double dy = centerY - playerY;
        double dz = centerZ - playerZ;
        
        double dist = Math.sqrt(dx * dx + dz * dz);
        float yaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90);
        float pitch = (float) -Math.toDegrees(Math.atan2(dy, dist));
        
        return new float[]{yaw, pitch};
    }

    private boolean hasWeapon() {
        if (mc.thePlayer.getHeldItem() == null) return false;
        
        boolean isSword = mc.thePlayer.getHeldItem().getItem() instanceof ItemSword;
        
        // Check for tools if allowTools is enabled
        if (allowTools.isToggled()) {
            String itemName = mc.thePlayer.getHeldItem().getItem().getClass().getSimpleName();
            boolean isTool = itemName.contains("ItemPickaxe") || 
                           itemName.contains("ItemAxe") || 
                           itemName.contains("ItemSpade") ||
                           itemName.contains("ItemHoe");
            return isSword || isTool;
        }
        
        return isSword;
    }

    @Override
    public String getInfo() {
        return mode.getSelected();
    }
}
