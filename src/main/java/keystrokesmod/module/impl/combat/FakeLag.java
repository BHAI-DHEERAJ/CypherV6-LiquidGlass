package keystrokesmod.module.impl.combat;

import keystrokesmod.event.network.SendPacketEvent;
import keystrokesmod.event.player.PreUpdateEvent;
import keystrokesmod.event.render.Render2DEvent;
import keystrokesmod.event.world.WorldChangeEvent;
import keystrokesmod.eventbus.annotations.EventListener;
import keystrokesmod.module.Module;
import keystrokesmod.module.impl.world.AntiBot;
import keystrokesmod.module.setting.impl.ButtonSetting;
import keystrokesmod.module.setting.impl.SliderSetting;
import keystrokesmod.utility.PacketUtils;
import keystrokesmod.utility.Utils;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.network.Packet;
import net.minecraft.network.handshake.client.C00Handshake;
import net.minecraft.network.login.client.C00PacketLoginStart;
import net.minecraft.network.login.client.C01PacketEncryptionResponse;
import net.minecraft.network.play.client.C02PacketUseEntity;
import net.minecraft.network.play.client.C03PacketPlayer;
import net.minecraft.network.play.client.C0FPacketConfirmTransaction;
import net.minecraft.network.status.client.C00PacketServerQuery;
import net.minecraft.network.status.client.C01PacketPing;

import java.awt.*;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;

public class FakeLag extends Module {
    private final SliderSetting minDelay = new SliderSetting("Min Delay", 2, 0, 20, 1, "s");
    private final SliderSetting maxDistance = new SliderSetting("Max Distance", 4.5, 1.0, 10.0, 0.1, " blocks");
    private final SliderSetting maxTicks = new SliderSetting("Max Ticks", 45, 5, 120, 1);
    private final ButtonSetting showTicks = new ButtonSetting("Show Ticks", true);
    private final ButtonSetting stopOnAttack = new ButtonSetting("Stop On Attack", true);

    private final Queue<Packet<?>> outbound = new ConcurrentLinkedQueue<>();
    private boolean spoofing;
    private double lastDistance;
    private int ticksEnabled;
    private EntityPlayer target;

    public FakeLag() {
        super("FakeLag", category.combat, "Lags outbound packets when approaching target.");
        this.registerSetting(minDelay, maxDistance, maxTicks, showTicks, stopOnAttack);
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
        target = getTarget();
        if (target == null) {
            if (spoofing) stop();
            return;
        }

        double distance = mc.thePlayer.getDistanceToEntity(target);
        if (ticksEnabled >= (int) maxTicks.getInput() || distance > maxDistance.getInput() + 1.0) {
            stop();
            return;
        }

        if (spoofing) {
            ticksEnabled++;
            return;
        }

        if (distance < lastDistance && distance < maxDistance.getInput()) {
            if (ticksEnabled <= -((int) minDelay.getInput()) * 20) {
                spoofing = true;
                ticksEnabled = 0;
            }
        }
        ticksEnabled--;
        lastDistance = distance;
    }

    @EventListener
    public void onSend(SendPacketEvent e) {
        if (!Utils.nullCheck()) return;
        Packet<?> p = e.getPacket();
        if (p == null) return;
        if (PacketUtils.skipSendEvent.contains(p)) return;
        if (p instanceof C00Handshake || p instanceof C00PacketLoginStart || p instanceof C01PacketEncryptionResponse
                || p instanceof C00PacketServerQuery || p instanceof C01PacketPing) return;

        if (stopOnAttack.isToggled() && spoofing && p instanceof C02PacketUseEntity
                && ((C02PacketUseEntity) p).getAction() == C02PacketUseEntity.Action.ATTACK) {
            stop();
            return;
        }

        if (spoofing) {
            outbound.add(p);
            e.cancel();
        }
    }

    @EventListener
    public void onRender2D(Render2DEvent e) {
        if (!Utils.nullCheck() || !showTicks.isToggled() || !spoofing) return;
        ScaledResolution sr = new ScaledResolution(mc);
        String t = "FakeLag: " + ticksEnabled;
        int x = sr.getScaledWidth() / 2 - mc.fontRendererObj.getStringWidth(t) / 2;
        int y = sr.getScaledHeight() / 2 + 15;
        int color = ticksEnabled > maxTicks.getInput() * 0.85 ? Color.RED.getRGB()
                : ticksEnabled > maxTicks.getInput() * 0.65 ? Color.ORANGE.getRGB()
                : ticksEnabled > maxTicks.getInput() * 0.35 ? Color.YELLOW.getRGB()
                : Color.GREEN.getRGB();
        mc.fontRendererObj.drawStringWithShadow(t, x, y, color);
    }

    private EntityPlayer getTarget() {
        EntityPlayer best = null;
        double bestD = 1000;
        for (EntityPlayer p : mc.theWorld.playerEntities) {
            if (p == mc.thePlayer || p.isDead || p.isInvisible()) continue;
            if (AntiBot.isBot(p) || Utils.isFriended(p)) continue;
            double d = mc.thePlayer.getDistanceToEntity(p);
            if (d < bestD) { bestD = d; best = p; }
        }
        return best;
    }

    private void stop() {
        spoofing = false;
        lastDistance = 0;
        ticksEnabled = 0;
        target = null;
        flush();
    }

    private void flush() {
        Packet<?> p;
        while ((p = outbound.poll()) != null) {
            PacketUtils.sendPacketNoEvent(p);
        }
    }
}
