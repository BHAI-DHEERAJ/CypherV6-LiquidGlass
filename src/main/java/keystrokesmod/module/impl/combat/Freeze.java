package keystrokesmod.module.impl.combat;

import keystrokesmod.event.network.ReceivePacketEvent;
import keystrokesmod.event.network.SendPacketEvent;
import keystrokesmod.event.player.PreUpdateEvent;
import keystrokesmod.event.render.Render2DEvent;
import keystrokesmod.event.render.Render3DEvent;
import keystrokesmod.event.world.WorldChangeEvent;
import keystrokesmod.eventbus.annotations.EventListener;
import keystrokesmod.module.Module;
import keystrokesmod.module.impl.world.AntiBot;
import keystrokesmod.module.setting.impl.ButtonSetting;
import keystrokesmod.module.setting.impl.ModeSetting;
import keystrokesmod.module.setting.impl.SliderSetting;
import keystrokesmod.utility.PacketUtils;
import keystrokesmod.utility.Utils;
import keystrokesmod.utility.backtrack.EntityPacketDelay;
import keystrokesmod.utility.font.FontManager;
import keystrokesmod.utility.render.Glass;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.network.Packet;
import net.minecraft.network.handshake.client.C00Handshake;
import net.minecraft.network.login.client.C00PacketLoginStart;
import net.minecraft.network.login.client.C01PacketEncryptionResponse;
import net.minecraft.network.play.client.C03PacketPlayer;
import net.minecraft.network.play.client.C07PacketPlayerDigging;
import net.minecraft.network.play.client.C08PacketPlayerBlockPlacement;
import net.minecraft.network.play.client.C0APacketAnimation;
import net.minecraft.network.play.client.C0BPacketEntityAction;
import net.minecraft.network.status.client.C00PacketServerQuery;
import net.minecraft.network.status.client.C01PacketPing;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.MathHelper;
import org.lwjgl.opengl.GL11;

import java.awt.Color;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Combat freeze exploit.
 * Target mode: hard-holds incoming entity packets so the target freezes on your screen (real fakelag/backtrack).
 * Self Blink mode: holds outgoing movement packets to desync your server position.
 */
public class Freeze extends Module {
    private final ModeSetting mode = new ModeSetting("Mode", new String[]{"Target", "Self Blink"}, 0);
    private final SliderSetting freezeDuration = new SliderSetting("Freeze Duration", 3000, 250, 15000, 250, "ms");
    private final SliderSetting maxDistance = new SliderSetting("Max Distance", 4.0, 0.5, 8.0, 0.1, " blocks");
    private final SliderSetting range = new SliderSetting("Range", 6.0, 3.0, 12.0, 0.1, " blocks");
    private final ButtonSetting onlyWhenAiming = new ButtonSetting("Only When Aiming", false);
    private final ButtonSetting autoRelease = new ButtonSetting("Auto Release", true);
    private final ButtonSetting indicator = new ButtonSetting("Indicator", true);
    private final ButtonSetting realPosBox = new ButtonSetting("Real Position Box", true);

    private final EntityPacketDelay targetDelay = new EntityPacketDelay();
    private final Queue<Packet<?>> blinkPackets = new ConcurrentLinkedQueue<>();
    private volatile EntityLivingBase frozenTarget;
    private double blinkStartX, blinkStartY, blinkStartZ;
    private long blinkStartMs;
    private long freezeStartMs;

    public Freeze() {
        super("Freeze", category.combat, "Freezes target/entity packets for PvP exploits.");
        this.registerSetting(mode, freezeDuration, maxDistance, range, onlyWhenAiming, autoRelease, indicator, realPosBox);
    }

    @Override
    public void onEnable() {
        targetDelay.clear();
        blinkPackets.clear();
        frozenTarget = null;
        freezeStartMs = System.currentTimeMillis();
        if (mc.thePlayer != null) {
            blinkStartX = mc.thePlayer.posX;
            blinkStartY = mc.thePlayer.posY;
            blinkStartZ = mc.thePlayer.posZ;
        }
        blinkStartMs = System.currentTimeMillis();
    }

    @Override
    public void onDisable() {
        releaseAll();
    }

    @EventListener
    public void onWorldChange(WorldChangeEvent event) {
        releaseAll();
    }

    @EventListener
    public void onPreUpdate(PreUpdateEvent event) {
        if (!Utils.nullCheck()) {
            releaseAll();
            return;
        }

        final long now = System.currentTimeMillis();

        if (mode.getInput() == 1) {
            // Self blink: keep holding until disabled or duration hit.
            if (autoRelease.isToggled() && now - blinkStartMs >= (long) freezeDuration.getInput()) {
                releaseBlink();
                blinkStartMs = now;
                blinkStartX = mc.thePlayer.posX;
                blinkStartY = mc.thePlayer.posY;
                blinkStartZ = mc.thePlayer.posZ;
            }
            return;
        }

        // Target freeze mode
        if (frozenTarget == null || !isValid(frozenTarget)) {
            frozenTarget = pickTarget();
            freezeStartMs = now;
            if (frozenTarget == null) {
                if (!targetDelay.isIdle() && autoRelease.isToggled()) targetDelay.flush();
                return;
            }
        }

        if (autoRelease.isToggled() && now - freezeStartMs >= (long) freezeDuration.getInput()) {
            targetDelay.flush();
            freezeStartMs = now;
            // keep same target but restart window
            targetDelay.trackFrozen(frozenTarget.getEntityId(), (long) freezeDuration.getInput());
        } else if (targetDelay.getEntityId() != frozenTarget.getEntityId() || targetDelay.isIdle()) {
            targetDelay.trackFrozen(frozenTarget.getEntityId(), (long) freezeDuration.getInput());
        }

        double[] real = targetDelay.estimatePosition(frozenTarget);
        if (real != null) {
            double dx = real[0] - frozenTarget.posX;
            double dy = real[1] - frozenTarget.posY;
            double dz = real[2] - frozenTarget.posZ;
            double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (dist > maxDistance.getInput()) {
                targetDelay.flush();
                freezeStartMs = now;
            }
        }

        targetDelay.release(now);
    }

    @EventListener
    public void onReceivePacket(ReceivePacketEvent event) {
        if (!Utils.nullCheck() || mode.getInput() != 0) return;
        if (frozenTarget == null) return;
        final Packet<?> raw = event.getPacket();
        if (raw == null) return;
        if (PacketUtils.isReplayed(raw) || PacketUtils.skipReceiveEvent.contains(raw)) return;

        int id = EntityPacketDelay.entityIdOf(raw);
        if (id == -1 || id != frozenTarget.getEntityId()) return;

        if (targetDelay.getEntityId() != frozenTarget.getEntityId() || targetDelay.isIdle()) {
            targetDelay.trackFrozen(frozenTarget.getEntityId(), (long) freezeDuration.getInput());
            freezeStartMs = System.currentTimeMillis();
        }

        if (targetDelay.hold((Packet<?>) raw)) {
            event.cancel();
        } else {
            targetDelay.flush();
        }
    }

    @EventListener
    public void onSendPacket(SendPacketEvent event) {
        if (!Utils.nullCheck() || mode.getInput() != 1) return;
        final Packet<?> packet = event.getPacket();
        if (packet == null) return;
        if (PacketUtils.skipSendEvent.contains(packet)) return;

        // Don't hold login/handshake/status packets.
        if (packet instanceof C00Handshake || packet instanceof C00PacketLoginStart
                || packet instanceof C01PacketEncryptionResponse
                || packet instanceof C00PacketServerQuery || packet instanceof C01PacketPing) {
            return;
        }

        // Hold movement and most combat/action packets to keep server position frozen.
        if (packet instanceof C03PacketPlayer
                || packet instanceof C0BPacketEntityAction
                || packet instanceof C0APacketAnimation
                || packet instanceof C08PacketPlayerBlockPlacement
                || packet instanceof C07PacketPlayerDigging) {
            blinkPackets.add(packet);
            event.cancel();
        }
    }

    private EntityLivingBase pickTarget() {
        EntityLivingBase best = null;
        double bestScore = Double.MAX_VALUE;
        for (Entity entity : mc.theWorld.loadedEntityList) {
            if (!(entity instanceof EntityLivingBase)) continue;
            EntityLivingBase living = (EntityLivingBase) entity;
            if (!isValid(living)) continue;
            double d = mc.thePlayer.getDistanceToEntity(living);
            if (d > range.getInput()) continue;
            if (onlyWhenAiming.isToggled() && !isAimingAt(living)) continue;
            double score = d;
            if (mc.objectMouseOver != null && mc.objectMouseOver.entityHit == living) score -= 100;
            if (score < bestScore) {
                bestScore = score;
                best = living;
            }
        }
        return best;
    }

    private boolean isValid(EntityLivingBase entity) {
        if (entity == null || entity.isDead || entity == mc.thePlayer) return false;
        if (!(entity instanceof EntityPlayer)) return false;
        if (AntiBot.isBot(entity)) return false;
        if (Utils.isFriended((EntityPlayer) entity)) return false;
        return mc.theWorld.loadedEntityList.contains(entity);
    }

    private boolean isAimingAt(EntityLivingBase entity) {
        if (mc.objectMouseOver != null && mc.objectMouseOver.entityHit == entity) return true;
        double dx = entity.posX - mc.thePlayer.posX;
        double dz = entity.posZ - mc.thePlayer.posZ;
        float yawTo = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0F);
        float diff = Math.abs(MathHelper.wrapAngleTo180_float(yawTo - mc.thePlayer.rotationYaw));
        return diff < 35.0f;
    }

    private void releaseBlink() {
        while (!blinkPackets.isEmpty()) {
            Packet<?> p = blinkPackets.poll();
            if (p == null) continue;
            PacketUtils.sendPacketNoEvent(p);
        }
    }

    private void releaseAll() {
        if (!targetDelay.isIdle()) targetDelay.flush();
        else targetDelay.clear();
        releaseBlink();
        frozenTarget = null;
    }

    @EventListener
    public void onRender2D(Render2DEvent event) {
        if (!Utils.nullCheck() || !indicator.isToggled()) return;
        ScaledResolution sr = new ScaledResolution(mc);

        String label;
        if (mode.getInput() == 1) {
            long held = System.currentTimeMillis() - blinkStartMs;
            label = "FREEZE: BLINK " + blinkPackets.size() + "pk (" + (held / 1000.0) + "s)";
        } else {
            if (frozenTarget == null) return;
            long remain = Math.max(0L, (long) freezeDuration.getInput() - (System.currentTimeMillis() - freezeStartMs));
            label = "FREEZE: " + frozenTarget.getName() + " (" + String.format("%.1f", remain / 1000.0) + "s)";
        }

        float w = (float) FontManager.productSans16.width(label) + 18f;
        float h = 20f;
        float x = (sr.getScaledWidth() - w) / 2f;
        float y = sr.getScaledHeight() * 0.72f;
        Glass.card(x, y, w, h, h * 0.5f, true);
        FontManager.productSans16.drawCenteredString(label, x + w / 2f, y + 6f, new Color(255, 120, 120, 230).getRGB());
    }

    @EventListener
    public void onRender3D(Render3DEvent event) {
        if (!Utils.nullCheck() || !realPosBox.isToggled()) return;

        if (mode.getInput() == 1) {
            // show server-pos (where we started blinking) as ghost
            if (blinkPackets.isEmpty()) return;
            double vx = mc.getRenderManager().viewerPosX;
            double vy = mc.getRenderManager().viewerPosY;
            double vz = mc.getRenderManager().viewerPosZ;
            drawBox(blinkStartX - vx, blinkStartY - vy, blinkStartZ - vz, mc.thePlayer.width, mc.thePlayer.height,
                    new Color(255, 170, 60, 180));
            return;
        }

        if (frozenTarget == null || targetDelay.isIdle()) return;
        double[] real = targetDelay.estimatePosition(frozenTarget);
        if (real == null) return;
        double vx = mc.getRenderManager().viewerPosX;
        double vy = mc.getRenderManager().viewerPosY;
        double vz = mc.getRenderManager().viewerPosZ;
        drawBox(real[0] - vx, real[1] - vy, real[2] - vz, frozenTarget.width, frozenTarget.height,
                new Color(255, 80, 80, 180));
        // also draw frozen/client pos
        drawBox(frozenTarget.posX - vx, frozenTarget.posY - vy, frozenTarget.posZ - vz, frozenTarget.width, frozenTarget.height,
                new Color(120, 220, 255, 140));
    }

    private static void drawBox(double x, double y, double z, float width, float height, Color color) {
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

    private static void line(WorldRenderer wr, double x1, double y1, double z1, double x2, double y2, double z2,
                             float r, float g, float b, float a) {
        wr.pos(x1, y1, z1).color(r, g, b, a).endVertex();
        wr.pos(x2, y2, z2).color(r, g, b, a).endVertex();
    }
}
