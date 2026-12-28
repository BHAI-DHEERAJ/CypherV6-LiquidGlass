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
import java.util.concurrent.ThreadLocalRandom;

/**
 * Hit a target, hold every inbound entity packet for the freeze window so they stop dead on your
 * screen, then replay the queue and follow it with a spaced burst of raw attack packets. The
 * burst is distance-checked against the target after the queue replays, so it cannot fire through
 * a wall across the map if the target sprinted away.
 */
public class Freeze extends Module {
    private final SliderSetting duration = new SliderSetting("Freeze Duration", 2500, 250, 10000, 50, "ms");
    private final SliderSetting burstCount = new SliderSetting("Burst Attacks", 10, 1, 30, 1);
    private final SliderSetting burstSpread = new SliderSetting("Burst Spread", 300, 100, 1000, 10, "ms");
    private final SliderSetting extraPerHit = new SliderSetting("Extra Per Re-hit", 2, 0, 10, 1);
    private final SliderSetting range = new SliderSetting("Trigger Range", 6.0, 2.0, 12.0, 0.1, " blocks");
    private final SliderSetting maxDistance = new SliderSetting("Max Distance", 6.5, 3.0, 12.0, 0.1, " blocks");
    private final SliderSetting burstRange = new SliderSetting("Burst Range", 4.5, 2.0, 8.0, 0.1, " blocks");
    private final ButtonSetting onlyPlayers = new ButtonSetting("Players only", false);
    private final ButtonSetting ghostBox = new ButtonSetting("Frozen box", true);
    private final ButtonSetting realPosBox = new ButtonSetting("Real position box", true);
    private final ButtonSetting connector = new ButtonSetting("Connector", true);
    private final ButtonSetting indicator = new ButtonSetting("Indicator", true);

    private final EntityPacketDelay delay = new EntityPacketDelay();

    private volatile int frozenId = -1;
    private volatile long freezeEndMs;
    private EntityLivingBase frozenTarget;
    private long freezeStartMs;
    private int bonusBursts;

    private EntityLivingBase burstTarget;
    private int burstTargetId = -1;
    private int burstPending;
    private int burstTotal;
    private long burstIntervalMs;
    private long burstStartedMs;
    private long nextBurstAt;

    public Freeze() {
        super("Freeze", category.combat,
                "Freezes the target you hit, then sends a spaced burst of attack packets.");
        this.registerSetting(duration, burstCount, burstSpread, extraPerHit, range, maxDistance, burstRange,
                onlyPlayers, ghostBox, realPosBox, connector, indicator);
    }

    @Override
    public void onEnable() {
        delay.clear();
        clearState();
    }

    @Override
    public void onDisable() {
        // Replay what is held so the client does not stay frozen behind the server.
        if (!delay.isIdle()) {
            delay.flush();
        } else {
            delay.clear();
        }
        clearState();
    }

    private void clearState() {
        frozenId = -1;
        freezeEndMs = 0L;
        frozenTarget = null;
        freezeStartMs = 0L;
        bonusBursts = 0;
        burstTarget = null;
        burstTargetId = -1;
        burstPending = 0;
        burstTotal = 0;
        burstStartedMs = 0L;
        nextBurstAt = 0L;
    }

    public boolean isFreezing(int entityId) {
        return entityId != -1 && frozenId == entityId;
    }

    public boolean isFreezing(Entity entity) {
        return entity != null && frozenId == entity.getEntityId();
    }

    @EventListener
    public void onWorldChange(WorldChangeEvent event) {
        delay.clear();
        clearState();
    }

    @EventListener(priority = -10)
    public void onAttackEntity(AttackEntityEvent event) {
        if (!Utils.nullCheck()) {
            return;
        }
        final Entity raw = event.getTarget();
        if (!(raw instanceof EntityLivingBase)) {
            return;
        }
        final EntityLivingBase living = (EntityLivingBase) raw;
        if (!isValidTarget(living)) {
            return;
        }
        if (mc.thePlayer.getDistanceToEntity(living) > range.getInput()) {
            return;
        }

        final long now = System.currentTimeMillis();
        if (frozenId == living.getEntityId() && frozenTarget == living && now < freezeEndMs) {
            bonusBursts += (int) extraPerHit.getInput();
            return;
        }

        if (frozenId != -1) {
            // Switched targets mid-freeze. Replay the old one first so its client state is not
            // left behind, then start fresh on the new target.
            finishFreeze(now, false);
        }
        startFreeze(living, now);
    }

    private void startFreeze(EntityLivingBase living, long now) {
        frozenTarget = living;
        freezeStartMs = now;
        freezeEndMs = now + (long) duration.getInput();
        bonusBursts = 0;
        delay.trackFrozen(living.getEntityId(), (long) duration.getInput());
        frozenId = living.getEntityId();
    }

    private void finishFreeze(long now, boolean doBurst) {
        final EntityLivingBase target = frozenTarget;
        final int id = frozenId;
        frozenId = -1;
        frozenTarget = null;
        freezeEndMs = 0L;

        if (!delay.isIdle()) {
            delay.flush();
        } else {
            delay.clear();
        }

        if (doBurst && target != null && id != -1 && isValidTarget(target) && target.worldObj == mc.theWorld) {
            final int count = (int) Math.round(burstCount.getInput()) + bonusBursts;
            if (count > 0) {
                burstTarget = target;
                burstTargetId = id;
                burstPending = count;
                burstTotal = count;
                burstStartedMs = now;
                burstIntervalMs = Math.max(35L, (long) burstSpread.getInput() / count);
                nextBurstAt = now + 20L;
            }
        }
        bonusBursts = 0;
    }

    @EventListener(priority = 10)
    public void onReceivePacket(ReceivePacketEvent event) {
        if (!Utils.nullCheck()) {
            return;
        }
        final int id = frozenId;
        if (id == -1) {
            return;
        }
        final Packet<?> raw = event.getPacket();
        if (raw == null) {
            return;
        }
        if (PacketUtils.isReplayed(raw) || PacketUtils.skipReceiveEvent.contains(raw)) {
            return;
        }
        if (EntityPacketDelay.entityIdOf(raw) != id) {
            return;
        }
        if (!delay.isTracking(id)) {
            return;
        }
        if (delay.hold(raw)) {
            event.cancel();
        }
    }

    @EventListener
    public void onPreUpdate(PreUpdateEvent event) {
        if (!Utils.nullCheck()) {
            if (!delay.isIdle()) {
                delay.clear();
            }
            clearState();
            return;
        }

        final long now = System.currentTimeMillis();

        if (frozenId != -1) {
            final EntityLivingBase target = frozenTarget;
            if (target == null || !isValidTarget(target)) {
                finishFreeze(now, false);
            } else if (now >= freezeEndMs) {
                finishFreeze(now, true);
            } else {
                final double[] real = delay.estimatePosition(target);
                if (real != null && distanceToPlayer(real[0], real[1], real[2], target.height)
                        > maxDistance.getInput()) {
                    // The target ran out of range while held. Replay the packets but do not burst
                    // from across the map.
                    finishFreeze(now, false);
                }
            }
        }

        if (burstPending > 0) {
            final EntityLivingBase target = burstTarget;
            if (target == null || target.isDead || target.worldObj != mc.theWorld) {
                burstPending = 0;
                burstTotal = 0;
                burstTarget = null;
                burstTargetId = -1;
            } else if (now - burstStartedMs > (long) burstSpread.getInput() + 750L) {
                burstPending = 0;
                burstTotal = 0;
                burstTarget = null;
                burstTargetId = -1;
            } else if (now >= nextBurstAt) {
                final double dist = mc.thePlayer.getDistanceToEntity(target);
                if (dist > burstRange.getInput()) {
                    // Not in reach any more, drop the rest rather than send out-of-range hits.
                    burstPending = 0;
                    burstTotal = 0;
                    burstTarget = null;
                    burstTargetId = -1;
                } else {
                    PacketUtils.sendPacketNoEvent(new C02PacketUseEntity(target, C02PacketUseEntity.Action.ATTACK));
                    burstPending--;
                    if (burstPending <= 0) {
                        burstPending = 0;
                        burstTotal = 0;
                    }
                    final long jitter = Math.max(1L, burstIntervalMs / 4L);
                    final long offset = (long) ThreadLocalRandom.current().nextDouble(-jitter, jitter + 1.0);
                    nextBurstAt = now + Math.max(30L, burstIntervalMs + offset);
                }
            }
        }
    }

    private boolean isValidTarget(EntityLivingBase entity) {
        if (entity == null || entity.isDead || entity == mc.thePlayer) {
            return false;
        }
        if (entity.worldObj != mc.theWorld) {
            return false;
        }
        if (onlyPlayers.isToggled() && !(entity instanceof EntityPlayer)) {
            return false;
        }
        if (entity instanceof EntityPlayer) {
            if (AntiBot.isBot(entity) || Utils.isFriended((EntityPlayer) entity)) {
                return false;
            }
        }
        return mc.theWorld.loadedEntityList.contains(entity);
    }

    private static double distanceToPlayer(double x, double y, double z, double height) {
        final double dx = x - mc.thePlayer.posX;
        final double dy = (y + height * 0.5) - (mc.thePlayer.posY + mc.thePlayer.getEyeHeight());
        final double dz = z - mc.thePlayer.posZ;
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    private static double distanceToPlayer(double x, double y, double z) {
        return distanceToPlayer(x, y, z, 1.8);
    }

    @EventListener
    public void onRender3D(Render3DEvent event) {
        if (!Utils.nullCheck()) {
            return;
        }
        final float partial = event.getPartialTicks();
        final double vx = mc.getRenderManager().viewerPosX;
        final double vy = mc.getRenderManager().viewerPosY;
        final double vz = mc.getRenderManager().viewerPosZ;

        if (frozenId != -1 && frozenTarget != null && !frozenTarget.isDead) {
            final Entity entity = frozenTarget;
            final double ix = entity.lastTickPosX + (entity.posX - entity.lastTickPosX) * partial;
            final double iy = entity.lastTickPosY + (entity.posY - entity.lastTickPosY) * partial;
            final double iz = entity.lastTickPosZ + (entity.posZ - entity.lastTickPosZ) * partial;

            if (ghostBox.isToggled()) {
                drawBoxAt(ix - vx, iy - vy, iz - vz, entity.width, entity.height,
                        new Color(92, 220, 255, 190));
            }

            final double[] real = delay.estimatePosition(entity);
            if (real != null) {
                final double rx = real[0];
                final double ry = real[1];
                final double rz = real[2];
                if (realPosBox.isToggled()) {
                    drawBoxAt(rx - vx, ry - vy, rz - vz, entity.width, entity.height,
                            new Color(255, 88, 96, 190));
                }
                if (connector.isToggled()) {
                    drawLine(ix - vx, iy + entity.height * 0.5 - vy, iz - vz,
                            rx - vx, ry + entity.height * 0.5 - vy, rz - vz,
                            new Color(255, 120, 120, 150));
                }
            }
        }

        if (burstPending > 0 && burstTarget != null && !burstTarget.isDead) {
            final Entity entity = burstTarget;
            final double ix = entity.lastTickPosX + (entity.posX - entity.lastTickPosX) * partial;
            final double iy = entity.lastTickPosY + (entity.posY - entity.lastTickPosY) * partial;
            final double iz = entity.lastTickPosZ + (entity.posZ - entity.lastTickPosZ) * partial;
            drawBoxAt(ix - vx, iy - vy, iz - vz, entity.width, entity.height,
                    new Color(255, 176, 64, 200));
        }
    }

    @EventListener
    public void onRender2D(Render2DEvent event) {
        if (!Utils.nullCheck() || !indicator.isToggled()) {
            return;
        }

        final long now = System.currentTimeMillis();
        String label = null;
        double progress = 0.0;
        Color color = new Color(255, 120, 120, 235);

        if (frozenId != -1 && frozenTarget != null) {
            final long total = Math.max(1L, (long) duration.getInput());
            final long remain = Math.max(0L, freezeEndMs - now);
            final int planned = (int) Math.round(burstCount.getInput()) + bonusBursts;
            label = "FREEZE  " + frozenTarget.getName() + "  " + String.format("%.1fs", remain / 1000.0)
                    + "  BURST x" + planned;
            progress = 1.0 - (double) remain / (double) total;
            color = new Color(120, 224, 255, 235);
        } else if (burstPending > 0 && burstTarget != null) {
            label = "BURST  " + (burstTotal - burstPending) + "/" + burstTotal;
            progress = burstTotal <= 0 ? 0.0 : (double) (burstTotal - burstPending) / (double) burstTotal;
            color = new Color(255, 170, 72, 235);
        }

        if (label == null) {
            return;
        }

        final ScaledResolution sr = new ScaledResolution(mc);
        final float w = (float) FontManager.productSans16.width(label) + 20f;
        final float h = 24f;
        final float x = (sr.getScaledWidth() - w) / 2f;
        final float y = sr.getScaledHeight() * 0.72f;

        Glass.card(x, y, w, h, h * 0.5f, true);
        FontManager.productSans16.drawCenteredString(label, x + w / 2f, y + 5f, color.getRGB());
        if (progress > 0.0) {
            final float barW = Math.max(0f, w - 16f);
            RenderUtils.drawRect2(x + 8f, y + h - 4f, barW * Math.max(0.0, Math.min(1.0, progress)), 2f,
                    color.getRGB());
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
}
