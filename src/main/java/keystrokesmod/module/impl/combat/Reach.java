package keystrokesmod.module.impl.combat;

import keystrokesmod.event.client.MouseEvent;
import keystrokesmod.event.render.Render2DEvent;
import keystrokesmod.event.render.Render3DEvent;
import keystrokesmod.event.world.WorldChangeEvent;
import keystrokesmod.eventbus.annotations.EventListener;
import keystrokesmod.module.Module;
import keystrokesmod.module.ModuleManager;
import keystrokesmod.module.impl.other.RotationHandler;
import keystrokesmod.module.impl.world.AntiBot;
import keystrokesmod.module.setting.impl.ButtonSetting;
import keystrokesmod.module.setting.impl.SliderSetting;
import keystrokesmod.utility.RotationUtils;
import keystrokesmod.utility.Utils;
import keystrokesmod.utility.font.FontManager;
import keystrokesmod.utility.render.Glass;
import keystrokesmod.utility.render.RenderUtils;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.item.EntityItemFrame;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.Vec3;
import org.jetbrains.annotations.NotNull;
import org.lwjgl.opengl.GL11;

import java.awt.Color;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Legit reach with a visible hit trace.
 *
 * <p>Vanilla clamps entity picking to 3.0 blocks in {@code EntityRenderer.getMouseOver}, so
 * adjusting the pick range inside the renderer is not enough. This module performs its own
 * eye raycast using the server rotation (so silent aim and normal aim both land), compares the
 * entity hit against the block hit, and installs the extended result into
 * {@code mc.objectMouseOver} / {@code mc.pointedEntity} right before {@code clickMouse} reads
 * them. Attacks stay ordinary C02 packets at a position the server already accepts.</p>
 */
public class Reach extends Module {
    public static SliderSetting min;
    public static SliderSetting max;
    public static SliderSetting chance;
    public static ButtonSetting weaponOnly;
    public static ButtonSetting movingOnly;
    public static ButtonSetting sprintOnly;
    public static ButtonSetting hitThroughBlocks;
    public static ButtonSetting onlyPlayers;

    private final ButtonSetting targetBox = new ButtonSetting("Target box", true);
    private final ButtonSetting targetLine = new ButtonSetting("Target line", true);
    private final ButtonSetting indicator = new ButtonSetting("Indicator", true);

    private static volatile EntityLivingBase lastTarget;
    private static volatile long lastHitMs;
    private static volatile double lastDistance;
    private static volatile double lastExtra;

    public Reach() {
        super("Reach", Module.category.combat,
                "Extends entity reach and marks the hit target with a short trace.");
        this.registerSetting(min = new SliderSetting("Min", 3.1, 0, 6, 0.05));
        this.registerSetting(max = new SliderSetting("Max", 3.3, 0, 6, 0.05));
        this.registerSetting(chance = new SliderSetting("Chance", 100, 0, 100, 1, "%"));
        this.registerSetting(weaponOnly = new ButtonSetting("Weapon only", false));
        this.registerSetting(movingOnly = new ButtonSetting("Moving only", false));
        this.registerSetting(sprintOnly = new ButtonSetting("Sprint only", false));
        this.registerSetting(hitThroughBlocks = new ButtonSetting("Hit through blocks", false));
        this.registerSetting(onlyPlayers = new ButtonSetting("Players only", false));
        this.registerSetting(targetBox, targetLine, indicator);
    }

    @Override
    public void onDisable() {
        lastTarget = null;
        lastHitMs = 0L;
    }

    @EventListener
    public void onWorldChange(WorldChangeEvent event) {
        lastTarget = null;
        lastHitMs = 0L;
    }

    /**
     * Called from the vanilla click path immediately before the click is processed. Also usable
     * from scripts and simulated mouse events through {@link #call()}.
     */
    public static void onClick() {
        call();
    }

    public static void call() {
        final Reach module = ModuleManager.reach;
        if (module == null || !module.isEnabled()) {
            return;
        }
        if (!Utils.nullCheck() || mc.thePlayer == null || mc.theWorld == null) {
            return;
        }
        if (mc.currentScreen != null) {
            return;
        }
        if (mc.getRenderViewEntity() != mc.thePlayer) {
            return;
        }
        if (!passesFilters()) {
            return;
        }
        if (min == null || max == null || chance == null) {
            return;
        }

        final double roll = ThreadLocalRandom.current().nextDouble(0.0, 100.0);
        if (chance.getInput() <= 0.0 || roll >= chance.getInput()) {
            return;
        }

        final double reach = Utils.getRandomValue(min, max, Utils.getRandom());
        if (reach <= 0.0) {
            return;
        }

        final float yaw = RotationHandler.getRotationYaw();
        final float pitch = RotationHandler.getRotationPitch();
        final Vec3 eye = mc.thePlayer.getPositionEyes(1.0f);

        final Object[] hit = getEntity(reach, 0.0, new float[]{yaw, pitch});
        if (hit == null || !(hit[0] instanceof Entity) || !(hit[1] instanceof Vec3)) {
            return;
        }

        final Entity entity = (Entity) hit[0];
        if (!isValidTarget(entity)) {
            return;
        }

        final Vec3 hitVec = (Vec3) hit[1];
        final double distance = eye.distanceTo(hitVec);

        if (!hitThroughBlocks.isToggled()) {
            final MovingObjectPosition blockHit = RotationUtils.rayCast(eye, reach, yaw, pitch);
            if (blockHit != null) {
                final double blockDistance = eye.distanceTo(blockHit.hitVec);
                if (blockDistance <= distance + 0.03) {
                    return;
                }
            }
        }

        mc.objectMouseOver = new MovingObjectPosition(entity, hitVec);
        mc.pointedEntity = entity;

        lastTarget = (EntityLivingBase) entity;
        lastHitMs = System.currentTimeMillis();
        lastDistance = distance;
        lastExtra = Math.max(0.0, distance - 3.0);
    }

    private static boolean passesFilters() {
        return (!weaponOnly.isToggled() || Utils.holdingWeapon())
                && (!movingOnly.isToggled() || Utils.isMoving())
                && (!sprintOnly.isToggled() || mc.thePlayer.isSprinting());
    }

    private static boolean isValidTarget(Entity entity) {
        if (!(entity instanceof EntityLivingBase)) {
            return false;
        }
        if (entity == mc.thePlayer || entity.isDead || entity.worldObj != mc.theWorld) {
            return false;
        }
        if (entity instanceof EntityPlayer) {
            final EntityPlayer player = (EntityPlayer) entity;
            if (AntiBot.isBot(player) || Utils.isFriended(player)) {
                return false;
            }
        } else if (onlyPlayers != null && onlyPlayers.isToggled()) {
            return false;
        }
        return true;
    }

    public static Object[] getEntity(double reach, double expand, float[] rotations) {
        final Entity viewer = mc.getRenderViewEntity();
        if (viewer == null || mc.theWorld == null) {
            return null;
        }

        mc.mcProfiler.startSection("reach-pick");
        final Vec3 eye = viewer.getPositionEyes(1.0f);
        final Vec3 look;
        if (rotations != null) {
            look = RotationUtils.getVectorForRotation(rotations[1], rotations[0]);
        } else {
            look = viewer.getLook(1.0f);
        }
        final Vec3 end = eye.addVector(look.xCoord * reach, look.yCoord * reach, look.zCoord * reach);

        final List<Entity> candidates = mc.theWorld.getEntitiesWithinAABBExcludingEntity(
                viewer,
                viewer.getEntityBoundingBox()
                        .addCoord(look.xCoord * reach, look.yCoord * reach, look.zCoord * reach)
                        .expand(1.0, 1.0, 1.0));

        Entity entity = null;
        Vec3 hitVec = null;
        double closest = reach;

        for (Entity candidate : candidates) {
            if (!candidate.canBeCollidedWith()) {
                continue;
            }
            final float border = (float) ((double) candidate.getCollisionBorderSize()
                    * HitBox.getExpand(candidate));
            final AxisAlignedBB box = candidate.getEntityBoundingBox()
                    .expand(border, border, border)
                    .expand(expand, expand, expand);
            final MovingObjectPosition intercept = box.calculateIntercept(eye, end);

            if (box.isVecInside(eye)) {
                if (closest >= 0.0) {
                    entity = candidate;
                    hitVec = intercept == null ? eye : intercept.hitVec;
                    closest = 0.0;
                }
            } else if (intercept != null) {
                final double distance = eye.distanceTo(intercept.hitVec);
                if (distance < closest || closest == 0.0) {
                    if (candidate == viewer.ridingEntity) {
                        if (closest == 0.0) {
                            entity = candidate;
                            hitVec = intercept.hitVec;
                        }
                    } else {
                        entity = candidate;
                        hitVec = intercept.hitVec;
                        closest = distance;
                    }
                }
            }
        }

        if (closest < reach && !(entity instanceof EntityLivingBase) && !(entity instanceof EntityItemFrame)) {
            entity = null;
        }

        mc.mcProfiler.endSection();
        if (entity != null && hitVec != null) {
            return new Object[]{entity, hitVec};
        }
        return null;
    }

    public void guiUpdate() {
        Utils.correctValue(min, max);
    }

    /**
     * Simulated mouse clicks (scripts, macro utilities) do not always go through
     * {@code Minecraft.clickMouse}, so keep a listener for the synthetic press event.
     */
    @EventListener(priority = 2)
    public void onMouse(@NotNull MouseEvent event) {
        if (event.getButton() == 0 && event.isButtonstate() && mc.currentScreen == null) {
            call();
        }
    }

    @EventListener
    public void onRender3D(Render3DEvent event) {
        final long now = System.currentTimeMillis();
        final EntityLivingBase target = lastTarget;
        if (target == null || target.isDead || target.worldObj != mc.theWorld || now - lastHitMs > 450L) {
            return;
        }

        final float fade = 1.0f - Math.min(1.0f, (now - lastHitMs) / 450.0f);
        final int alpha = Math.max(0, Math.min(255, Math.round(225.0f * fade)));
        final float partial = event.getPartialTicks();
        final double vx = mc.getRenderManager().viewerPosX;
        final double vy = mc.getRenderManager().viewerPosY;
        final double vz = mc.getRenderManager().viewerPosZ;

        final double tx = target.lastTickPosX + (target.posX - target.lastTickPosX) * partial;
        final double ty = target.lastTickPosY + (target.posY - target.lastTickPosY) * partial;
        final double tz = target.lastTickPosZ + (target.posZ - target.lastTickPosZ) * partial;

        if (targetBox.isToggled()) {
            final double hw = target.width / 2.0;
            drawBox(new AxisAlignedBB(
                    tx - hw - vx, ty - vy, tz - hw - vz,
                    tx + hw - vx, ty + target.height - vy, tz + hw - vz),
                    new Color(158, 124, 255, alpha));
        }

        if (targetLine.isToggled()) {
            final EntityPlayerSP player = mc.thePlayer;
            if (player != null) {
                final double ex = player.lastTickPosX + (player.posX - player.lastTickPosX) * partial;
                final double ey = player.lastTickPosY + (player.posY - player.lastTickPosY) * partial
                        + player.getEyeHeight();
                final double ez = player.lastTickPosZ + (player.posZ - player.lastTickPosZ) * partial;
                drawLine(ex - vx, ey - vy, ez - vz,
                        tx - vx, ty + target.height * 0.5 - vy, tz - vz,
                        new Color(190, 160, 255, Math.min(210, alpha)));
            }
        }
    }

    @EventListener
    public void onRender2D(Render2DEvent event) {
        if (!indicator.isToggled() || lastTarget == null) {
            return;
        }
        final long now = System.currentTimeMillis();
        if (now - lastHitMs > 700L) {
            return;
        }

        final String label = String.format("REACH  %.2fm  +%.2f  %s",
                lastDistance, lastExtra, lastTarget.getName());
        final ScaledResolution sr = new ScaledResolution(mc);
        final float w = (float) FontManager.productSans16.width(label) + 20f;
        final float h = 20f;
        final float x = (sr.getScaledWidth() - w) / 2f;
        final float y = sr.getScaledHeight() * 0.66f;

        Glass.card(x, y, w, h, h * 0.5f, true);
        FontManager.productSans16.drawCenteredString(label, x + w / 2f, y + 4f,
                new Color(202, 178, 255, 238).getRGB());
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

    private static void drawLine(double x1, double y1, double z1,
                                 double x2, double y2, double z2, Color color) {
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
}
