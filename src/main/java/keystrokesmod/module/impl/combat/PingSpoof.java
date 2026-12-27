package keystrokesmod.module.impl.combat;

import keystrokesmod.event.network.ReceivePacketEvent;
import keystrokesmod.event.player.PreUpdateEvent;
import keystrokesmod.event.world.WorldChangeEvent;
import keystrokesmod.eventbus.annotations.EventListener;
import keystrokesmod.module.Module;
import keystrokesmod.module.setting.impl.SliderSetting;
import keystrokesmod.utility.PacketUtils;
import keystrokesmod.utility.Utils;
import net.minecraft.network.Packet;
import net.minecraft.network.play.server.S08PacketPlayerPosLook;

import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;

public class PingSpoof extends Module {
    private final SliderSetting delay = new SliderSetting("Delay", 200, 0, 1500, 10, "ms");
    private final Queue<Timed> queue = new ConcurrentLinkedQueue<>();

    public PingSpoof() {
        super("PingSpoof", category.combat, "Delays incoming packets to spoof ping.");
        this.registerSetting(delay);
    }

    @Override
    public void onDisable() {
        flush();
    }

    @EventListener
    public void onWorld(WorldChangeEvent e) {
        queue.clear();
    }

    @EventListener
    public void onReceive(ReceivePacketEvent e) {
        if (!Utils.nullCheck()) return;
        Packet<?> p = e.getPacket();
        if (p == null) return;
        if (PacketUtils.isReplayed(p) || PacketUtils.skipReceiveEvent.contains(p)) return;
        if (p instanceof S08PacketPlayerPosLook) {
            flush();
            return;
        }
        queue.add(new Timed(p, System.currentTimeMillis()));
        e.cancel();
    }

    @EventListener
    public void onPreUpdate(PreUpdateEvent e) {
        if (!Utils.nullCheck()) {
            flush();
            return;
        }
        long now = System.currentTimeMillis();
        long d = (long) delay.getInput();
        Timed t;
        while ((t = queue.peek()) != null) {
            if (now - t.time < d) break;
            queue.poll();
            PacketUtils.receivePacketNoEvent(t.packet);
        }
    }

    private void flush() {
        Timed t;
        while ((t = queue.poll()) != null) {
            PacketUtils.receivePacketNoEvent(t.packet);
        }
    }

    private static final class Timed {
        final Packet<?> packet;
        final long time;
        Timed(Packet<?> packet, long time) { this.packet = packet; this.time = time; }
    }
}
