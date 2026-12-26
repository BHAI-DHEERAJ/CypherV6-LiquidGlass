package keystrokesmod.module.impl.combat;

import keystrokesmod.event.network.AttackEntityEvent;
import keystrokesmod.event.player.PreUpdateEvent;
import keystrokesmod.event.render.Render2DEvent;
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
import keystrokesmod.utility.font.FontManager;
import keystrokesmod.utility.render.AnimationEngine;
import keystrokesmod.utility.render.Glass;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.AxisAlignedBB;
import org.lwjgl.opengl.GL11;

import java.awt.Color;

/**
 * Local-world entity freezing tool for single-player testing.
 * Strictly disabled on remote multiplayer servers.
 */
public class Freeze extends Module {
    private final SliderSetting freezeDuration;
    private final ButtonSetting freezeIndicator;
    private final ButtonSetting highlightEntity;
    private final ColorSetting indicatorColor;
    private final ButtonSetting animation;
    private final ModeSetting freezeMode;

    private EntityLivingBase frozenTarget = null;
    private double frozenX, frozenY, frozenZ;
    private long freezeStartMs = 0L;
    private float indicatorAlpha = 0f;

    public Freeze() {
        super("Freeze", category.combat, "Local-world entity freeze tool (single-player only).");
        this.registerSetting(freezeDuration = new SliderSetting("Freeze Duration", 3000, 500, 15000, 250, "ms"));
        this.registerSetting(freezeIndicator = new ButtonSetting("Freeze Indicator", true));
        this.registerSetting(highlightEntity = new ButtonSetting("Highlight Entity", true));
        this.registerSetting(indicatorColor = new ColorSetting("Indicator Color", new Color(90, 210, 255, 220).getRGB()));
        this.registerSetting(animation = new ButtonSetting("Animation", true));
        this.registerSetting(freezeMode = new ModeSetting("Freeze Mode", new String[]{"Target", "Nearest", "Crosshair"}, 0));
    }

    @Override
    public void onEnable() {
        if (!WorldEnv.isSinglePlayerWorld()) {
            Utils.sendMessage("&cFreeze is restricted to integrated single-player worlds.");
            this.disable();
            return;
        }
        acquireTarget();
    }

    @Override
    public void onDisable() {
        unfreeze();
    }

    @EventListener
    public void onWorldChange(WorldChangeEvent event) {
        unfreeze();
        if (!WorldEnv.isSinglePlayerWorld() && this.isEnabled()) {
            this.disable();
        }
    }

    @EventListener
    public void onAttack(AttackEntityEvent event) {
        if (!WorldEnv.isSinglePlayerWorld()) return;
        if (freezeMode.getInput() == 0 && event.getTarget() instanceof EntityLivingBase) {
            setFrozen((EntityLivingBase) event.getTarget());
        }
    }

    private void acquireTarget() {
        int mode = (int) freezeMode.getInput();
        if (mode == 2 && mc.objectMouseOver != null && mc.objectMouseOver.entityHit instanceof EntityLivingBase) {
            setFrozen((EntityLivingBase) mc.objectMouseOver.entityHit);
            return;
        }
        if (mode == 1) {
            EntityLivingBase nearest = null;
            double bestSq = 256.0;
            for (Entity e : mc.theWorld.loadedEntityList) {
                if (!(e instanceof EntityLivingBase) || e == mc.thePlayer || e.isDead) continue;
                double d = mc.thePlayer.getDistanceSqToEntity(e);
                if (d < bestSq) {
                    bestSq = d;
                    nearest = (EntityLivingBase) e;
                }
            }
            if (nearest != null) {
                setFrozen(nearest);
            }
        }
    }

    private void setFrozen(EntityLivingBase entity) {
        this.frozenTarget = entity;
        this.frozenX = entity.posX;
        this.frozenY = entity.posY;
        this.frozenZ = entity.posZ;
        this.freezeStartMs = System.currentTimeMillis();
    }

    private void unfreeze() {
        this.frozenTarget = null;
        this.freezeStartMs = 0L;
    }

    @EventListener
    public void onPreUpdate(PreUpdateEvent event) {
        if (!WorldEnv.isSinglePlayerWorld()) {
            this.disable();
            return;
        }
        if (frozenTarget == null) {
            if (freezeMode.getInput() != 0) acquireTarget();
            return;
        }
        long elapsed = System.currentTimeMillis() - freezeStartMs;
        if (frozenTarget.isDead || elapsed >= (long) freezeDuration.getInput()) {
            unfreeze();
            return;
        }

        // Freeze local client entity position & velocity
        frozenTarget.motionX = 0.0;
        frozenTarget.motionY = 0.0;
        frozenTarget.motionZ = 0.0;
        frozenTarget.setPosition(frozenX, frozenY, frozenZ);
    }

    @EventListener
    public void onRender2D(Render2DEvent event) {
        if (!WorldEnv.isSinglePlayerWorld() || !freezeIndicator.isToggled()) return;
        float target = frozenTarget != null ? 1f : 0f;
        indicatorAlpha = animation.isToggled() ? AnimationEngine.damp(indicatorAlpha, target, 10f) : target;
        if (indicatorAlpha <= 0.02f || frozenTarget == null) return;

        ScaledResolution sr = new ScaledResolution(mc);
        long remain = Math.max(0L, (long) freezeDuration.getInput() - (System.currentTimeMillis() - freezeStartMs));
        String label = String.format("FROZEN: %s (%.1fs)", frozenTarget.getName(), remain / 1000.0);
        float w = (float) FontManager.productSans16.width(label) + 18f;
        float h = 20f;
        float x = (sr.getScaledWidth() - w) * 0.5f;
        float y = sr.getScaledHeight() * 0.72f;

        Glass.card(x, y, w, h, h * 0.5f, true);
        Color c = Glass.withAlpha(new Color(indicatorColor.getValue(), true), Math.round(255 * indicatorAlpha));
        FontManager.productSans16.drawCenteredString(label, x + w * 0.5f, y + 6f, c.getRGB());
    }

    @EventListener
    public void onRender3D(Render3DEvent event) {
        if (!WorldEnv.isSinglePlayerWorld() || !highlightEntity.isToggled() || frozenTarget == null) return;
        Color c = new Color(indicatorColor.getValue(), true);
        double vx = mc.getRenderManager().viewerPosX;
        double vy = mc.getRenderManager().viewerPosY;
        double vz = mc.getRenderManager().viewerPosZ;
        double hw = frozenTarget.width * 0.55;
        AxisAlignedBB bb = new AxisAlignedBB(
                frozenX - hw - vx, frozenY - vy, frozenZ - hw - vz,
                frozenX + hw - vx, frozenY + frozenTarget.height + 0.05 - vy, frozenZ + hw - vz);

        GlStateManager.pushMatrix();
        GlStateManager.disableTexture2D();
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, 1, 0);
        GlStateManager.disableDepth();
        GlStateManager.disableLighting();
        GL11.glLineWidth(2.0f);
        try {
            float r = c.getRed() / 255f, g = c.getGreen() / 255f, b = c.getBlue() / 255f, a = 0.85f;
            Tessellator t = Tessellator.getInstance();
            WorldRenderer wr = t.getWorldRenderer();
            wr.begin(GL11.GL_LINES, DefaultVertexFormats.POSITION_COLOR);
            wr.pos(bb.minX, bb.minY, bb.minZ).color(r, g, b, a).endVertex();
            wr.pos(bb.maxX, bb.minY, bb.minZ).color(r, g, b, a).endVertex();
            wr.pos(bb.maxX, bb.minY, bb.minZ).color(r, g, b, a).endVertex();
            wr.pos(bb.maxX, bb.minY, bb.maxZ).color(r, g, b, a).endVertex();
            wr.pos(bb.maxX, bb.minY, bb.maxZ).color(r, g, b, a).endVertex();
            wr.pos(bb.minX, bb.minY, bb.maxZ).color(r, g, b, a).endVertex();
            wr.pos(bb.minX, bb.minY, bb.maxZ).color(r, g, b, a).endVertex();
            wr.pos(bb.minX, bb.minY, bb.minZ).color(r, g, b, a).endVertex();
            wr.pos(bb.minX, bb.maxY, bb.minZ).color(r, g, b, a).endVertex();
            wr.pos(bb.maxX, bb.maxY, bb.minZ).color(r, g, b, a).endVertex();
            wr.pos(bb.maxX, bb.maxY, bb.minZ).color(r, g, b, a).endVertex();
            wr.pos(bb.maxX, bb.maxY, bb.maxZ).color(r, g, b, a).endVertex();
            wr.pos(bb.maxX, bb.maxY, bb.maxZ).color(r, g, b, a).endVertex();
            wr.pos(bb.minX, bb.maxY, bb.maxZ).color(r, g, b, a).endVertex();
            wr.pos(bb.minX, bb.maxY, bb.maxZ).color(r, g, b, a).endVertex();
            wr.pos(bb.minX, bb.maxY, bb.minZ).color(r, g, b, a).endVertex();
            wr.pos(bb.minX, bb.minY, bb.minZ).color(r, g, b, a).endVertex();
            wr.pos(bb.minX, bb.maxY, bb.minZ).color(r, g, b, a).endVertex();
            wr.pos(bb.maxX, bb.minY, bb.minZ).color(r, g, b, a).endVertex();
            wr.pos(bb.maxX, bb.maxY, bb.minZ).color(r, g, b, a).endVertex();
            wr.pos(bb.maxX, bb.minY, bb.maxZ).color(r, g, b, a).endVertex();
            wr.pos(bb.maxX, bb.maxY, bb.maxZ).color(r, g, b, a).endVertex();
            wr.pos(bb.minX, bb.minY, bb.maxZ).color(r, g, b, a).endVertex();
            wr.pos(bb.minX, bb.maxY, bb.maxZ).color(r, g, b, a).endVertex();
            t.draw();
        } finally {
            GL11.glLineWidth(1.0f);
            GlStateManager.enableDepth();
            GlStateManager.disableBlend();
            GlStateManager.enableTexture2D();
            GlStateManager.popMatrix();
        }
    }
}
