package keystrokesmod.module.impl.combat;

import keystrokesmod.event.network.ReceivePacketEvent;
import keystrokesmod.event.network.SendPacketEvent;
import keystrokesmod.event.player.PreUpdateEvent;
import keystrokesmod.event.render.Render2DEvent;
import keystrokesmod.event.render.Render3DEvent;
import keystrokesmod.event.world.WorldChangeEvent;
import keystrokesmod.eventbus.annotations.EventListener;
import keystrokesmod.mixins.impl.network.C02PacketUseEntityAccessor;
import keystrokesmod.module.Module;
import keystrokesmod.module.ModuleManager;
import keystrokesmod.module.impl.world.AntiBot;
import keystrokesmod.module.setting.impl.ButtonSetting;
import keystrokesmod.module.setting.impl.SliderSetting;
import keystrokesmod.utility.PacketUtils;
import keystrokesmod.utility.Utils;
import keystrokesmod.utility.backtrack.EntityPacketDelay;
import keystrokesmod.utility.font.FontManager;
import keystrokesmod.utility.render.Glass;
import keystrokesmod.utility.render.RenderUtils;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.network.Packet;
import net.minecraft.network.play.client.C02PacketUseEntity;
import net.minecraft.util.AxisAlignedBB;
import org.lwjgl.opengl.GL11;

import java.awt.Color;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Rolling inbound delay on the nearest player: the client keeps drawing the target at their old
 * position while the real one keeps moving inside the held packet queue. A second exploit sits on
 * top: attacks clicked while the real target is outside vanilla reach are held and released the
 * moment the real target closes back inside the release distance. That is a real reach hit on the
 * server without ever sending an out-of-range attack.
 */
public class Backtrack extends Module {
    private final SliderSetting maxDelay = new SliderSetting("Max Delay", 350, 50, 1000, 10, "ms");
    private final SliderSetting range = new SliderSetting("Range", 8.0, 3.0, 40.0, 0.5, " blocks");
    private final ButtonSetting queueHits = new ButtonSetting("Queue Hits", true,
            "Hold attacks until the real target is back in reach, then release them.");
    private final SliderSetting releaseDistance = new SliderSetting("Release Distance", 3.0, 2.5, 4.0, 0.05, " blocks");
    private final SliderSetting hitTimeout = new SliderSetting("Hit Timeout", 1500, 250, 5000, 50, "ms");
    private final SliderSetting maxQueued = new SliderSetting("Max Queued", 8, 1, 20, 1);
    private final ButtonSetting ghostBox = new ButtonSetting("Ghost box", true);
    private final ButtonSetting realPosBox = new ButtonSetting("Real position box", true);
    private final ButtonSetting connector = new ButtonSetting("Connector", true);
    private final ButtonSetting trail = new ButtonSetting("Trail", true);
    private final ButtonSetting indicator = new ButtonSetting("Indicator", true);

    private final EntityPacketDelay delay = new EntityPacketDelay();
    private final Queue<QueuedHit> queuedHits = new ConcurrentLinkedQueue<>();
    private final Deque<TrailPoint> trailPoints = new ArrayDeque<>();

    private EntityPlayer target;
    private long nextQueuedSendMs;
    private long lastTrailMs;

    public Backtrack() {
        super("Backtrack", category.combat,
                "Delays inbound target packets for a ghost/lag window and queues out-of-range attacks.");
        this.registerSetting(maxDelay, range, queueHits, releaseDistance, hitTimeout, maxQueued,
                ghostBox, realPosBox, connector, trail, indicator);
    }

    @Override
    public void onEnable() {
        delay.clear();
        queuedHits.clear();
        trailPoints.clear();
        target = null;
    }

    @Override
    public void onDisable() {
        if (!delay.isIdle()) {
            delay.flush();
        } else {
            delay.clear();
        }
        queuedHits.clear();
        trailPoints.clear();
        target = null;
    }

    @EventListener
    public void onWorldChange(WorldChangeEvent event) {
        delay.clear();
        queuedHits.clear();
        trailPoints.clear();
        target = null;
    }

    @EventListener
    public void onPreUpdate(PreUpdateEvent event) {
        if (!Utils.nullCheck()) {
            if (!delay.isIdle()) {
                delay.clear();
            }
            queuedHits.clear();
            trailPoints.clear();
            target = null;
            return;
        }

        final long now = System.currentTimeMillis();
        updateTarget();

        if (target == null) {
            if (!delay.isIdle()) {
                delay.flush();
            }
            queuedHits.clear();
            trailPoints.clear();
            return;
        }

        delay.trackRolling(target.getEntityId(), (long) maxDelay.getInput());
        delay.release(now);

        if (trail.isToggled() && now - lastTrailMs >= 45L) {
            lastTrailMs = now;
            final double[] real = delay.estimatePosition(target);
            if (real != null) {
                trailPoints.addLast(new TrailPoint(real[0], real[1] + target.height * 0.5, real[2], now));
            }
            while (trailPoints.size() > 28) {
                trailPoints.pollFirst();
            }
            while (!trailPoints.isEmpty() && now - trailPoints.peekFirst().time > 1400L) {
                trailPoints.pollFirst();
            }
        }

        releaseQueuedHits(now);
    }

    private void updateTarget() {
        EntityPlayer best = null;
        double bestD = range.getInput();
        for (EntityPlayer player : mc.theWorld.playerEntities) {
            if (!isValidTarget(player)) {
                continue;
            }
            if (isFreezeOwns(player)) {
                continue;
            }
            final double d = mc.thePlayer.getDistanceToEntity(player);
            if (d <= bestD) {
                bestD = d;
                best = player;
            }
        }

        if (target != null && isValidTarget(target) && !isFreezeOwns(target)) {
            final double current = mc.thePlayer.getDistanceToEntity(target);
            if (current <= range.getInput()) {
                if (best == null || current <= mc.thePlayer.getDistanceToEntity(best) + 2.0) {
                    best = target;
                }
            }
        }

        if (best != target) {
            if (!delay.isIdle()) {
                delay.flush();
            }
            queuedHits.clear();
            trailPoints.clear();
            target = best;
        }
    }

    private boolean isValidTarget(EntityPlayer player) {
        if (player == null || player == mc.thePlayer || player.isDead || player.isInvisible()
                || player.isPlayerSleeping() || player.worldObj != mc.theWorld) {
            return false;
        }
        return !AntiBot.isBot(player) && !Utils.isFriended(player);
    }

    private static boolean isFreezeOwns(EntityPlayer player) {
        return ModuleManager.freeze != null && ModuleManager.freeze.isEnabled()
                && ModuleManager.freeze.isFreezing(player);
    }

    @EventListener(priority = 0)
    public void onReceivePacket(ReceivePacketEvent event) {
        if (!Utils.nullCheck()) {
            return;
        }
        final Packet<?> raw = event.getPacket();
        if (raw == null) {
            return;
        }
        if (PacketUtils.isReplayed(raw) || PacketUtils.skipReceiveEvent.contains(raw)) {
            return;
        }

        final EntityPlayer t = target;
        if (t == null || isFreezeOwns(t)) {
            return;
        }
        final int id = EntityPacketDelay.entityIdOf(raw);
        if (id == -1 || id != t.getEntityId()) {
            return;
        }
        if (id == mc.thePlayer.getEntityId()) {
            return;
        }
        if (!delay.isTracking(id)) {
            return;
        }
        if (delay.hold(raw)) {
            event.cancel();
        }
    }

    @EventListener(priority = 5)
    public void onSendPacket(SendPacketEvent event) {
        if (!queueHits.isToggled() || !Utils.nullCheck()) {
            return;
        }
        final Packet<?> raw = event.getPacket();
        if (!(raw instanceof C02PacketUseEntity)) {
            return;
        }
        if (PacketUtils.skipSendEvent.contains(raw)) {
            return;
        }

        final C02PacketUseEntity use = (C02PacketUseEntity) raw;
        if (use.getAction() != C02PacketUseEntity.Action.ATTACK) {
            return;
        }

        final EntityPlayer t = target;
        if (t == null || isFreezeOwns(t)) {
            return;
        }
        final int id = ((C02PacketUseEntityAccessor) (Object) use).getEntityId();
        if (id != t.getEntityId()) {
            return;
        }

        final double realDist = realDistance(t, id);
        if (realDist <= releaseDistance.getInput()) {
            return;
        }

        final int limit = Math.max(1, (int) Math.round(maxQueued.getInput()));
        while (queuedHits.size() >= limit) {
            queuedHits.poll();
        }
        queuedHits.add(new QueuedHit(use, id, System.currentTimeMillis()));
        event.cancel();
    }

    private void releaseQueuedHits(long now) {
        while (true) {
            final QueuedHit head = queuedHits.peek();
            if (head == null) {
                return;
            }
            if (now - head.time > (long) hitTimeout.getInput()) {
                queuedHits.poll();
                continue;
            }
            final EntityPlayer t = target;
            if (t == null || t.getEntityId() != head.entityId || t.isDead) {
                queuedHits.poll();
                continue;
            }
            if (isFreezeOwns(t)) {
                return;
            }
            if (now < nextQueuedSendMs) {
                return;
            }
            if (realDistance(t, head.entityId) > releaseDistance.getInput()) {
                return;
            }

            queuedHits.poll();
            PacketUtils.sendPacketNoEvent(head.packet);
            nextQueuedSendMs = now + 45L;
            return;
        }
    }

    private double realDistance(EntityPlayer player, int id) {
        double x = player.posX;
        double y = player.posY;
        double z = player.posZ;
        if (delay.isTracking(id)) {
            final double[] real = delay.estimatePosition(player);
            if (real != null) {
                x = real[0];
                y = real[1];
                z = real[2];
            }
        }
        final double eyeY = mc.thePlayer.posY + mc.thePlayer.getEyeHeight();
        final double dx = x - mc.thePlayer.posX;
        final double dy = (y + player.height * 0.5) - eyeY;
        final double dz = z - mc.thePlayer.posZ;
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    @EventListener
    public void onRender3D(Render3DEvent event) {
        if (!Utils.nullCheck() || target == null || target.isDead) {
            return;
        }
        final float partial = event.getPartialTicks();
        final double vx = mc.getRenderManager().viewerPosX;
        final double vy = mc.getRenderManager().viewerPosY;
        final double vz = mc.getRenderManager().viewerPosZ;

        final double gx = target.lastTickPosX + (target.posX - target.lastTickPosX) * partial;
        final double gy = target.lastTickPosY + (target.posY - target.lastTickPosY) * partial;
        final double gz = target.lastTickPosZ + (target.posZ - target.lastTickPosZ) * partial;

        final double[] real = delay.isTracking(target.getEntityId())
                ? delay.estimatePosition(target) : new double[]{target.posX, target.posY, target.posZ};
        final double rx = real != null ? real[0] : target.posX;
        final double ry = real != null ? real[1] : target.posY;
        final double rz = real != null ? real[2] : target.posZ;

        if (trail.isToggled() && !trailPoints.isEmpty()) {
            TrailPoint previous = null;
            int index = 0;
            final int count = trailPoints.size();
            for (TrailPoint point : trailPoints) {
                if (previous != null) {
                    final double age = Math.max(0.0, 1.0 - (System.currentTimeMillis() - point.time) / 1400.0);
                    final int alpha = (int) Math.max(20.0, 150.0 * age * ((index + 1.0) / count));
                    drawLine(previous.x - vx, previous.y - vy, previous.z - vz,
                            point.x - vx, point.y - vy, point.z - vz,
                            new Color(110, 255, 180, Math.min(190, alpha)));
                }
                previous = point;
                index++;
            }
        }

        if (ghostBox.isToggled()) {
            drawBoxAt(gx - vx, gy - vy, gz - vz, target.width, target.height,
                    new Color(92, 235, 170, 195));
        }
        if (realPosBox.isToggled()) {
            drawBoxAt(rx - vx, ry - vy, rz - vz, target.width, target.height,
                    new Color(255, 140, 64, 195));
        }
        if (connector.isToggled()) {
            drawLine(gx - vx, gy + target.height * 0.5 - vy, gz - vz,
                    rx - vx, ry + target.height * 0.5 - vy, rz - vz,
                    new Color(255, 205, 120, 170));
        }
    }

    @EventListener
    public void onRender2D(Render2DEvent event) {
        if (!Utils.nullCheck() || !indicator.isToggled() || target == null) {
            return;
        }
        final long now = System.currentTimeMillis();
        final long held = delay.isIdle() ? 0L : delay.oldestAge(now);
        final int queued = queuedHits.size();
        final String label = "BACKTRACK  " + held + "ms  " + delay.size() + "pk"
                + (queued > 0 ? "  QUEUED " + queued : "");
        final ScaledResolution sr = new ScaledResolution(mc);
        final float w = (float) FontManager.productSans16.width(label) + 20f;
        final float h = 22f;
        final float x = (sr.getScaledWidth() - w) / 2f;
        final float y = sr.getScaledHeight() * 0.78f;

        Glass.card(x, y, w, h, h * 0.5f, true);
        FontManager.productSans16.drawCenteredString(label, x + w / 2f, y + 4f,
                new Color(150, 248, 196, 238).getRGB());
        if (queued > 0) {
            final float bar = Math.min(1f, queued / (float) Math.max(1, (int) Math.round(maxQueued.getInput())));
            RenderUtils.drawRect2(x + 8f, y + h - 4f, Math.max(0f, w - 16f) * bar, 2f,
                    new Color(255, 180, 86, 235).getRGB());
        }
    }

    private static void drawBoxAt(double x, double y, double z, float width, float height, Color color) {
        final double hw = width / 2.0;
        final AxisAlignedBB bb = new AxisAlignedBB(x - hw, y, z - hw, x + hw, y + height, z + hw);
        drawBox(bb, color);
    }

    private static void drawBox(AxisAlignedBB bb, Color color) {
        final float r = color.getRed() / 255f;
        final float g = color.getGreen() / 255f;
        final float b = color.getBlue() / 255f;
        final float a = color.getAlpha() / 255f;

        GlStateManager.pushMatrix();
        GlStateManager.disableTexture2D();
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, 1, 0);
        GlStateManager.disableDepth();
        GlStateManager.disableLighting();
        GL11.glLineWidth(2.0f);

        final Tessellator t = Tessellator.getInstance();
        final WorldRenderer wr = t.getWorldRenderer();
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

    private static void drawLine(double x1, double y1, double z1, double x2, double y2, double z2, Color color) {
        final float r = color.getRed() / 255f;
        final float g = color.getGreen() / 255f;
        final float b = color.getBlue() / 255f;
        final float a = color.getAlpha() / 255f;

        GlStateManager.pushMatrix();
        GlStateManager.disableTexture2D();
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, 1, 0);
        GlStateManager.disableDepth();
        GlStateManager.disableLighting();
        GL11.glLineWidth(2.0f);

        final Tessellator t = Tessellator.getInstance();
        final WorldRenderer wr = t.getWorldRenderer();
        wr.begin(GL11.GL_LINES, DefaultVertexFormats.POSITION_COLOR);
        line(wr, x1, y1, z1, x2, y2, z2, r, g, b, a);
        t.draw();

        GL11.glLineWidth(1.0f);
        GlStateManager.enableDepth();
        GlStateManager.disableBlend();
        GlStateManager.enableTexture2D();
        GlStateManager.popMatrix();
    }

    private static void line(WorldRenderer wr, double x1, double y1, double z1,
                             double x2, double y2, double z2,
                             float r, float g, float b, float a) {
        wr.pos(x1, y1, z1).color(r, g, b, a).endVertex();
        wr.pos(x2, y2, z2).color(r, g, b, a).endVertex();
    }

    private static final class QueuedHit {
        final C02PacketUseEntity packet;
        final int entityId;
        final long time;

        QueuedHit(C02PacketUseEntity packet, int entityId, long time) {
            this.packet = packet;
            this.entityId = entityId;
            this.time = time;
        }
    }

    private static final class TrailPoint {
        final double x;
        final double y;
        final double z;
        final long time;

        TrailPoint(double x, double y, double z, long time) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.time = time;
        }
    }
}
