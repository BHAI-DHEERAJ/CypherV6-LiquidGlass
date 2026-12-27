package keystrokesmod.module.impl.combat;

import keystrokesmod.event.network.ReceivePacketEvent;
import keystrokesmod.event.player.PreUpdateEvent;
import keystrokesmod.event.render.Render3DEvent;
import keystrokesmod.event.world.WorldChangeEvent;
import keystrokesmod.eventbus.annotations.EventListener;
import keystrokesmod.module.Module;
import keystrokesmod.module.impl.world.AntiBot;
import keystrokesmod.module.setting.impl.ButtonSetting;
import keystrokesmod.module.setting.impl.SliderSetting;
import keystrokesmod.utility.PacketUtils;
import keystrokesmod.utility.Utils;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.network.Packet;
import net.minecraft.network.play.server.S08PacketPlayerPosLook;
import net.minecraft.network.play.server.S12PacketEntityVelocity;
import net.minecraft.network.play.server.S14PacketEntity;
import net.minecraft.network.play.server.S18PacketEntityTeleport;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.MathHelper;
import org.lwjgl.opengl.GL11;

import java.awt.Color;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;

public class Backtrack extends Module {
    private final SliderSetting maxDelay = new SliderSetting("Max Delay", 400, 50, 2000, 25, "ms");
    private final SliderSetting sensitivity = new SliderSetting("Sensitivity", 100, 0, 300, 1);
    private final SliderSetting range = new SliderSetting("Range", 8.0, 3.0, 40.0, 0.5, " blocks");
    private final ButtonSetting realPosBox = new ButtonSetting("Real Position Box", true);

    private final Queue<Timed> inbound = new ConcurrentLinkedQueue<>();
    private EntityPlayer target;
    private AxisAlignedBB targetPos;
    private boolean spoofing;

    public Backtrack() {
        super("Backtrack", category.combat, "Delays inbound packets to hit target at old position.");
        this.registerSetting(maxDelay, sensitivity, range, realPosBox);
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

        target = getTarget(target);
        if (target == null) {
            stop();
            return;
        }

        if (targetPos != null) {
            double realDist = mc.thePlayer.getDistanceToEntity(target);
            double trackedDist = getDistanceToAxis(targetPos);
            if (trackedDist + ((sensitivity.getInput() - 100.0) / 100.0) < realDist) {
                // target moved away from tracked old pos; release
                flush();
                spoofing = false;
            } else {
                spoofing = true;
            }
        } else {
            spoofing = false;
        }

        // safety max delay
        long now = System.currentTimeMillis();
        long d = (long) maxDelay.getInput();
        Timed t;
        while ((t = inbound.peek()) != null) {
            if (now - t.time < d) break;
            inbound.poll();
            PacketUtils.receivePacketNoEvent(t.packet);
        }
    }

    @EventListener
    public void onReceive(ReceivePacketEvent e) {
        if (!Utils.nullCheck()) return;
        Packet<?> p = e.getPacket();
        if (p == null) return;
        if (PacketUtils.isReplayed(p) || PacketUtils.skipReceiveEvent.contains(p)) return;

        // Track target position from movement packets (even before cancel decision)
        if (p instanceof S18PacketEntityTeleport) {
            S18PacketEntityTeleport tp = (S18PacketEntityTeleport) p;
            if (tp.getEntityId() == mc.thePlayer.getEntityId()) {
                stop();
                return;
            }
            if (target != null && tp.getEntityId() == target.getEntityId()) {
                targetPos = new AxisAlignedBB((tp.getX() / 32.0D) - 0.3D, tp.getY() / 32.0D, (tp.getZ() / 32.0D) - 0.3D,
                        (tp.getX() / 32.0D) + 0.3D, (tp.getY() / 32.0D) + 1.8D, (tp.getZ() / 32.0D) + 0.3D);
            }
        } else if (p instanceof S14PacketEntity) {
            S14PacketEntity ent = (S14PacketEntity) p;
            Entity entity = ent.getEntity(mc.theWorld);
            if (target != null && entity != null && entity.getEntityId() == target.getEntityId() && targetPos != null) {
                targetPos = new AxisAlignedBB(
                        (ent.func_149062_c() / 32.0D) + targetPos.minX,
                        (ent.func_149061_d() / 32.0D) + targetPos.minY,
                        (ent.func_149064_e() / 32.0D) + targetPos.minZ,
                        (ent.func_149062_c() / 32.0D) + targetPos.minX + 0.6D,
                        (ent.func_149061_d() / 32.0D) + targetPos.maxY,
                        (ent.func_149064_e() / 32.0D) + targetPos.minZ + 0.6D);
            }
        } else if (p instanceof S08PacketPlayerPosLook) {
            stop();
            return;
        } else if (p instanceof S12PacketEntityVelocity) {
            S12PacketEntityVelocity vel = (S12PacketEntityVelocity) p;
            if (vel.getEntityID() == mc.thePlayer.getEntityId()) {
                stop();
                return;
            }
        }

        if (spoofing && target != null) {
            inbound.add(new Timed(p, System.currentTimeMillis()));
            e.cancel();
        }
    }

    @EventListener
    public void onRender3D(Render3DEvent event) {
        if (!Utils.nullCheck() || targetPos == null || !realPosBox.isToggled()) return;
        double vx = mc.getRenderManager().viewerPosX;
        double vy = mc.getRenderManager().viewerPosY;
        double vz = mc.getRenderManager().viewerPosZ;
        AxisAlignedBB bb = new AxisAlignedBB(targetPos.minX - vx, targetPos.minY - vy, targetPos.minZ - vz,
                targetPos.maxX - vx, targetPos.maxY - vy, targetPos.maxZ - vz);
        drawBox(bb, new Color(10, 255, 20, 200));
    }

    private EntityPlayer getTarget(EntityPlayer old) {
        EntityPlayer best = null;
        double bestD = range.getInput();
        for (EntityPlayer p : mc.theWorld.playerEntities) {
            if (p == mc.thePlayer || p.isDead || p.isInvisible() || p.isPlayerSleeping()) continue;
            if (AntiBot.isBot(p) || Utils.isFriended(p)) continue;
            double d = mc.thePlayer.getDistanceToEntity(p);
            if (d <= bestD) { bestD = d; best = p; }
        }
        if (old == null) return best;
        if (best == null) return old;
        if (mc.thePlayer.getDistanceToEntity(best) <= mc.thePlayer.getDistanceToEntity(old) - 2.0) return best;
        if (old.isDead || old.isInvisible()) return best;
        return old;
    }

    private static double getDistanceToAxis(AxisAlignedBB aabb) {
        float f = (float) (mc.thePlayer.posX - (aabb.minX + aabb.maxX) / 2.0);
        float f1 = (float) (mc.thePlayer.posY - (aabb.minY + aabb.maxY) / 2.0);
        float f2 = (float) (mc.thePlayer.posZ - (aabb.minZ + aabb.maxZ) / 2.0);
        return MathHelper.sqrt_float(f * f + f1 * f1 + f2 * f2);
    }

    private void stop() {
        spoofing = false;
        target = null;
        targetPos = null;
        flush();
    }

    private void flush() {
        Timed t;
        while ((t = inbound.poll()) != null) {
            PacketUtils.receivePacketNoEvent(t.packet);
        }
    }

    private static void drawBox(AxisAlignedBB bb, Color color) {
        float r = color.getRed() / 255f;
        float g = color.getGreen() / 255f;
        float b = color.getBlue() / 255f;
        float a = color.getAlpha() / 255f;
        GlStateManager.pushMatrix();
        GlStateManager.disableTexture2D();
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, 1, 0);
        GlStateManager.disableDepth();
        GL11.glLineWidth(2.0f);
        Tessellator t = Tessellator.getInstance();
        WorldRenderer wr = t.getWorldRenderer();
        wr.begin(GL11.GL_LINES, DefaultVertexFormats.POSITION_COLOR);
        line(wr, bb.minX, bb.minY, bb.minZ, bb.maxX, bb.minY, bb.minZ, r, g, b, a);
        line(wr, bb.maxX, bb.minY, bb.minZ, bb.maxX, bb.minY, bb.maxZ, r, g, b, a);
        line(wr, bb.maxX, bb.minY, bb.maxZ, bb.minX, bb.minY, bb.maxZ, r, g, b, a);
        line(wr, bb.minX, bb.minY, bb.maxZ, bb.minX, bb.minY, bb.minZ, r, g, b, a);
        line(wr, bb.minX, bb.maxY, bb.minZ, bb.maxX, bb.maxY, bb.minZ, r, g, b, a);
        line(wr, bb.maxX, bb.maxY, bb.minZ, bb.maxX, bb.maxY, bb.maxZ, r, g, b, a);
        line(wr, bb.maxX, bb.maxY, bb.maxZ, bb.minX, bb.maxY, bb.maxZ, r, g, b, a);
        line(wr, bb.minX, bb.maxY, bb.maxZ, bb.minX, bb.maxY, bb.minZ, r, g, b, a);
        line(wr, bb.minX, bb.minY, bb.minZ, bb.minX, bb.maxY, bb.minZ, r, g, b, a);
        line(wr, bb.maxX, bb.minY, bb.minZ, bb.maxX, bb.maxY, bb.minZ, r, g, b, a);
        line(wr, bb.maxX, bb.minY, bb.maxZ, bb.maxX, bb.maxY, bb.maxZ, r, g, b, a);
        line(wr, bb.minX, bb.minY, bb.maxZ, bb.minX, bb.maxY, bb.maxZ, r, g, b, a);
        t.draw();
        GL11.glLineWidth(1.0f);
        GlStateManager.enableDepth();
        GlStateManager.disableBlend();
        GlStateManager.enableTexture2D();
        GlStateManager.popMatrix();
    }

    private static void line(WorldRenderer wr, double x1, double y1, double z1, double x2, double y2, double z2, float r, float g, float b, float a) {
        wr.pos(x1, y1, z1).color(r, g, b, a).endVertex();
        wr.pos(x2, y2, z2).color(r, g, b, a).endVertex();
    }

    private static final class Timed {
        final Packet<?> packet;
        final long time;
        Timed(Packet<?> packet, long time) { this.packet = packet; this.time = time; }
    }
}
