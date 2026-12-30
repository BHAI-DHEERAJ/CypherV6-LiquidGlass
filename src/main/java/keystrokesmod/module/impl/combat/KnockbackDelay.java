package keystrokesmod.module.impl.combat;

import keystrokesmod.event.player.PreUpdateEvent;
import keystrokesmod.event.network.ReceivePacketEvent;
import keystrokesmod.event.world.WorldChangeEvent;
import keystrokesmod.eventbus.annotations.EventListener;
import keystrokesmod.eventbus.types.Priority;
import keystrokesmod.module.Module;
import keystrokesmod.utility.Utils;
import net.minecraft.entity.Entity;
import net.minecraft.item.ItemSword;
import net.minecraft.network.Packet;
import net.minecraft.network.play.INetHandlerPlayClient;
import net.minecraft.network.play.server.S07PacketRespawn;
import net.minecraft.network.play.server.S12PacketEntityVelocity;
import net.minecraft.network.play.server.S19PacketEntityStatus;
import net.minecraft.network.play.server.S27PacketExplosion;
import net.minecraft.util.MovingObjectPosition;

import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * KnockbackDelay — delays incoming velocity + explosion packets
 * to manipulate when knockback is applied to the player.
 * 
 * Queues inbound packets while the player is hurt and releases
 * them after a configurable delay, keeping packet order intact.
 */
public class KnockbackDelay extends Module {
    private final keystrokesmod.module.setting.impl.SliderSetting airDelay = 
            new keystrokesmod.module.setting.impl.SliderSetting("Air delay", 90, 0, 1000, 1, "ms");
    private final keystrokesmod.module.setting.impl.SliderSetting groundDelay = 
            new keystrokesmod.module.setting.impl.SliderSetting("Ground delay", 0, 0, 1000, 1, "ms");
    private final keystrokesmod.module.setting.impl.SliderSetting chance = 
            new keystrokesmod.module.setting.impl.SliderSetting("Chance", 100, 0, 100, 1, "%");
    private final keystrokesmod.module.setting.impl.ButtonSetting realtimeDamage = 
            new keystrokesmod.module.setting.impl.ButtonSetting("Realtime damage", true,
                    "Let damage status packets through so hurt animation plays immediately");
    private final keystrokesmod.module.setting.impl.ButtonSetting requireTarget = 
            new keystrokesmod.module.setting.impl.ButtonSetting("Require target", false,
                    "Only activate when looking at/attacking a target");
    private final keystrokesmod.module.setting.impl.ButtonSetting onlySwords = 
            new keystrokesmod.module.setting.impl.ButtonSetting("Only swords", false,
                    "Only activate when holding a sword");

    private final Queue<TimedPacket> packets = new ConcurrentLinkedQueue<>();
    private boolean blink;

    public KnockbackDelay() {
        super("KnockbackDelay", category.combat,
                "Delays incoming knockback packets to reduce perceived knockback.");
        this.registerSetting(airDelay, groundDelay, chance, realtimeDamage, requireTarget, onlySwords);
    }

    @Override
    public void onEnable() {
        reset();
    }

    @Override
    public void onDisable() {
        reset();
    }

    @Override
    public String getInfo() {
        return (int) airDelay.getInput() + "/" + (int) groundDelay.getInput();
    }

    @EventListener
    public void onPreUpdate(PreUpdateEvent event) {
        if (!Utils.nullCheck()) return;
        if (mc.isSinglePlayer() || mc.thePlayer.ticksExisted < 20) return;
        
        if (mc.currentScreen != null) {
            reset();
            return;
        }

        if (!shouldActivate()) {
            reset();
            return;
        }

        int delay = mc.thePlayer.onGround ? (int) groundDelay.getInput() : (int) airDelay.getInput();

        if (!packets.isEmpty()) {
            handle(delay);
        }

        if (mc.thePlayer.hurtTime > 0) {
            blink = true;
        } else if (packets.isEmpty()) {
            blink = false;
        }
    }

    @EventListener
    public void onWorldChange(WorldChangeEvent event) {
        reset();
    }

    @EventListener(priority = Priority.HIGH)
    public void onReceivePacket(ReceivePacketEvent event) {
        if (!Utils.nullCheck()) return;
        if (mc.isSinglePlayer() || mc.thePlayer.ticksExisted < 20 || event.isCancelled()) return;

        Packet<?> packet = event.getPacket();

        if (packet instanceof S07PacketRespawn) {
            reset();
            return;
        }

        // Let damage status through for realtime hurt animation
        if (realtimeDamage.isToggled() && packet instanceof S19PacketEntityStatus) {
            S19PacketEntityStatus statusPacket = (S19PacketEntityStatus) packet;
            if (statusPacket.getOpCode() == 2 && statusPacket.getEntity(mc.theWorld) == mc.thePlayer) {
                return; // Let this packet through
            }
        }

        if (!blink && isPlayerKnockbackPacket(packet) && shouldActivate()) {
            blink = true;
        }

        if (blink) {
            event.setCancelled(true);
            packets.add(new TimedPacket(packet, System.currentTimeMillis()));
        }
    }

    private boolean isPlayerKnockbackPacket(Packet<?> packet) {
        if (packet instanceof S12PacketEntityVelocity) {
            return ((S12PacketEntityVelocity) packet).getEntityID() == mc.thePlayer.getEntityId();
        }
        if (packet instanceof S27PacketExplosion) {
            S27PacketExplosion explosion = (S27PacketExplosion) packet;
            return explosion.func_149149_c() != 0.0F || explosion.func_149144_d() != 0.0F || explosion.func_149147_e() != 0.0F;
        }
        return false;
    }

    private boolean shouldActivate() {
        if (Math.random() * 100 > chance.getInput()) return false;
        if (requireTarget.isToggled() && findTarget() == null) return false;
        if (onlySwords.isToggled()) {
            if (mc.thePlayer.getHeldItem() == null) return false;
            if (!(mc.thePlayer.getHeldItem().getItem() instanceof ItemSword)) return false;
        }
        return true;
    }

    private void reset() {
        if (!blink) return;
        blink = false;
        flush();
    }

    private void handle(int delay) {
        while (!packets.isEmpty()) {
            TimedPacket wrapper = packets.peek();
            if (wrapper != null && wrapper.elapsed(delay)) {
                packets.poll();
                processPacketSilent(wrapper.packet);
            } else {
                break;
            }
        }
    }

    private void flush() {
        TimedPacket wrapper;
        while ((wrapper = packets.poll()) != null) {
            processPacketSilent(wrapper.packet);
        }
    }

    @SuppressWarnings("unchecked")
    private void processPacketSilent(Packet<?> packet) {
        try {
            if (mc.getNetHandler() != null) {
                ((Packet<INetHandlerPlayClient>) packet).processPacket(mc.getNetHandler());
            }
        } catch (Exception e) {
            // Silently ignore
        }
    }

    private Entity findTarget() {
        if (mc.pointedEntity != null) return mc.pointedEntity;
        if (mc.objectMouseOver != null && 
            mc.objectMouseOver.typeOfHit == MovingObjectPosition.MovingObjectType.ENTITY) {
            return mc.objectMouseOver.entityHit;
        }
        return null;
    }

    private static class TimedPacket {
        final Packet<?> packet;
        final long time;

        TimedPacket(Packet<?> packet, long time) {
            this.packet = packet;
            this.time = time;
        }

        boolean elapsed(int delayMs) {
            return System.currentTimeMillis() - time >= delayMs;
        }
    }
}
