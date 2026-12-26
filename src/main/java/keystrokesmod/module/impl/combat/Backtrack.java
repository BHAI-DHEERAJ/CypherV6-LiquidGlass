package keystrokesmod.module.impl.combat;

import keystrokesmod.event.player.PreUpdateEvent;
import keystrokesmod.event.render.Render3DEvent;
import keystrokesmod.event.world.WorldChangeEvent;
import keystrokesmod.eventbus.annotations.EventListener;
import keystrokesmod.module.Module;
import keystrokesmod.module.setting.impl.ButtonSetting;
import keystrokesmod.module.setting.impl.ColorSetting;
import keystrokesmod.module.setting.impl.ModeSetting;
import keystrokesmod.module.setting.impl.SliderSetting;
import keystrokesmod.utility.Utils;
import keystrokesmod.utility.WorldEnv;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.AxisAlignedBB;
import org.lwjgl.opengl.GL11;

import java.awt.Color;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * Local-world entity position history tracker and visualizer.
 * Strictly restricted to integrated single-player worlds.
 */
public class Backtrack extends Module {
    private final SliderSetting historyDuration;
    private final SliderSetting maxPositions;
    private final SliderSetting trailOpacity;
    private final ColorSetting trailColor;
    private final ModeSetting renderMode;
    private final ButtonSetting interpolation;
    private final ButtonSetting fadeAnimation;
    private final ButtonSetting showMarkers;
    private final ButtonSetting showGhostModel;

    private final Map<Integer, Deque<HistoryEntry>> historyMap = new HashMap<>();

    public Backtrack() {
        super("Backtrack", category.combat, "Single-player position history tracker and trail visualizer.");
        this.registerSetting(historyDuration = new SliderSetting("History Duration", 600, 100, 2500, 50, "ms"));
        this.registerSetting(maxPositions = new SliderSetting("Max History Positions", 24, 5, 60, 1));
        this.registerSetting(trailOpacity = new SliderSetting("Trail Opacity", 75, 10, 100, 5, "%"));
        this.registerSetting(trailColor = new ColorSetting("Trail Color", new Color(110, 190, 255, 220).getRGB()));
        this.registerSetting(renderMode = new ModeSetting("Render Mode", new String[]{"Trail", "Box", "Both"}, 2));
        this.registerSetting(interpolation = new ButtonSetting("Interpolation", true));
        this.registerSetting(fadeAnimation = new ButtonSetting("Fade Animation", true));
        this.registerSetting(showMarkers = new ButtonSetting("Show Position Markers", true));
        this.registerSetting(showGhostModel = new ButtonSetting("Show Ghost Model", true));
    }

    @Override
    public void onEnable() {
        if (!WorldEnv.isSinglePlayerWorld()) {
            Utils.sendMessage("&cBacktrack is restricted to integrated single-player worlds.");
            this.disable();
            return;
        }
        historyMap.clear();
    }

    @Override
    public void onDisable() {
        historyMap.clear();
    }

    @EventListener
    public void onWorldChange(WorldChangeEvent event) {
        historyMap.clear();
        if (!WorldEnv.isSinglePlayerWorld() && this.isEnabled()) {
            this.disable();
        }
    }

    @EventListener
    public void onPreUpdate(PreUpdateEvent event) {
        if (!WorldEnv.isSinglePlayerWorld()) {
            this.disable();
            return;
        }

        final long now = System.currentTimeMillis();
        final long maxAge = (long) historyDuration.getInput();
        final int maxCount = (int) maxPositions.getInput();

        for (Entity entity : mc.theWorld.loadedEntityList) {
            if (!(entity instanceof EntityLivingBase) || entity == mc.thePlayer || entity.isDead) {
                continue;
            }
            if (mc.thePlayer.getDistanceSqToEntity(entity) > 4096.0) {
                continue;
            }
            Deque<HistoryEntry> deque = historyMap.computeIfAbsent(entity.getEntityId(), k -> new ArrayDeque<>());
            HistoryEntry last = deque.peekLast();
            double dx = last == null ? 1.0 : entity.posX - last.x;
            double dy = last == null ? 1.0 : entity.posY - last.y;
            double dz = last == null ? 1.0 : entity.posZ - last.z;
            if (last == null || (dx * dx + dy * dy + dz * dz) > 0.0025) {
                deque.addLast(new HistoryEntry(entity.posX, entity.posY, entity.posZ,
                        entity.width, entity.height, now));
            }
            while (deque.size() > maxCount) {
                deque.pollFirst();
            }
        }

        Iterator<Map.Entry<Integer, Deque<HistoryEntry>>> it = historyMap.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Integer, Deque<HistoryEntry>> entry = it.next();
            Deque<HistoryEntry> deque = entry.getValue();
            while (!deque.isEmpty() && (now - deque.peekFirst().timestamp) > maxAge) {
                deque.pollFirst();
            }
            if (deque.isEmpty() || mc.theWorld.getEntityByID(entry.getKey()) == null) {
                it.remove();
            }
        }
    }

    @EventListener
    public void onRender3D(Render3DEvent event) {
        if (!WorldEnv.isSinglePlayerWorld() || historyMap.isEmpty()) {
            return;
        }

        final long now = System.currentTimeMillis();
        final float maxAge = Math.max(1f, (float) historyDuration.getInput());
        final float baseAlpha = (float) (trailOpacity.getInput() / 100.0);
        final int mode = (int) renderMode.getInput(); // 0=Trail, 1=Box, 2=Both
        final Color c = new Color(trailColor.getValue(), true);
        final float cr = c.getRed() / 255f;
        final float cg = c.getGreen() / 255f;
        final float cb = c.getBlue() / 255f;
        final double viewX = mc.getRenderManager().viewerPosX;
        final double viewY = mc.getRenderManager().viewerPosY;
        final double viewZ = mc.getRenderManager().viewerPosZ;

        GlStateManager.pushMatrix();
        GlStateManager.disableTexture2D();
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, 1, 0);
        GlStateManager.disableDepth();
        GlStateManager.disableLighting();
        GL11.glEnable(GL11.GL_LINE_SMOOTH);

        try {
            for (Deque<HistoryEntry> deque : historyMap.values()) {
                if (deque.isEmpty()) continue;

                // Trail line
                if (mode == 0 || mode == 2) {
                    GL11.glLineWidth(2.0f);
                    Tessellator t = Tessellator.getInstance();
                    WorldRenderer wr = t.getWorldRenderer();
                    wr.begin(GL11.GL_LINE_STRIP, DefaultVertexFormats.POSITION_COLOR);
                    for (HistoryEntry e : deque) {
                        float ageFactor = fadeAnimation.isToggled()
                                ? Math.max(0f, 1f - (now - e.timestamp) / maxAge) : 1f;
                        float a = baseAlpha * ageFactor;
                        wr.pos(e.x - viewX, e.y - viewY + e.height * 0.5, e.z - viewZ)
                                .color(cr, cg, cb, a).endVertex();
                    }
                    t.draw();
                }

                // Position markers
                if (showMarkers.isToggled()) {
                    GL11.glPointSize(5.0f);
                    Tessellator t = Tessellator.getInstance();
                    WorldRenderer wr = t.getWorldRenderer();
                    wr.begin(GL11.GL_POINTS, DefaultVertexFormats.POSITION_COLOR);
                    for (HistoryEntry e : deque) {
                        float ageFactor = fadeAnimation.isToggled()
                                ? Math.max(0f, 1f - (now - e.timestamp) / maxAge) : 1f;
                        wr.pos(e.x - viewX, e.y - viewY + 0.05, e.z - viewZ)
                                .color(cr, cg, cb, baseAlpha * ageFactor).endVertex();
                    }
                    t.draw();
                }

                // Ghost box at oldest tracked position
                if ((mode == 1 || mode == 2) && showGhostModel.isToggled()) {
                    HistoryEntry oldest = deque.peekFirst();
                    if (oldest != null) {
                        float ageFactor = fadeAnimation.isToggled()
                                ? Math.max(0.15f, 1f - (now - oldest.timestamp) / maxAge) : 1f;
                        double halfW = oldest.width * 0.5;
                        AxisAlignedBB bb = new AxisAlignedBB(
                                oldest.x - halfW - viewX, oldest.y - viewY, oldest.z - halfW - viewZ,
                                oldest.x + halfW - viewX, oldest.y + oldest.height - viewY, oldest.z + halfW - viewZ);
                        drawOutlinedBox(bb, cr, cg, cb, baseAlpha * ageFactor * 0.8f);
                    }
                }
            }
        } finally {
            GL11.glDisable(GL11.GL_LINE_SMOOTH);
            GL11.glLineWidth(1.0f);
            GL11.glPointSize(1.0f);
            GlStateManager.enableDepth();
            GlStateManager.disableBlend();
            GlStateManager.enableTexture2D();
            GlStateManager.popMatrix();
        }
    }

    private static void drawOutlinedBox(AxisAlignedBB bb, float r, float g, float b, float a) {
        GL11.glLineWidth(1.5f);
        Tessellator t = Tessellator.getInstance();
        WorldRenderer wr = t.getWorldRenderer();
        wr.begin(GL11.GL_LINES, DefaultVertexFormats.POSITION_COLOR);
        // Bottom
        wr.pos(bb.minX, bb.minY, bb.minZ).color(r, g, b, a).endVertex();
        wr.pos(bb.maxX, bb.minY, bb.minZ).color(r, g, b, a).endVertex();
        wr.pos(bb.maxX, bb.minY, bb.minZ).color(r, g, b, a).endVertex();
        wr.pos(bb.maxX, bb.minY, bb.maxZ).color(r, g, b, a).endVertex();
        wr.pos(bb.maxX, bb.minY, bb.maxZ).color(r, g, b, a).endVertex();
        wr.pos(bb.minX, bb.minY, bb.maxZ).color(r, g, b, a).endVertex();
        wr.pos(bb.minX, bb.minY, bb.maxZ).color(r, g, b, a).endVertex();
        wr.pos(bb.minX, bb.minY, bb.minZ).color(r, g, b, a).endVertex();
        // Top
        wr.pos(bb.minX, bb.maxY, bb.minZ).color(r, g, b, a).endVertex();
        wr.pos(bb.maxX, bb.maxY, bb.minZ).color(r, g, b, a).endVertex();
        wr.pos(bb.maxX, bb.maxY, bb.minZ).color(r, g, b, a).endVertex();
        wr.pos(bb.maxX, bb.maxY, bb.maxZ).color(r, g, b, a).endVertex();
        wr.pos(bb.maxX, bb.maxY, bb.maxZ).color(r, g, b, a).endVertex();
        wr.pos(bb.minX, bb.maxY, bb.maxZ).color(r, g, b, a).endVertex();
        wr.pos(bb.minX, bb.maxY, bb.maxZ).color(r, g, b, a).endVertex();
        wr.pos(bb.minX, bb.maxY, bb.minZ).color(r, g, b, a).endVertex();
        // Verticals
        wr.pos(bb.minX, bb.minY, bb.minZ).color(r, g, b, a).endVertex();
        wr.pos(bb.minX, bb.maxY, bb.minZ).color(r, g, b, a).endVertex();
        wr.pos(bb.maxX, bb.minY, bb.minZ).color(r, g, b, a).endVertex();
        wr.pos(bb.maxX, bb.maxY, bb.minZ).color(r, g, b, a).endVertex();
        wr.pos(bb.maxX, bb.minY, bb.maxZ).color(r, g, b, a).endVertex();
        wr.pos(bb.maxX, bb.maxY, bb.maxZ).color(r, g, b, a).endVertex();
        wr.pos(bb.minX, bb.minY, bb.maxZ).color(r, g, b, a).endVertex();
        wr.pos(bb.minX, bb.maxY, bb.maxZ).color(r, g, b, a).endVertex();
        t.draw();
    }

    private static final class HistoryEntry {
        final double x, y, z;
        final float width, height;
        final long timestamp;

        HistoryEntry(double x, double y, double z, float width, float height, long timestamp) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.width = width;
            this.height = height;
            this.timestamp = timestamp;
        }
    }
}
