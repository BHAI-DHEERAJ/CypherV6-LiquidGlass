package keystrokesmod.module.impl.combat;

import keystrokesmod.event.network.ReceivePacketEvent;
import keystrokesmod.event.player.PreUpdateEvent;
import keystrokesmod.event.world.WorldChangeEvent;
import keystrokesmod.eventbus.annotations.EventListener;
import keystrokesmod.module.Module;
import keystrokesmod.module.setting.impl.ButtonSetting;
import keystrokesmod.module.setting.impl.SliderSetting;
import keystrokesmod.utility.PacketUtils;
import keystrokesmod.utility.Utils;
import net.minecraft.network.Packet;
import net.minecraft.network.play.client.C02PacketUseEntity;
import net.minecraft.network.play.server.S08PacketPlayerPosLook;
import net.minecraft.network.play.server.S12PacketEntityVelocity;

import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;

public class AntiCombo extends Module {
    private final SliderSetting hitsToEnable = new SliderSetting("Hits To Enable", 3, 1, 10, 1);
    private final SliderSetting holdTicks = new SliderSetting("Hold Ticks", 20, 5, 100, 1);
    private final ButtonSetting stopOnAttack = new ButtonSetting("Stop On Attack", true);

    private final Queue<Packet<?>> inbound = new ConcurrentLinkedQueue<>();
    private boolean spoofing;
    private int hitCombo;
    private int enabledTicks;

    public AntiCombo() {
        super("AntiCombo", category.combat, "Holds inbound packets after taking hits to break combos.");
        this.registerSetting(hitsToEnable, holdTicks, stopOnAttack);
    }

    @Override
    public void onDisable() {
        stop();
    }

    @EventListener
    public void onWorld(WorldChangeEvent e) {
        stop();
    }

    @EventListener
    public void onPreUpdate(PreUpdateEvent e) {
        if (!Utils.nullCheck()) {
            stop();
            return;
        }

        if (hitCombo >= (int) hitsToEnable.getInput()) {
            spoofing = true;
        }

        if (spoofing) {
            enabledTicks++;
            if (enabledTicks >= (int) holdTicks.getInput()) {
                stop();
            }
        }
    }

    @EventListener
    public void onReceive(ReceivePacketEvent e) {
        if (!Utils.nullCheck()) return;
        Packet<?> p = e.getPacket();
        if (p == null) return;
        if (PacketUtils.isReplayed(p) || PacketUtils.skipReceiveEvent.contains(p)) return;

        // Stop on self teleport to avoid desync.
        if (p instanceof S08PacketPlayerPosLook) {
            stop();
            return;
        }

        if (p instanceof S12PacketEntityVelocity) {
            S12PacketEntityVelocity vel = (S12PacketEntityVelocity) p;
            if (vel.getEntityID() == mc.thePlayer.getEntityId()) {
                hitCombo++;
            }
        }

        if (spoofing) {
            inbound.add(p);
            e.cancel();
        }
    }

    @EventListener
    public void onSend(keystrokesmod.event.network.SendPacketEvent e) {
        if (!Utils.nullCheck() || !spoofing || !stopOnAttack.isToggled()) return;
        Packet<?> p = e.getPacket();
        if (p instanceof C02PacketUseEntity && ((C02PacketUseEntity) p).getAction() == C02PacketUseEntity.Action.ATTACK) {
            stop();
        }
    }

    private void stop() {
        spoofing = false;
        hitCombo = 0;
        enabledTicks = 0;
        flush();
    }

    private void flush() {
        Packet<?> p;
        while ((p = inbound.poll()) != null) {
            PacketUtils.receivePacketNoEvent(p);
        }
    }
}
