package keystrokesmod.module.impl.combat;

import keystrokesmod.event.player.PreAttackEvent;
import keystrokesmod.event.player.PreUpdateEvent;
import keystrokesmod.eventbus.annotations.EventListener;
import keystrokesmod.module.Module;
import keystrokesmod.utility.Utils;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.network.play.client.C0BPacketEntityAction;

/**
 * MoreKB - Extra knockback manipulation methods
 * 
 * LEGIT: Send stop/start sprint packets on attack (server-side sprint reset)
 * LEGIT_FAST: Reset sprinting ticks counter for faster sprint reset
 * LESS_PACKET: Only send start sprint packet after stop
 * PACKET: Send stop + start sprint packets
 * DOUBLE_PACKET: Send stop + start + stop + start (maximum KB reset)
 */
public class MoreKB extends Module {
    private final keystrokesmod.module.setting.impl.ModeSetting mode = 
            new keystrokesmod.module.setting.impl.ModeSetting("Mode", 
                    new String[]{"Legit", "Legit fast", "Less packet", "Packet", "Double packet"}, 0);
    private final keystrokesmod.module.setting.impl.ButtonSetting onlyGround = 
            new keystrokesmod.module.setting.impl.ButtonSetting("Only on ground", true);

    private boolean justAttacked;
    private long attackTime;

    public MoreKB() {
        super("MoreKB", category.combat, "Extra knockback manipulation methods.");
        this.registerSetting(mode, onlyGround);
    }

    @Override
    public void onEnable() {
        justAttacked = false;
        attackTime = 0;
    }

    @Override
    public void onDisable() {
        justAttacked = false;
        attackTime = 0;
    }

    @Override
    public String getInfo() {
        return mode.getSelected();
    }

    @EventListener
    public void onPreAttack(PreAttackEvent event) {
        if (!Utils.nullCheck()) return;
        justAttacked = true;
        attackTime = System.currentTimeMillis();
    }

    @EventListener
    public void onPreUpdate(PreUpdateEvent event) {
        if (!Utils.nullCheck()) return;
        
        if (onlyGround.isToggled() && !mc.thePlayer.onGround) return;
        
        // Only process for 1 tick after attack
        if (!justAttacked) return;
        justAttacked = false;
        
        switch ((int) mode.getInput()) {
            case 0: // LEGIT - Send stop then start sprint packets
                if (mc.thePlayer.isSprinting()) {
                    mc.thePlayer.sendQueue.addToSendQueue(
                            new C0BPacketEntityAction(mc.thePlayer, C0BPacketEntityAction.Action.STOP_SPRINTING));
                    mc.thePlayer.sendQueue.addToSendQueue(
                            new C0BPacketEntityAction(mc.thePlayer, C0BPacketEntityAction.Action.START_SPRINTING));
                    mc.thePlayer.setSprinting(true);
                }
                break;
                
            case 1: // LEGIT_FAST - Reset sprinting ticks counter
                mc.thePlayer.sprintingTicksLeft = 0;
                break;
                
            case 2: // LESS_PACKET - Only send start sprint (stop is implicit)
                mc.thePlayer.sendQueue.addToSendQueue(
                        new C0BPacketEntityAction(mc.thePlayer, C0BPacketEntityAction.Action.STOP_SPRINTING));
                mc.thePlayer.setSprinting(false);
                break;
                
            case 3: // PACKET - Send stop + start sprint packets
                mc.thePlayer.sendQueue.addToSendQueue(
                        new C0BPacketEntityAction(mc.thePlayer, C0BPacketEntityAction.Action.STOP_SPRINTING));
                mc.thePlayer.sendQueue.addToSendQueue(
                        new C0BPacketEntityAction(mc.thePlayer, C0BPacketEntityAction.Action.START_SPRINTING));
                mc.thePlayer.setSprinting(true);
                break;
                
            case 4: // DOUBLE_PACKET - Double sprint toggle for maximum KB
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
