package keystrokesmod.module.impl.combat;

import keystrokesmod.event.player.PreAttackEvent;
import keystrokesmod.event.player.PreUpdateEvent;
import keystrokesmod.eventbus.annotations.EventListener;
import keystrokesmod.module.Module;
import keystrokesmod.utility.Utils;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.network.play.client.C0BPacketEntityAction;
import net.minecraft.util.MathHelper;
import net.minecraft.util.MovingObjectPosition;

/**
 * MoreKB - Extra knockback manipulation methods
 * 
 * LEGIT: Toggle sprint on hurt time
 * LEGIT_FAST: Reset sprinting ticks
 * LESS_PACKET: Send only start sprint packet
 * PACKET: Send stop + start sprint packets
 * DOUBLE_PACKET: Send stop + start + stop + start (maximum KB reset)
 */
public class MoreKB extends Module {
    private final keystrokesmod.module.setting.impl.ModeSetting mode = 
            new keystrokesmod.module.setting.impl.ModeSetting("Mode", 
                    new String[]{"Legit", "Legit fast", "Less packet", "Packet", "Double packet"}, 0);
    private final keystrokesmod.module.setting.impl.ButtonSetting intelligent = 
            new keystrokesmod.module.setting.impl.ButtonSetting("Intelligent", false,
                    "Don't reset sprint if target is looking at you from behind");
    private final keystrokesmod.module.setting.impl.ButtonSetting onlyGround = 
            new keystrokesmod.module.setting.impl.ButtonSetting("Only on ground", true);

    private boolean shouldSprintReset;
    private EntityLivingBase target;

    public MoreKB() {
        super("MoreKB", category.combat, "Extra knockback manipulation methods.");
        this.registerSetting(mode, intelligent, onlyGround);
    }

    @Override
    public void onEnable() {
        shouldSprintReset = false;
        target = null;
    }

    @Override
    public void onDisable() {
        shouldSprintReset = false;
        target = null;
    }

    @Override
    public String getInfo() {
        return mode.getSelected();
    }

    @EventListener
    public void onPreAttack(PreAttackEvent event) {
        if (!Utils.nullCheck()) return;
        Entity targetEntity = event.getEntity();
        if (targetEntity instanceof EntityLivingBase) {
            this.target = (EntityLivingBase) targetEntity;
        }
    }

    @EventListener
    public void onPreUpdate(PreUpdateEvent event) {
        if (!Utils.nullCheck()) return;
        
        // LEGIT_FAST mode: reset sprinting ticks
        if (mode.getInput() == 1) {
            if (target != null && isMoving()) {
                if ((onlyGround.isToggled() && mc.thePlayer.onGround) || !onlyGround.isToggled()) {
                    mc.thePlayer.sprintingTicksLeft = 0;
                }
                target = null;
            }
            return;
        }
        
        // Other modes: check target
        EntityLivingBase entity = null;
        if (mc.objectMouseOver != null && 
            mc.objectMouseOver.typeOfHit == MovingObjectPosition.MovingObjectType.ENTITY &&
            mc.objectMouseOver.entityHit instanceof EntityLivingBase) {
            entity = (EntityLivingBase) mc.objectMouseOver.entityHit;
        }
        
        if (entity == null) return;
        
        // Intelligent check: don't reset if target is looking at us from behind
        if (intelligent.isToggled()) {
            double x = mc.thePlayer.posX - entity.posX;
            double z = mc.thePlayer.posZ - entity.posZ;
            float calcYaw = (float) (Math.atan2(z, x) * 180.0 / Math.PI - 90.0);
            float diffY = Math.abs(MathHelper.wrapAngleTo180_float(calcYaw - entity.rotationYawHead));
            
            if (diffY > 120.0F) return; // Target is looking at us from behind
        }
        
        // Apply mode on hurtTime == 10 (when target just got hit)
        if (entity.hurtTime == 10) {
            switch ((int) mode.getInput()) {
                case 0: // LEGIT
                    shouldSprintReset = true;
                    if (mc.thePlayer.isSprinting()) {
                        mc.thePlayer.setSprinting(false);
                        mc.thePlayer.setSprinting(true);
                    }
                    shouldSprintReset = false;
                    break;
                    
                case 2: // LESS_PACKET
                    if (mc.thePlayer.isSprinting()) {
                        mc.thePlayer.setSprinting(false);
                    }
                    mc.thePlayer.sendQueue.addToSendQueue(
                            new C0BPacketEntityAction(mc.thePlayer, C0BPacketEntityAction.Action.START_SPRINTING));
                    mc.thePlayer.setSprinting(true);
                    break;
                    
                case 3: // PACKET
                    mc.thePlayer.sendQueue.addToSendQueue(
                            new C0BPacketEntityAction(mc.thePlayer, C0BPacketEntityAction.Action.STOP_SPRINTING));
                    mc.thePlayer.sendQueue.addToSendQueue(
                            new C0BPacketEntityAction(mc.thePlayer, C0BPacketEntityAction.Action.START_SPRINTING));
                    mc.thePlayer.setSprinting(true);
                    break;
                    
                case 4: // DOUBLE_PACKET
                    mc.thePlayer.sendQueue.addToSendQueue(
                            new C0BPacketEntityAction(mc.thePlayer, C0BPacketEntityAction.Action.STOP_SPRINTING));
                    mc.thePlayer.sendQueue.addToSendQueue(
                            new C0BPacketEntityAction(mc.thePlayer, C0BPacketEntityAction.Action.START_SPRINTING));
                    mc.thePlayer.sendQueue.addToSendQueue(
                            new C0BPacketEntityAction(mc.thePlayer, C0BPacketEntityAction.Action.STOP_SPRINTING));
                    mc.thePlayer.sendQueue.addToSendQueue(
                            new C0BPacketEntityAction(mc.thePlayer, C0BPacketEntityAction.Action.START_SPRINTING));
                    mc.thePlayer.setSprinting(true);
                    break;
            }
        }
    }

    private boolean isMoving() {
        return mc.thePlayer.moveForward != 0.0F || mc.thePlayer.moveStrafing != 0.0F;
    }
}
