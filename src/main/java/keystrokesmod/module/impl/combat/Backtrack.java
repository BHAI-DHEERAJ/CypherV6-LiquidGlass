package keystrokesmod.module.impl.combat;

import keystrokesmod.event.network.ReceivePacketEvent;
import keystrokesmod.event.player.PreUpdateEvent;
import keystrokesmod.event.render.Render3DEvent;
import keystrokesmod.event.world.WorldChangeEvent;
import keystrokesmod.eventbus.annotations.EventListener;
import keystrokesmod.module.Module;
import keystrokesmod.module.ModuleManager;
import keystrokesmod.module.impl.world.AntiBot;
import keystrokesmod.module.setting.impl.ButtonSetting;
import keystrokesmod.module.setting.impl.SliderSetting;
import keystrokesmod.utility.PacketUtils;
import keystrokesmod.utility.Utils;
import net.minecraft.util.MathHelper;
import keystrokesmod.utility.backtrack.EntityPacketDelay;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.network.Packet;
import net.minecraft.network.play.INetHandlerPlayClient;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.MovingObjectPosition;
import org.lwjgl.opengl.GL11;

import java.awt.Color;

/**
 * Real packet-delay backtrack.
 * Holds incoming position packets for a target so it stays at its old position on client.
 * When you attack, you hit the delayed (old) position while the server-side position has moved.
 */
public class Backtrack extends Module {
    private final SliderSetting maxDelay = new SliderSetting("Max Delay", 400, 50, 2000, 25, "ms");
    private final SliderSetting maxDistance = new SliderSetting("Max Distance", 3.5, 0.5, 6.0, 0.1, " blocks");
    private final SliderSetting maxRange = new SliderSetting("Max Range", 6.0, 3.0, 12.0, 0.1, " blocks");
    private final SliderSetting minRange = new SliderSetting("Min Range", 0.0, 0.0, 6.0, 0.1, " blocks");
    private final ButtonSetting onlyWhenAiming = new ButtonSetting("Only When Aiming", false);
    private final ButtonSetting onlyWeapon = new ButtonSetting("Only Weapon", false);
    private final ButtonSetting releaseOnAttack = new ButtonSetting("Release On Attack", false);
    private final ButtonSetting smartRelease = new ButtonSetting("Smart Release", true);
    private final ButtonSetting realPosBox = new ButtonSetting("Real Position Box", true);
    private final ButtonSetting clientPosBox = new ButtonSetting("Client Position Box", false);

    private final EntityPacketDelay delay = new EntityPacketDelay();
    private volatile EntityLivingBase target;
    private long lastTargetSeenMs;

    public Backtrack() {
        super("Backtrack", category.combat, "Delays enemy position packets so you can hit their old position.");
        this.registerSetting(maxDelay, maxDistance, maxRange, minRange,
                onlyWhenAiming, onlyWeapon, releaseOnAttack, smartRelease, realPosBox, clientPosBox);
    }

    @Override
    public void onEnable() {
        target = null;
        lastTargetSeenMs = 0L;
        delay.clear();
    }

    @Override
    public void onDisable() {
        flush();
    }

    @EventListener
    public void onWorldChange(WorldChangeEvent event) {
        flush();
    }

    @EventListener
    public void onPreUpdate(PreUpdateEvent event) {
        if (!Utils.nullCheck()) {
            flush();
            return;
        }

        final long now = System.currentTimeMillis();
        target = pickTarget();

        if (target == null) {
            if (!delay.isIdle() && now - lastTargetSeenMs > 250L) {
                delay.flush();
            } else if (!delay.isIdle()) {
                delay.release(now);
            }
            return;
        }

        lastTargetSeenMs = now;
        delay.trackRolling(target.getEntityId(), (long) maxDelay.getInput());

        double[] real = delay.estimatePosition(target);
        if (real != null) {
            double dx = real[0] - target.posX;
            double dy = real[1] - target.posY;
            double dz = real[2] - target.posZ;
            double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (dist > maxDistance.getInput()) {
                delay.flush();
                return;
            }

            if (smartRelease.isToggled()) {
                double realDist = mc.thePlayer.getDistance(real[0], real[1], real[2]);
                double clientDist = mc.thePlayer.getDistance(target.posX, target.posY, target.posZ);
                // If the real position is already closer (they moved toward us), keeping old packets is worse.
                if (realDist + 0.05 < clientDist) {
                    delay.flush();
                    return;
                }
            }
        }

        if (releaseOnAttack.isToggled() && mc.objectMouseOver != null
                && mc.objectMouseOver.typeOfHit == MovingObjectPosition.MovingObjectType.ENTITY
                && mc.objectMouseOver.entityHit == target && mc.gameSettings.keyBindAttack.isKeyDown()) {
            delay.flush();
            return;
        }

        delay.release(now);
    }

    @EventListener
    public void onReceivePacket(ReceivePacketEvent event) {
        if (!Utils.nullCheck()) return;

        final Packet<?> raw = event.getPacket();
        if (raw == null) return;
        if (PacketUtils.isReplayed(raw) || PacketUtils.skipReceiveEvent.contains(raw)) return;

        if (target == null) return;
        if (onlyWeapon.isToggled() && !Utils.holdingWeapon()) return;

        int id = EntityPacketDelay.entityIdOf(raw);
        if (id == -1 || id != target.getEntityId()) return;

        if (delay.getEntityId() != target.getEntityId() || delay.isIdle()) {
            delay.trackRolling(target.getEntityId(), (long) maxDelay.getInput());
        }

        // Don't hold teleports that are far snaps? keep simple: hold them too, they are part of history.
        if (delay.hold((Packet<?>) raw)) {
            event.cancel();
        } else {
            // Buffer full / unsafe: flush so we never desync permanently.
            delay.flush();
        }
    }

    private EntityLivingBase pickTarget() {
        if (mc.theWorld == null || mc.thePlayer == null) return null;
        if (onlyWeapon.isToggled() && !Utils.holdingWeapon()) return null;

        // Keep current target if still valid.
        if (isValid(target)) {
            if (!onlyWhenAiming.isToggled() || isAimingAt(target)) {
                return target;
            }
        }

        EntityLivingBase best = null;
        double bestScore = Double.MAX_VALUE;
        final double maxR = maxRange.getInput();
        final double minR = minRange.getInput();

        for (Entity entity : mc.theWorld.loadedEntityList) {
            if (!(entity instanceof EntityLivingBase)) continue;
            EntityLivingBase living = (EntityLivingBase) entity;
            if (!isValid(living)) continue;

            double d = mc.thePlayer.getDistanceToEntity(living);
            if (d < minR || d > maxR) continue;
            if (onlyWhenAiming.isToggled() && !isAimingAt(living)) continue;

            // Prefer aimed-at target, then nearest.
            double score = d;
            if (mc.objectMouseOver != null && mc.objectMouseOver.entityHit == living) score -= 100.0;
            if (score < bestScore) {
                bestScore = score;
                best = living;
            }
        }
        return best;
    }

    private boolean isValid(EntityLivingBase entity) {
        if (entity == null || entity.isDead) return false;
        if (entity == mc.thePlayer) return false;
        if (!(entity instanceof EntityPlayer)) return false;
        if (entity.getEntityId() < 0) return false;
        if (AntiBot.isBot(entity)) return false;
        if (Utils.isFriended((EntityPlayer) entity)) return false;
        if (!mc.theWorld.loadedEntityList.contains(entity)) return false;
        double d = mc.thePlayer.getDistanceToEntity(entity);
        return d <= maxRange.getInput() + 1.0;
    }

    private boolean isAimingAt(EntityLivingBase entity) {
        if (mc.objectMouseOver == null) return false;
        if (mc.objectMouseOver.entityHit == entity) return true;
        // loose aim check: look vector close to target center
        double dx = entity.posX - mc.thePlayer.posX;
        double dz = entity.posZ - mc.thePlayer.posZ;
        float yawTo = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0F);
        float diff = Math.abs(MathHelper.wrapAngleTo180_float(yawTo - mc.thePlayer.rotationYaw));
        return diff < 35.0f;
    }

    private void flush() {
        if (!delay.isIdle()) {
            delay.flush();
        } else {
            delay.clear();
        }
        target = null;
    }

    @EventListener
    public void onRender3D(Render3DEvent event) {
        if (!Utils.nullCheck() || target == null || delay.isIdle()) return;

        double[] real = delay.estimatePosition(target);
        if (real == null) return;

        double vx = mc.getRenderManager().viewerPosX;
        double vy = mc.getRenderManager().viewerPosY;
        double vz = mc.getRenderManager().viewerPosZ;

        if (realPosBox.isToggled()) {
            drawBox(real[0] - vx, real[1] - vy, real[2] - vz, target.width, target.height,
                    new Color(255, 80, 80, 180));
        }
        if (clientPosBox.isToggled()) {
            drawBox(target.posX - vx, target.posY - vy, target.posZ - vz, target.width, target.height,
                    new Color(80, 255, 120, 140));
        }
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
        // bottom
        line(wr, bb.minX, bb.minY, bb.minZ, bb.maxX, bb.minY, bb.minZ, r, g, b, a);
        line(wr, bb.maxX, bb.minY, bb.minZ, bb.maxX, bb.minY, bb.maxZ, r, g, b, a);
        line(wr, bb.maxX, bb.minY, bb.maxZ, bb.minX, bb.minY, bb.maxZ, r, g, b, a);
        line(wr, bb.minX, bb.minY, bb.maxZ, bb.minX, bb.minY, bb.minZ, r, g, b, a);
        // top
        line(wr, bb.minX, bb.maxY, bb.minZ, bb.maxX, bb.maxY, bb.minZ, r, g, b, a);
        line(wr, bb.maxX, bb.maxY, bb.minZ, bb.maxX, bb.maxY, bb.maxZ, r, g, b, a);
        line(wr, bb.maxX, bb.maxY, bb.maxZ, bb.minX, bb.maxY, bb.maxZ, r, g, b, a);
        line(wr, bb.minX, bb.maxY, bb.maxZ, bb.minX, bb.maxY, bb.minZ, r, g, b, a);
        // verticals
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
