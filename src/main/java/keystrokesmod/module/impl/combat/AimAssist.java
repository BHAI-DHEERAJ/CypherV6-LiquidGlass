package keystrokesmod.module.impl.combat;

import keystrokesmod.event.player.PreUpdateEvent;
import keystrokesmod.eventbus.annotations.EventListener;
import keystrokesmod.module.Module;
import keystrokesmod.module.impl.other.RotationHandler;
import keystrokesmod.module.impl.world.AntiBot;
import keystrokesmod.module.setting.impl.ButtonSetting;
import keystrokesmod.module.setting.impl.SliderSetting;
import keystrokesmod.utility.Utils;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemAxe;
import net.minecraft.item.ItemSword;
import net.minecraft.util.AxisAlignedBB;

import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;

/**
 * AimAssist - Smoothly rotates your view towards nearby targets while attacking.
 */
public class AimAssist extends Module {
    private final SliderSetting speed = new SliderSetting("Speed", 50, 1, 100, 1, "%");
    private final SliderSetting range = new SliderSetting("Range", 4.5F, 3.0F, 8.0F, 0.1F, "blocks");
    private final SliderSetting fov = new SliderSetting("FOV", 180, 30, 360, 1, "degrees");
    private final ButtonSetting weaponOnly = new ButtonSetting("Weapons only", true);
    private final ButtonSetting allowTools = new ButtonSetting("Allow tools", false, "Also work with axes");
    private final ButtonSetting visibilityCheck = new ButtonSetting("Visibility check", true, "Only target visible entities");
    private final ButtonSetting teamCheck = new ButtonSetting("Team check", true);
    private final ButtonSetting botCheck = new ButtonSetting("Bot check", true);
    private final ButtonSetting clickAim = new ButtonSetting("Click aim", true, "Only aim while attack key is held");

    public AimAssist() {
        super("AimAssist", category.combat, "Smoothly aims at nearby targets.");
        this.registerSetting(speed, range, fov, weaponOnly, allowTools, visibilityCheck, teamCheck, botCheck, clickAim);
    }

    @EventListener
    public void onPreUpdate(PreUpdateEvent event) {
        if (!Utils.nullCheck() || mc.currentScreen != null) return;
        
        // Check if we should aim
        if (clickAim.isToggled() && !mc.gameSettings.keyBindAttack.isKeyDown()) return;
        
        // Check weapon requirement
        if (weaponOnly.isToggled() && !hasWeapon()) return;
        
        // Find target
        EntityLivingBase target = findTarget();
        if (target == null) return;
        
        // Calculate rotation to target
        float[] rotations = getRotationsToEntity(target);
        if (rotations == null) return;
        
        float targetYaw = rotations[0];
        float targetPitch = rotations[1];
        
        // Apply speed-based smoothing
        float speedFactor = (float) speed.getInput() / 100.0F;
        
        // Calculate delta from current rotation
        float currentYaw = mc.thePlayer.rotationYaw;
        float currentPitch = mc.thePlayer.rotationPitch;
        
        float deltaYaw = targetYaw - currentYaw;
        float deltaPitch = targetPitch - currentPitch;
        
        // Normalize yaw delta
        while (deltaYaw > 180) deltaYaw -= 360;
        while (deltaYaw < -180) deltaYaw += 360;
        
        // Apply smoothing
        float newYaw = currentYaw + deltaYaw * speedFactor;
        float newPitch = currentPitch + deltaPitch * speedFactor;
        
        // Clamp pitch
        newPitch = Math.max(-90, Math.min(90, newPitch));
        
        // Apply rotation
        mc.thePlayer.rotationYaw = newYaw;
        mc.thePlayer.rotationPitch = newPitch;
        RotationHandler.setRotationYaw(newYaw);
        RotationHandler.setRotationPitch(newPitch);
    }

    private EntityLivingBase findTarget() {
        List<EntityLivingBase> targets = mc.theWorld.loadedEntityList.stream()
                .filter(e -> e instanceof EntityLivingBase)
                .map(e -> (EntityLivingBase) e)
                .filter(this::isValidTarget)
                .filter(e -> mc.thePlayer.getDistanceToEntity(e) <= range.getInput())
                .filter(e -> isWithinFov(e, (float) fov.getInput()))
                .filter(e -> !visibilityCheck.isToggled() || canSeeEntity(e))
                .sorted(Comparator.comparingDouble(mc.thePlayer::getDistanceToEntity))
                .collect(Collectors.toList());
        
        return targets.isEmpty() ? null : targets.get(0);
    }

    private boolean isValidTarget(EntityLivingBase e) {
        if (e == mc.thePlayer || e.isDead) return false;
        
        if (e instanceof EntityPlayer) {
            EntityPlayer player = (EntityPlayer) e;
            if (Utils.isFriended(player)) return false;
            if (teamCheck.isToggled() && Utils.isTeamMate(player)) return false;
            if (botCheck.isToggled() && AntiBot.isBot(player)) return false;
            return true;
        }
        return false;
    }

    private boolean isWithinFov(EntityLivingBase e, float fovDegrees) {
        double dx = e.posX - mc.thePlayer.posX;
        double dz = e.posZ - mc.thePlayer.posZ;
        float angleToEntity = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90);
        
        float deltaYaw = angleToEntity - mc.thePlayer.rotationYaw;
        while (deltaYaw > 180) deltaYaw -= 360;
        while (deltaYaw < -180) deltaYaw += 360;
        
        return Math.abs(deltaYaw) <= fovDegrees / 2;
    }

    private boolean canSeeEntity(EntityLivingBase e) {
        return mc.thePlayer.canEntityBeSeen(e);
    }

    private float[] getRotationsToEntity(EntityLivingBase e) {
        double playerX = mc.thePlayer.posX;
        double playerY = mc.thePlayer.posY + mc.thePlayer.getEyeHeight();
        double playerZ = mc.thePlayer.posZ;
        
        // Target center of entity's bounding box
        AxisAlignedBB box = e.getEntityBoundingBox();
        double targetX = (box.minX + box.maxX) / 2.0;
        double targetY = (box.minY + box.maxY) / 2.0;
        double targetZ = (box.minZ + box.maxZ) / 2.0;
        
        double dx = targetX - playerX;
        double dy = targetY - playerY;
        double dz = targetZ - playerZ;
        
        double dist = Math.sqrt(dx * dx + dz * dz);
        float yaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90);
        float pitch = (float) -Math.toDegrees(Math.atan2(dy, dist));
        
        return new float[]{yaw, pitch};
    }

    private boolean hasWeapon() {
        if (mc.thePlayer.getHeldItem() == null) return false;
        
        boolean isSword = mc.thePlayer.getHeldItem().getItem() instanceof ItemSword;
        boolean isAxe = allowTools.isToggled() && mc.thePlayer.getHeldItem().getItem() instanceof ItemAxe;
        
        return isSword || isAxe;
    }

    @Override
    public String getInfo() {
        return (int) speed.getInput() + "%";
    }
}
