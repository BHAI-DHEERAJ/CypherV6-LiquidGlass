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
    private final SliderSetting trailLength = new SliderSetting("Trail length", 20, 5, 50, 1, "points");
    private final SliderSetting trailFadeTime = new SliderSetting("Trail fade time", 1400, 500, 3000, 100, "ms");
    private final ButtonSetting indicator = new ButtonSetting("Indicator", true);
    private final ButtonSetting scanEffect = new ButtonSetting("Scan effect", true, "Animated scan line around target");
    private final ButtonSetting hitMarker = new ButtonSetting("Hit marker", true, "Show hit marker on successful hit");
    private final SliderSetting animationSpeed = new SliderSetting("Animation speed", 1.0, 0.1, 3.0, 0.1, "x");
    private final ButtonSetting distanceIndicator = new ButtonSetting("Distance indicator", false, "Show distance to target");

    private final EntityPacketDelay delay = new EntityPacketDelay();
    private final Queue<QueuedHit> queuedHits = new ConcurrentLinkedQueue<>();
    private final Deque<TrailPoint> trailPoints = new ArrayDeque<>();

    private EntityPlayer target;
    private long nextQueuedSendMs;
    private long lastTrailMs;
    private long hitMarkerTime = 0L;
    private int consecutiveHits = 0;

    public Backtrack() {
        super("Backtrack", category.combat,
                "Delays inbound target packets for a ghost/lag window and queues out-of-range attacks.");
        this.registerSetting(maxDelay, range, queueHits, releaseDistance, hitTimeout, maxQueued,
                ghostBox, realPosBox, connector, trail, trailLength, trailFadeTime, indicator, scanEffect, 
                hitMarker, animationSpeed, distanceIndicator);
    }

    @Override
    public void onEnable() {
        delay.clear();
        queuedHits.clear();
        trailPoints.clear();
        target = null;
        hitMarkerTime = 0L;
        consecutiveHits = 0;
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
            int maxTrailPoints = (int) trailLength.getInput();
            while (trailPoints.size() > maxTrailPoints) {
                trailPoints.pollFirst();
            }
            long fadeTime = (long) trailFadeTime.getInput();
            while (!trailPoints.isEmpty() && now - trailPoints.peekFirst().time > fadeTime) {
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
            consecutiveHits = 0;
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
            // Trigger hit marker
            hitMarkerTime = now;
            consecutiveHits++;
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

        // Animated time for effects
        final long time = System.currentTimeMillis();
        final float animPhase = (time % 4000L) / 4000f * (float) Math.PI * 2f;
        
        // Calculate delay intensity for effects
        final long held = delay.isIdle() ? 0L : delay.oldestAge(time);
        final float delayIntensity = Math.min(1f, held / 500f);

        if (trail.isToggled() && !trailPoints.isEmpty()) {
            TrailPoint previous = null;
            int index = 0;
            final int count = trailPoints.size();
            for (TrailPoint point : trailPoints) {
                if (previous != null) {
                    final double age = Math.max(0.0, 1.0 - (System.currentTimeMillis() - point.time) / 1400.0);
                    final float progress = (index + 1f) / count;
                    
                    // Animated gradient colors - shift through hue based on position and time
                    final float hue1 = (animPhase + progress * 0.5f) % 1f;
                    final float hue2 = (animPhase + progress * 0.5f + 0.15f) % 1f;
                    final Color c1 = Color.getHSBColor(hue1, 0.7f, 1f);
                    final Color c2 = Color.getHSBColor(hue2, 0.7f, 1f);
                    
                    final int alpha = (int) Math.max(30.0, 200.0 * age * progress);
                    drawGradientLine(previous.x - vx, previous.y - vy, previous.z - vz,
                            point.x - vx, point.y - vy, point.z - vz,
                            new Color(c1.getRed(), c1.getGreen(), c1.getBlue(), Math.min(220, alpha)),
                            new Color(c2.getRed(), c2.getGreen(), c2.getBlue(), Math.min(220, alpha)));
                }
                previous = point;
                index++;
            }
        }

        if (ghostBox.isToggled()) {
            // Pulsing ghost box with animated gradient
            final float pulse = (float) Math.sin(animPhase * 2) * 0.15f + 0.85f;
            final Color baseColor = new Color(92, 235, 170);
            drawCurvedBoxAt(gx - vx, gy - vy, gz - vz, target.width * pulse, target.height * pulse,
                    baseColor, true);
            // Soft glow effect
            drawCurvedBoxAt(gx - vx, gy - vy, gz - vz, target.width * 1.15f, target.height * 1.15f,
                    new Color(baseColor.getRed(), baseColor.getGreen(), baseColor.getBlue(), 40), false);
        }
        if (realPosBox.isToggled()) {
            final Color realColor = new Color(255, 140, 64);
            drawCurvedBoxAt(rx - vx, ry - vy, rz - vz, target.width, target.height,
                    realColor, true);
            // Soft glow
            drawCurvedBoxAt(rx - vx, ry - vy, rz - vz, target.width * 1.12f, target.height * 1.12f,
                    new Color(realColor.getRed(), realColor.getGreen(), realColor.getBlue(), 35), false);
        }
        if (connector.isToggled()) {
            // Animated dashed connector with gradient
            drawAnimatedConnector(gx - vx, gy + target.height * 0.5 - vy, gz - vz,
                    rx - vx, ry + target.height * 0.5 - vy, rz - vz,
                    new Color(255, 205, 120, 170), animPhase);
        }
        if (scanEffect.isToggled()) {
            // Rotating scan line around target
            drawScanEffect(rx - vx, ry - vy, rz - vz, target.width, target.height, animPhase, delayIntensity);
        }
        
        if (distanceIndicator.isToggled()) {
            // Draw distance line from player to ghost position
            double px = mc.thePlayer.posX - vx;
            double py = mc.thePlayer.posY + mc.thePlayer.getEyeHeight() - vy;
            double pz = mc.thePlayer.posZ - vz;
            
            // Line to ghost position
            drawGradientLine(px, py, pz, gx - vx, gy - vy, gz - vz,
                    new Color(100, 200, 255, 150), new Color(100, 200, 255, 80));
            
            // Line to real position
            drawGradientLine(px, py, pz, rx - vx, ry - vy, rz - vz,
                    new Color(255, 150, 100, 150), new Color(255, 150, 100, 80));
        }
    }

    /**
     * Draws a rotating scan line effect around the target.
     */
    private static void drawScanEffect(double x, double y, double z, float width, float height, float phase, float intensity) {
        final double hw = width / 2.0 * 1.2; // Slightly larger than box
        
        GlStateManager.pushMatrix();
        GlStateManager.disableTexture2D();
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE, 1, 0);
        GlStateManager.disableDepth();
        GlStateManager.disableLighting();
        GL11.glEnable(GL11.GL_LINE_SMOOTH);
        GL11.glLineWidth(2.0f);
        
        final Tessellator t = Tessellator.getInstance();
        final WorldRenderer wr = t.getWorldRenderer();
        
        // Draw scanning arc that rotates around target
        wr.begin(GL11.GL_LINE_STRIP, DefaultVertexFormats.POSITION_COLOR);
        final int arcSegments = 20;
        final float arcAngle = (float) Math.PI * 0.6f; // Partial arc
        final float rotation = phase * 2f;
        
        for (int i = 0; i <= arcSegments; i++) {
            final float progress = (float) i / arcSegments;
            final float angle = rotation + progress * arcAngle;
            
            final double px = x + Math.cos(angle) * hw;
            final double pz = z + Math.sin(angle) * hw;
            
            // Gradient from bottom to top
            final float yPos = (float) (y + height * progress);
            final float alpha = (0.3f + 0.5f * intensity) * (float) Math.sin(progress * Math.PI);
            
            // Cyan to purple gradient
            final float r = 0.2f + progress * 0.3f;
            final float g = 0.9f - progress * 0.4f;
            final float b = 0.95f;
            
            wr.pos(px, yPos, pz).color(r, g, b, alpha).endVertex();
        }
        t.draw();
        
        // Second scan line (opposite direction)
        wr.begin(GL11.GL_LINE_STRIP, DefaultVertexFormats.POSITION_COLOR);
        for (int i = 0; i <= arcSegments; i++) {
            final float progress = (float) i / arcSegments;
            final float angle = rotation + (float) Math.PI + progress * arcAngle;
            
            final double px = x + Math.cos(angle) * hw;
            final double pz = z + Math.sin(angle) * hw;
            
            final float yPos = (float) (y + height * (1f - progress));
            final float alpha = (0.2f + 0.4f * intensity) * (float) Math.sin(progress * Math.PI);
            
            final float r = 0.5f + progress * 0.2f;
            final float g = 0.6f - progress * 0.3f;
            final float b = 0.95f;
            
            wr.pos(px, yPos, pz).color(r, g, b, alpha).endVertex();
        }
        t.draw();
        
        GL11.glDisable(GL11.GL_LINE_SMOOTH);
        GL11.glLineWidth(1.0f);
        GlStateManager.enableDepth();
        GlStateManager.disableBlend();
        GlStateManager.enableTexture2D();
        GlStateManager.popMatrix();
    }

    @EventListener
    public void onRender2D(Render2DEvent event) {
        if (!Utils.nullCheck() || !indicator.isToggled() || target == null) {
            return;
        }
        final long now = System.currentTimeMillis();
        final long held = delay.isIdle() ? 0L : delay.oldestAge(now);
        final int queued = queuedHits.size();
        
        // Calculate distances
        final double ghostDist = mc.thePlayer.getDistanceToEntity(target);
        final double[] real = delay.isTracking(target.getEntityId())
                ? delay.estimatePosition(target) : new double[]{target.posX, target.posY, target.posZ};
        final double realDist = real != null ? Math.sqrt(
                Math.pow(mc.thePlayer.posX - real[0], 2) +
                Math.pow(mc.thePlayer.posY + mc.thePlayer.getEyeHeight() - real[1], 2) +
                Math.pow(mc.thePlayer.posZ - real[2], 2)) : ghostDist;
        
        String label = "BACKTRACK  " + held + "ms  " + delay.size() + "pk";
        if (distanceIndicator.isToggled()) {
            label += "  " + String.format("%.1f", ghostDist) + "m / " + String.format("%.1f", realDist) + "m";
        }
        if (queued > 0) {
            label += "  QUEUED " + queued;
        }
        if (consecutiveHits > 0) {
            label += "  HITS " + consecutiveHits;
        }
        
        final ScaledResolution sr = new ScaledResolution(mc);
        final float w = (float) FontManager.productSans16.width(label) + 24f;
        final float h = 24f;
        final float x = (sr.getScaledWidth() - w) / 2f;
        final float y = sr.getScaledHeight() * 0.78f;

        // Animated delay bar
        final float delayProgress = Math.min(1f, held / (float) maxDelay.getInput());
        final float hue = 0.33f - delayProgress * 0.33f; // Green to red
        final Color delayColor = Color.getHSBColor(hue, 0.7f, 1f);
        
        Glass.card(x, y, w, h, h * 0.5f, true);
        
        // Gradient progress bar at bottom
        final float barWidth = Math.max(0f, w - 16f);
        RenderUtils.drawRect2(x + 8f, y + h - 5f, barWidth * delayProgress, 3f,
                new Color(delayColor.getRed(), delayColor.getGreen(), delayColor.getBlue(), 220).getRGB());
        
        // Label text with animated color
        final float textHue = (float) ((now % 6000L) / 6000.0);
        final Color textColor = Color.getHSBColor(0.45f + textHue * 0.1f, 0.5f, 1f);
        FontManager.productSans16.drawCenteredString(label, x + w / 2f, y + 4f,
                textColor.getRGB());

        // Hit marker effect
        if (hitMarker.isToggled() && now - hitMarkerTime < 500L) {
            final float markerProgress = (now - hitMarkerTime) / 500f;
            final float markerAlpha = 1f - markerProgress;
            final float markerSize = 12f + markerProgress * 8f;
            final float cx = sr.getScaledWidth() / 2f;
            final float cy = sr.getScaledHeight() / 2f;
            
            drawHitMarker(cx, cy, markerSize, markerAlpha);
        }
    }

    /**
     * Draws an animated hit marker at the crosshair.
     */
    private void drawHitMarker(float cx, float cy, float size, float alpha) {
        final int a = (int) (alpha * 255);
        final Color color = new Color(255, 80, 80, a);
        final float r = color.getRed() / 255f;
        final float g = color.getGreen() / 255f;
        final float b = color.getBlue() / 255f;
        final float fa = alpha;
        
        GlStateManager.pushMatrix();
        GlStateManager.disableTexture2D();
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, 1, 0);
        GL11.glEnable(GL11.GL_LINE_SMOOTH);
        GL11.glLineWidth(2.5f);
        
        final Tessellator t = Tessellator.getInstance();
        final WorldRenderer wr = t.getWorldRenderer();
        wr.begin(GL11.GL_LINES, DefaultVertexFormats.POSITION_COLOR);
        
        // Draw X marker with animation
        final float offset = size * 0.3f;
        // Top-left to bottom-right
        wr.pos(cx - size, cy - size, 0).color(r, g, b, fa).endVertex();
        wr.pos(cx - offset, cy - offset, 0).color(r, g, b, fa * 0.5f).endVertex();
        // Top-right to bottom-left
        wr.pos(cx + size, cy - size, 0).color(r, g, b, fa).endVertex();
        wr.pos(cx + offset, cy - offset, 0).color(r, g, b, fa * 0.5f).endVertex();
        // Bottom-left to top-right
        wr.pos(cx - size, cy + size, 0).color(r, g, b, fa).endVertex();
        wr.pos(cx - offset, cy + offset, 0).color(r, g, b, fa * 0.5f).endVertex();
        // Bottom-right to top-left
        wr.pos(cx + size, cy + size, 0).color(r, g, b, fa).endVertex();
        wr.pos(cx + offset, cy + offset, 0).color(r, g, b, fa * 0.5f).endVertex();
        
        t.draw();
        
        GL11.glDisable(GL11.GL_LINE_SMOOTH);
        GL11.glLineWidth(1.0f);
        GlStateManager.disableBlend();
        GlStateManager.enableTexture2D();
        GlStateManager.popMatrix();
    }

    private static void drawBoxAt(double x, double y, double z, float width, float height, Color color) {
        final double hw = width / 2.0;
        final AxisAlignedBB bb = new AxisAlignedBB(x - hw, y, z - hw, x + hw, y + height, z + hw);
        drawBox(bb, color);
    }

    private static void drawCurvedBoxAt(double x, double y, double z, float width, float height, Color color, boolean solid) {
        final double hw = width / 2.0;
        final AxisAlignedBB bb = new AxisAlignedBB(x - hw, y, z - hw, x + hw, y + height, z + hw);
        if (solid) {
            drawCurvedBox(bb, color);
        } else {
            drawCurvedOutline(bb, color);
        }
    }

    /**
     * Draws a curved/rounded box with smooth edges using GL11 line loop with bezier curves.
     */
    private static void drawCurvedBox(AxisAlignedBB bb, Color color) {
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
        GL11.glEnable(GL11.GL_LINE_SMOOTH);
        GL11.glLineWidth(2.5f);

        final Tessellator t = Tessellator.getInstance();
        final WorldRenderer wr = t.getWorldRenderer();
        
        // Draw smooth edges with bezier-like interpolation
        wr.begin(GL11.GL_LINE_LOOP, DefaultVertexFormats.POSITION_COLOR);
        
        // Bottom face - curved corners
        final float curve = 0.08f; // Curve factor for corners
        final double cx = (bb.minX + bb.maxX) / 2;
        final double cz = (bb.minZ + bb.maxZ) / 2;
        
        // Generate smooth curve points for each edge
        final int segments = 8;
        for (int i = 0; i < 4; i++) {
            final double startX, startZ, endX, endZ;
            switch (i) {
                case 0: startX = bb.minX; startZ = bb.minZ; endX = bb.maxX; endZ = bb.minZ; break;
                case 1: startX = bb.maxX; startZ = bb.minZ; endX = bb.maxX; endZ = bb.maxZ; break;
                case 2: startX = bb.maxX; startZ = bb.maxZ; endX = bb.minX; endZ = bb.maxZ; break;
                default: startX = bb.minX; startZ = bb.maxZ; endX = bb.minX; endZ = bb.minZ; break;
            }
            
            for (int s = 0; s <= segments; s++) {
                final float progress = (float) s / segments;
                final double px = startX + (endX - startX) * progress;
                final double pz = startZ + (endZ - startZ) * progress;
                wr.pos(px, bb.minY, pz).color(r, g, b, a).endVertex();
            }
        }
        t.draw();
        
        // Top face
        wr.begin(GL11.GL_LINE_LOOP, DefaultVertexFormats.POSITION_COLOR);
        for (int i = 0; i < 4; i++) {
            final double startX, startZ, endX, endZ;
            switch (i) {
                case 0: startX = bb.minX; startZ = bb.minZ; endX = bb.maxX; endZ = bb.minZ; break;
                case 1: startX = bb.maxX; startZ = bb.minZ; endX = bb.maxX; endZ = bb.maxZ; break;
                case 2: startX = bb.maxX; startZ = bb.maxZ; endX = bb.minX; endZ = bb.maxZ; break;
                default: startX = bb.minX; startZ = bb.maxZ; endX = bb.minX; endZ = bb.minZ; break;
            }
            
            for (int s = 0; s <= segments; s++) {
                final float progress = (float) s / segments;
                final double px = startX + (endX - startX) * progress;
                final double pz = startZ + (endZ - startZ) * progress;
                wr.pos(px, bb.maxY, pz).color(r, g, b, a).endVertex();
            }
        }
        t.draw();
        
        // Vertical edges
        wr.begin(GL11.GL_LINES, DefaultVertexFormats.POSITION_COLOR);
        line(wr, bb.minX, bb.minY, bb.minZ, bb.minX, bb.maxY, bb.minZ, r, g, b, a);
        line(wr, bb.maxX, bb.minY, bb.minZ, bb.maxX, bb.maxY, bb.minZ, r, g, b, a);
        line(wr, bb.maxX, bb.minY, bb.maxZ, bb.maxX, bb.maxY, bb.maxZ, r, g, b, a);
        line(wr, bb.minX, bb.minY, bb.maxZ, bb.minX, bb.maxY, bb.maxZ, r, g, b, a);
        t.draw();

        GL11.glDisable(GL11.GL_LINE_SMOOTH);
        GL11.glLineWidth(1.0f);
        GlStateManager.enableDepth();
        GlStateManager.disableBlend();
        GlStateManager.enableTexture2D();
        GlStateManager.popMatrix();
    }

    /**
     * Draws a soft curved outline for glow effects.
     */
    private static void drawCurvedOutline(AxisAlignedBB bb, Color color) {
        final float r = color.getRed() / 255f;
        final float g = color.getGreen() / 255f;
        final float b = color.getBlue() / 255f;
        final float a = color.getAlpha() / 255f;

        GlStateManager.pushMatrix();
        GlStateManager.disableTexture2D();
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE, 1, 0);
        GlStateManager.disableDepth();
        GlStateManager.disableLighting();
        GL11.glEnable(GL11.GL_LINE_SMOOTH);
        GL11.glLineWidth(4.0f);

        final Tessellator t = Tessellator.getInstance();
        final WorldRenderer wr = t.getWorldRenderer();
        
        // Draw soft glowing edges
        wr.begin(GL11.GL_LINE_LOOP, DefaultVertexFormats.POSITION_COLOR);
        final int segments = 12;
        for (int i = 0; i < 4; i++) {
            final double startX, startZ, endX, endZ;
            switch (i) {
                case 0: startX = bb.minX; startZ = bb.minZ; endX = bb.maxX; endZ = bb.minZ; break;
                case 1: startX = bb.maxX; startZ = bb.minZ; endX = bb.maxX; endZ = bb.maxZ; break;
                case 2: startX = bb.maxX; startZ = bb.maxZ; endX = bb.minX; endZ = bb.maxZ; break;
                default: startX = bb.minX; startZ = bb.maxZ; endX = bb.minX; endZ = bb.minZ; break;
            }
            
            for (int s = 0; s <= segments; s++) {
                final float progress = (float) s / segments;
                final double px = startX + (endX - startX) * progress;
                final double pz = startZ + (endZ - startZ) * progress;
                wr.pos(px, bb.minY, pz).color(r, g, b, a * 0.5f).endVertex();
            }
        }
        t.draw();
        
        wr.begin(GL11.GL_LINE_LOOP, DefaultVertexFormats.POSITION_COLOR);
        for (int i = 0; i < 4; i++) {
            final double startX, startZ, endX, endZ;
            switch (i) {
                case 0: startX = bb.minX; startZ = bb.minZ; endX = bb.maxX; endZ = bb.minZ; break;
                case 1: startX = bb.maxX; startZ = bb.minZ; endX = bb.maxX; endZ = bb.maxZ; break;
                case 2: startX = bb.maxX; startZ = bb.maxZ; endX = bb.minX; endZ = bb.maxZ; break;
                default: startX = bb.minX; startZ = bb.maxZ; endX = bb.minX; endZ = bb.minZ; break;
            }
            
            for (int s = 0; s <= segments; s++) {
                final float progress = (float) s / segments;
                final double px = startX + (endX - startX) * progress;
                final double pz = startZ + (endZ - startZ) * progress;
                wr.pos(px, bb.maxY, pz).color(r, g, b, a * 0.5f).endVertex();
            }
        }
        t.draw();

        GL11.glDisable(GL11.GL_LINE_SMOOTH);
        GL11.glLineWidth(1.0f);
        GlStateManager.enableDepth();
        GlStateManager.disableBlend();
        GlStateManager.enableTexture2D();
        GlStateManager.popMatrix();
    }

    /**
     * Draws a line with gradient from color1 to color2.
     */
    private static void drawGradientLine(double x1, double y1, double z1, double x2, double y2, double z2, Color c1, Color c2) {
        final float r1 = c1.getRed() / 255f;
        final float g1 = c1.getGreen() / 255f;
        final float b1 = c1.getBlue() / 255f;
        final float a1 = c1.getAlpha() / 255f;
        
        final float r2 = c2.getRed() / 255f;
        final float g2 = c2.getGreen() / 255f;
        final float b2 = c2.getBlue() / 255f;
        final float a2 = c2.getAlpha() / 255f;

        GlStateManager.pushMatrix();
        GlStateManager.disableTexture2D();
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, 1, 0);
        GlStateManager.disableDepth();
        GlStateManager.disableLighting();
        GL11.glEnable(GL11.GL_LINE_SMOOTH);
        GL11.glLineWidth(2.5f);

        final Tessellator t = Tessellator.getInstance();
        final WorldRenderer wr = t.getWorldRenderer();
        wr.begin(GL11.GL_LINES, DefaultVertexFormats.POSITION_COLOR);
        wr.pos(x1, y1, z1).color(r1, g1, b1, a1).endVertex();
        wr.pos(x2, y2, z2).color(r2, g2, b2, a2).endVertex();
        t.draw();

        GL11.glDisable(GL11.GL_LINE_SMOOTH);
        GL11.glLineWidth(1.0f);
        GlStateManager.enableDepth();
        GlStateManager.disableBlend();
        GlStateManager.enableTexture2D();
        GlStateManager.popMatrix();
    }

    /**
     * Draws an animated dashed connector line with gradient.
     */
    private static void drawAnimatedConnector(double x1, double y1, double z1, double x2, double y2, double z2, Color color, float phase) {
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
        GL11.glEnable(GL11.GL_LINE_SMOOTH);
        GL11.glLineWidth(2.0f);

        final Tessellator t = Tessellator.getInstance();
        final WorldRenderer wr = t.getWorldRenderer();
        wr.begin(GL11.GL_LINES, DefaultVertexFormats.POSITION_COLOR);
        
        // Calculate distance and segments
        final double dx = x2 - x1;
        final double dy = y2 - y1;
        final double dz = z2 - z1;
        final double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
        final int segments = Math.max(4, (int) (distance / 0.3));
        
        // Animated dash pattern
        final float dashLength = 0.4f;
        final float gapLength = 0.2f;
        final float patternLength = dashLength + gapLength;
        final float offset = (phase / (float) (Math.PI * 2)) * patternLength;
        
        for (int i = 0; i < segments; i++) {
            final float progress = (float) i / segments;
            final float nextProgress = (float) (i + 1) / segments;
            
            // Check if this segment is in a dash
            final float posInPattern = ((progress * (float) distance) + offset) % patternLength;
            final float nextPosInPattern = ((nextProgress * (float) distance) + offset) % patternLength;
            
            if (posInPattern < dashLength && nextPosInPattern < dashLength) {
                // Both points in dash
                final double px1 = x1 + dx * progress;
                final double py1 = y1 + dy * progress;
                final double pz1 = z1 + dz * progress;
                final double px2 = x1 + dx * nextProgress;
                final double py2 = y1 + dy * nextProgress;
                final double pz2 = z1 + dz * nextProgress;
                
                // Gradient alpha based on position
                final float segAlpha = a * (0.4f + 0.6f * (float) Math.sin(progress * Math.PI));
                wr.pos(px1, py1, pz1).color(r, g, b, segAlpha).endVertex();
                wr.pos(px2, py2, pz2).color(r, g, b, segAlpha).endVertex();
            }
        }
        t.draw();

        GL11.glDisable(GL11.GL_LINE_SMOOTH);
        GL11.glLineWidth(1.0f);
        GlStateManager.enableDepth();
        GlStateManager.disableBlend();
        GlStateManager.enableTexture2D();
        GlStateManager.popMatrix();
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
