package keystrokesmod.module.impl.combat;

import keystrokesmod.event.network.AttackEntityEvent;
import keystrokesmod.event.network.ReceivePacketEvent;
import keystrokesmod.event.player.PreUpdateEvent;
import keystrokesmod.event.render.Render2DEvent;
import keystrokesmod.event.render.Render3DEvent;
import keystrokesmod.event.world.WorldChangeEvent;
import keystrokesmod.eventbus.annotations.EventListener;
import keystrokesmod.module.Module;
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
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.network.Packet;
import net.minecraft.network.play.client.C02PacketUseEntity;
import net.minecraft.util.AxisAlignedBB;
import org.lwjgl.opengl.GL11;

import java.awt.Color;

/**
 * Freeze module with Backtrack-style visuals.
 * 
 * Logic: Hit enemy → hold ALL their position packets for X seconds (they appear frozen
 * in place) → release all held packets (they suddenly jump to real position) → send burst
 * of attacks to their real position.
 * 
 * The target is completely stuck - no movement updates reach the client during freeze.
 * This is the same packet-holding mechanism as Backtrack, but with a fixed duration
 * and attack burst instead of rolling delay.
 */
public class FreezeEnhanced extends Module {
    private final SliderSetting freezeDuration = new SliderSetting("Freeze Time", 1500, 100, 5000, 50, "ms");
    private final SliderSetting burstAttacks = new SliderSetting("Burst Attacks", 8, 1, 20, 1, "attacks");
    private final SliderSetting burstDelay = new SliderSetting("Burst Delay", 50, 10, 200, 5, "ms");
    private final SliderSetting triggerRange = new SliderSetting("Trigger Range", 5.0, 2.0, 8.0, 0.5, "blocks");
    private final ButtonSetting onlyPlayers = new ButtonSetting("Players only", true);
    
    // Visuals (Backtrack-style)
    private final ButtonSetting showFrozenBox = new ButtonSetting("Frozen position box", true);
    private final ButtonSetting showRealBox = new ButtonSetting("Real position box", true);
    private final ButtonSetting showConnector = new ButtonSetting("Connector line", true);
    private final ButtonSetting showScanEffect = new ButtonSetting("Scan effect", true);
    private final ButtonSetting showIndicator = new ButtonSetting("HUD indicator", true);
    private final SliderSetting animationSpeed = new SliderSetting("Animation speed", 1.0, 0.1, 3.0, 0.1, "x");

    private final EntityPacketDelay packetDelay = new EntityPacketDelay();

    // Freeze state
    private int frozenEntityId = -1;
    private long freezeStartTime = 0;
    private EntityLivingBase frozenTarget = null;
    private boolean isFrozen = false;

    // Burst state
    private boolean isBursting = false;
    private int burstRemaining = 0;
    private long nextBurstTime = 0;
    private EntityLivingBase burstTarget = null;

    public FreezeEnhanced() {
        super("FreezeEnhanced", category.combat,
                "Freezes target in place for X seconds then attacks. Backtrack-style visuals.");
        this.registerSetting(freezeDuration, burstAttacks, burstDelay, triggerRange, onlyPlayers,
                showFrozenBox, showRealBox, showConnector, showScanEffect, showIndicator, animationSpeed);
    }

    @Override
    public void onEnable() {
        packetDelay.clear();
        resetState();
    }

    @Override
    public void onDisable() {
        if (isFrozen) {
            releaseFreeze();
        }
        packetDelay.clear();
        resetState();
    }

    @EventListener
    public void onWorldChange(WorldChangeEvent event) {
        packetDelay.clear();
        resetState();
    }

    private void resetState() {
        frozenEntityId = -1;
        freezeStartTime = 0;
        frozenTarget = null;
        isFrozen = false;
        isBursting = false;
        burstRemaining = 0;
        nextBurstTime = 0;
        burstTarget = null;
    }

    /**
     * When we attack an enemy, start freezing their packets.
     */
    @EventListener(priority = -10)
    public void onAttackEntity(AttackEntityEvent event) {
        if (!Utils.nullCheck()) return;
        
        Entity target = event.getTarget();
        if (!(target instanceof EntityLivingBase)) return;
        
        EntityLivingBase living = (EntityLivingBase) target;
        if (!isValidTarget(living)) return;
        if (mc.thePlayer.getDistanceToEntity(living) > triggerRange.getInput()) return;
        
        // Already frozen? Ignore
        if (isFrozen && frozenEntityId == living.getEntityId()) return;
        
        // Release any existing freeze first
        if (isFrozen) {
            releaseFreeze();
        }
        
        // Start new freeze
        startFreeze(living);
    }

    private void startFreeze(EntityLivingBase target) {
        frozenTarget = target;
        frozenEntityId = target.getEntityId();
        freezeStartTime = System.currentTimeMillis();
        isFrozen = true;
        
        // Hold all packets for this entity for the freeze duration
        packetDelay.trackFrozen(target.getEntityId(), (long) freezeDuration.getInput());
    }

    private void releaseFreeze() {
        if (!isFrozen) return;
        
        // Release all held packets (target jumps to real position)
        if (!packetDelay.isIdle()) {
            packetDelay.flush();
        }
        
        // Start burst attack phase
        startBurst();
        
        isFrozen = false;
        frozenEntityId = -1;
        frozenTarget = null;
    }

    private void startBurst() {
        if (frozenTarget == null || frozenTarget.isDead) return;
        
        burstTarget = frozenTarget;
        burstRemaining = (int) burstAttacks.getInput();
        nextBurstTime = System.currentTimeMillis() + 50; // Small delay before first attack
        isBursting = true;
    }

    /**
     * Hold all incoming packets for the frozen entity.
     */
    @EventListener(priority = 10)
    public void onReceivePacket(ReceivePacketEvent event) {
        if (!Utils.nullCheck() || !isFrozen) return;
        
        Packet<?> packet = event.getPacket();
        if (packet == null) return;
        if (PacketUtils.isReplayed(packet) || PacketUtils.skipReceiveEvent.contains(packet)) return;
        
        int entityId = EntityPacketDelay.entityIdOf(packet);
        if (entityId != frozenEntityId) return;
        if (!packetDelay.isTracking(entityId)) return;
        
        // Hold the packet (target stays frozen)
        if (packetDelay.hold(packet)) {
            event.cancel();
        }
    }

    /**
     * Main update loop - handle freeze timeout and burst attacks.
     */
    @EventListener
    public void onPreUpdate(PreUpdateEvent event) {
        if (!Utils.nullCheck()) {
            if (isFrozen) releaseFreeze();
            if (isBursting) isBursting = false;
            return;
        }

        long now = System.currentTimeMillis();

        // Handle active freeze
        if (isFrozen) {
            // Check if target is still valid
            if (frozenTarget == null || !isValidTarget(frozenTarget)) {
                packetDelay.clear();
                resetState();
                return;
            }
            
            // Check if freeze duration expired
            if (now >= freezeStartTime + (long) freezeDuration.getInput()) {
                releaseFreeze();
            }
        }

        // Handle burst attack phase
        if (isBursting && now >= nextBurstTime) {
            if (burstTarget == null || burstTarget.isDead || !isValidTarget(burstTarget)) {
                isBursting = false;
                return;
            }
            
            // Check distance
            double dist = mc.thePlayer.getDistanceToEntity(burstTarget);
            if (dist > triggerRange.getInput() + 2.0) {
                // Target moved too far, stop burst
                isBursting = false;
                return;
            }
            
            // Send attack packet
            PacketUtils.sendPacketNoEvent(new C02PacketUseEntity(burstTarget, C02PacketUseEntity.Action.ATTACK));
            
            burstRemaining--;
            nextBurstTime = now + (long) burstDelay.getInput();
            
            if (burstRemaining <= 0) {
                isBursting = false;
                burstTarget = null;
            }
        }
    }

    private boolean isValidTarget(EntityLivingBase entity) {
        if (entity == null || entity.isDead || entity == mc.thePlayer) return false;
        if (entity.worldObj != mc.theWorld) return false;
        if (onlyPlayers.isToggled() && !(entity instanceof EntityPlayer)) return false;
        if (entity instanceof EntityPlayer) {
            if (AntiBot.isBot(entity) || Utils.isFriended((EntityPlayer) entity)) return false;
        }
        return mc.theWorld.loadedEntityList.contains(entity);
    }

    // ==================== RENDERING (Backtrack-style) ====================

    @EventListener
    public void onRender3D(Render3DEvent event) {
        if (!Utils.nullCheck()) return;
        
        float partialTicks = event.getPartialTicks();
        double viewerX = mc.getRenderManager().viewerPosX;
        double viewerY = mc.getRenderManager().viewerPosY;
        double viewerZ = mc.getRenderManager().viewerPosZ;
        
        long now = System.currentTimeMillis();
        float animPhase = (now % 4000L) / 4000f * (float) Math.PI * 2f;
        float speed = (float) animationSpeed.getInput();

        // Render frozen target
        if (isFrozen && frozenTarget != null && !frozenTarget.isDead) {
            Entity entity = frozenTarget;
            
            // Interpolated position (frozen in place)
            double frozenX = entity.lastTickPosX + (entity.posX - entity.lastTickPosX) * partialTicks - viewerX;
            double frozenY = entity.lastTickPosY + (entity.posY - entity.lastTickPosY) * partialTicks - viewerY;
            double frozenZ = entity.lastTickPosZ + (entity.posZ - entity.lastTickPosZ) * partialTicks - viewerZ;
            
            // Frozen position box (cyan/blue)
            if (showFrozenBox.isToggled()) {
                float pulse = (float) Math.sin(animPhase * 2 * speed) * 0.08f + 0.92f;
                drawCurvedBox(frozenX, frozenY, frozenZ, entity.width * pulse, entity.height * pulse,
                        new Color(92, 220, 255, 200));
                // Glow
                drawCurvedBox(frozenX, frozenY, frozenZ, entity.width * 1.15f, entity.height * 1.15f,
                        new Color(92, 220, 255, 50), true);
            }
            
            // Real position box (where they actually are)
            double[] realPos = packetDelay.estimatePosition(entity);
            if (realPos != null) {
                double realX = realPos[0] - viewerX;
                double realY = realPos[1] - viewerY;
                double realZ = realPos[2] - viewerZ;
                
                if (showRealBox.isToggled()) {
                    float hue = (float) ((now % 3000L) / 3000.0);
                    Color realColor = Color.getHSBColor(0.0f + hue * 0.1f, 0.8f, 1f);
                    drawCurvedBox(realX, realY, realZ, entity.width, entity.height,
                            new Color(realColor.getRed(), realColor.getGreen(), realColor.getBlue(), 190));
                    drawCurvedBox(realX, realY, realZ, entity.width * 1.12f, entity.height * 1.12f,
                            new Color(realColor.getRed(), realColor.getGreen(), realColor.getBlue(), 40), true);
                }
                
                // Connector line
                if (showConnector.isToggled()) {
                    drawAnimatedConnector(frozenX, frozenY + entity.height * 0.5, frozenZ,
                            realX, realY + entity.height * 0.5, realZ,
                            new Color(255, 120, 120, 160), animPhase * speed);
                }
                
                // Scan effect
                if (showScanEffect.isToggled()) {
                    drawScanEffect(realX, realY, realZ, entity.width, entity.height, animPhase * speed);
                }
            }
        }

        // Render burst target
        if (isBursting && burstTarget != null && !burstTarget.isDead) {
            Entity entity = burstTarget;
            double x = entity.lastTickPosX + (entity.posX - entity.lastTickPosX) * partialTicks - viewerX;
            double y = entity.lastTickPosY + (entity.posY - entity.lastTickPosY) * partialTicks - viewerY;
            double z = entity.lastTickPosZ + (entity.posZ - entity.lastTickPosZ) * partialTicks - viewerZ;
            drawCurvedBox(x, y, z, entity.width, entity.height, new Color(255, 176, 64, 200));
        }
    }

    @EventListener
    public void onRender2D(Render2DEvent event) {
        if (!Utils.nullCheck() || !showIndicator.isToggled()) return;
        
        long now = System.currentTimeMillis();
        String label = null;
        double progress = 0.0;
        Color color = new Color(120, 224, 255, 240);

        if (isFrozen && frozenTarget != null) {
            long total = (long) freezeDuration.getInput();
            long elapsed = now - freezeStartTime;
            long remaining = Math.max(0, total - elapsed);
            label = "FROZEN  " + frozenTarget.getName() + "  " + String.format("%.1fs", remaining / 1000.0);
            progress = (double) elapsed / (double) total;
            color = new Color(92, 220, 255, 240);
        } else if (isBursting && burstTarget != null) {
            int total = (int) burstAttacks.getInput();
            int done = total - burstRemaining;
            label = "BURST  " + done + "/" + total;
            progress = (double) done / (double) total;
            color = new Color(255, 170, 72, 240);
        }

        if (label == null) return;

        ScaledResolution sr = new ScaledResolution(mc);
        float w = (float) FontManager.productSans16.width(label) + 24f;
        float h = 26f;
        float x = (sr.getScaledWidth() - w) / 2f;
        float y = sr.getScaledHeight() * 0.72f;

        Glass.card(x, y, w, h, h * 0.5f, true);
        FontManager.productSans16.drawCenteredString(label, x + w / 2f, y + 5f, color.getRGB());
        
        // Progress bar
        float barW = Math.max(0f, w - 16f);
        RenderUtils.drawRect2(x + 8f, y + h - 5f, barW * Math.max(0.0, Math.min(1.0, progress)), 3f,
                color.getRGB());
    }

    // ==================== DRAWING METHODS (Backtrack-style curved boxes) ====================

    private void drawCurvedBox(double x, double y, double z, float width, float height, Color color) {
        drawCurvedBox(x, y, z, width, height, color, false);
    }

    private void drawCurvedBox(double x, double y, double z, float width, float height, Color color, boolean glow) {
        double hw = width / 2.0;
        AxisAlignedBB bb = new AxisAlignedBB(x - hw, y, z - hw, x + hw, y + height, z + hw);
        
        float r = color.getRed() / 255f;
        float g = color.getGreen() / 255f;
        float b = color.getBlue() / 255f;
        float a = color.getAlpha() / 255f;

        GlStateManager.pushMatrix();
        GlStateManager.disableTexture2D();
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, 1, 0);
        GlStateManager.disableDepth();
        GlStateManager.disableLighting();
        GL11.glEnable(GL11.GL_LINE_SMOOTH);
        GL11.glLineWidth(glow ? 4.0f : 2.5f);

        Tessellator tess = Tessellator.getInstance();
        WorldRenderer wr = tess.getWorldRenderer();
        
        // Bottom face
        wr.begin(GL11.GL_LINE_LOOP, DefaultVertexFormats.POSITION_COLOR);
        int segments = glow ? 12 : 8;
        addCurvedEdge(wr, bb.minX, bb.minZ, bb.maxX, bb.minZ, bb.minY, r, g, b, a, segments);
        addCurvedEdge(wr, bb.maxX, bb.minZ, bb.maxX, bb.maxZ, bb.minY, r, g, b, a, segments);
        addCurvedEdge(wr, bb.maxX, bb.maxZ, bb.minX, bb.maxZ, bb.minY, r, g, b, a, segments);
        addCurvedEdge(wr, bb.minX, bb.maxZ, bb.minX, bb.minZ, bb.minY, r, g, b, a, segments);
        tess.draw();
        
        // Top face
        wr.begin(GL11.GL_LINE_LOOP, DefaultVertexFormats.POSITION_COLOR);
        addCurvedEdge(wr, bb.minX, bb.minZ, bb.maxX, bb.minZ, bb.maxY, r, g, b, a, segments);
        addCurvedEdge(wr, bb.maxX, bb.minZ, bb.maxX, bb.maxZ, bb.maxY, r, g, b, a, segments);
        addCurvedEdge(wr, bb.maxX, bb.maxZ, bb.minX, bb.maxZ, bb.maxY, r, g, b, a, segments);
        addCurvedEdge(wr, bb.minX, bb.maxZ, bb.minX, bb.minZ, bb.maxY, r, g, b, a, segments);
        tess.draw();
        
        // Vertical edges
        wr.begin(GL11.GL_LINES, DefaultVertexFormats.POSITION_COLOR);
        line(wr, bb.minX, bb.minY, bb.minZ, bb.minX, bb.maxY, bb.minZ, r, g, b, a);
        line(wr, bb.maxX, bb.minY, bb.minZ, bb.maxX, bb.maxY, bb.minZ, r, g, b, a);
        line(wr, bb.maxX, bb.minY, bb.maxZ, bb.maxX, bb.maxY, bb.maxZ, r, g, b, a);
        line(wr, bb.minX, bb.minY, bb.maxZ, bb.minX, bb.maxY, bb.maxZ, r, g, b, a);
        tess.draw();

        GL11.glDisable(GL11.GL_LINE_SMOOTH);
        GL11.glLineWidth(1.0f);
        GlStateManager.enableDepth();
        GlStateManager.disableBlend();
        GlStateManager.enableTexture2D();
        GlStateManager.popMatrix();
    }

    private void addCurvedEdge(WorldRenderer wr, double x1, double z1, double x2, double z2, double y,
                               float r, float g, float b, float a, int segments) {
        for (int i = 0; i <= segments; i++) {
            float progress = (float) i / segments;
            double px = x1 + (x2 - x1) * progress;
            double pz = z1 + (z2 - z1) * progress;
            wr.pos(px, y, pz).color(r, g, b, a).endVertex();
        }
    }

    private void drawAnimatedConnector(double x1, double y1, double z1, double x2, double y2, double z2,
                                       Color color, float phase) {
        float r = color.getRed() / 255f;
        float g = color.getGreen() / 255f;
        float b = color.getBlue() / 255f;
        float a = color.getAlpha() / 255f;

        GlStateManager.pushMatrix();
        GlStateManager.disableTexture2D();
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, 1, 0);
        GlStateManager.disableDepth();
        GlStateManager.disableLighting();
        GL11.glEnable(GL11.GL_LINE_SMOOTH);
        GL11.glLineWidth(2.0f);

        Tessellator tess = Tessellator.getInstance();
        WorldRenderer wr = tess.getWorldRenderer();
        wr.begin(GL11.GL_LINES, DefaultVertexFormats.POSITION_COLOR);
        
        double dx = x2 - x1;
        double dy = y2 - y1;
        double dz = z2 - z1;
        double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
        int segs = Math.max(4, (int) (dist / 0.3));
        
        float dashLen = 0.4f;
        float gapLen = 0.2f;
        float patternLen = dashLen + gapLen;
        float offset = (phase / (float) (Math.PI * 2)) * patternLen;
        
        for (int i = 0; i < segs; i++) {
            float p1 = (float) i / segs;
            float p2 = (float) (i + 1) / segs;
            
            float pos1 = ((p1 * (float) dist) + offset) % patternLen;
            float pos2 = ((p2 * (float) dist) + offset) % patternLen;
            
            if (pos1 < dashLen && pos2 < dashLen) {
                double px1 = x1 + dx * p1;
                double py1 = y1 + dy * p1;
                double pz1 = z1 + dz * p1;
                double px2 = x1 + dx * p2;
                double py2 = y1 + dy * p2;
                double pz2 = z1 + dz * p2;
                
                float segA = a * (0.4f + 0.6f * (float) Math.sin(p1 * Math.PI));
                wr.pos(px1, py1, pz1).color(r, g, b, segA).endVertex();
                wr.pos(px2, py2, pz2).color(r, g, b, segA).endVertex();
            }
        }
        tess.draw();

        GL11.glDisable(GL11.GL_LINE_SMOOTH);
        GL11.glLineWidth(1.0f);
        GlStateManager.enableDepth();
        GlStateManager.disableBlend();
        GlStateManager.enableTexture2D();
        GlStateManager.popMatrix();
    }

    private void drawScanEffect(double x, double y, double z, float width, float height, float phase) {
        double hw = width / 2.0 * 1.2;
        
        GlStateManager.pushMatrix();
        GlStateManager.disableTexture2D();
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE, 1, 0);
        GlStateManager.disableDepth();
        GlStateManager.disableLighting();
        GL11.glEnable(GL11.GL_LINE_SMOOTH);
        GL11.glLineWidth(2.0f);
        
        Tessellator tess = Tessellator.getInstance();
        WorldRenderer wr = tess.getWorldRenderer();
        
        // Scanning arcs
        int arcSegs = 20;
        float arcAngle = (float) Math.PI * 0.6f;
        float rot = phase * 2f;
        
        wr.begin(GL11.GL_LINE_STRIP, DefaultVertexFormats.POSITION_COLOR);
        for (int i = 0; i <= arcSegs; i++) {
            float p = (float) i / arcSegs;
            float angle = rot + p * arcAngle;
            
            double px = x + Math.cos(angle) * hw;
            double pz = z + Math.sin(angle) * hw;
            float py = (float) (y + height * p);
            float alpha = 0.6f * (float) Math.sin(p * Math.PI);
            
            float r = 0.2f + p * 0.3f;
            float g = 0.9f - p * 0.4f;
            float b = 0.95f;
            
            wr.pos(px, py, pz).color(r, g, b, alpha).endVertex();
        }
        tess.draw();
        
        // Second arc (opposite)
        wr.begin(GL11.GL_LINE_STRIP, DefaultVertexFormats.POSITION_COLOR);
        for (int i = 0; i <= arcSegs; i++) {
            float p = (float) i / arcSegs;
            float angle = rot + (float) Math.PI + p * arcAngle;
            
            double px = x + Math.cos(angle) * hw;
            double pz = z + Math.sin(angle) * hw;
            float py = (float) (y + height * (1f - p));
            float alpha = 0.5f * (float) Math.sin(p * Math.PI);
            
            float r = 0.5f + p * 0.2f;
            float g = 0.6f - p * 0.3f;
            float b = 0.95f;
            
            wr.pos(px, py, pz).color(r, g, b, alpha).endVertex();
        }
        tess.draw();
        
        GL11.glDisable(GL11.GL_LINE_SMOOTH);
        GL11.glLineWidth(1.0f);
        GlStateManager.enableDepth();
        GlStateManager.disableBlend();
        GlStateManager.enableTexture2D();
        GlStateManager.popMatrix();
    }

    private void line(WorldRenderer wr, double x1, double y1, double z1,
                      double x2, double y2, double z2, float r, float g, float b, float a) {
        wr.pos(x1, y1, z1).color(r, g, b, a).endVertex();
        wr.pos(x2, y2, z2).color(r, g, b, a).endVertex();
    }
}
