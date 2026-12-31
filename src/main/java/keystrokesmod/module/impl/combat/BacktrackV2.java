package keystrokesmod.module.impl.combat;

import keystrokesmod.event.network.ReceivePacketEvent;
import keystrokesmod.event.player.PreAttackEvent;
import keystrokesmod.event.player.PreUpdateEvent;
import keystrokesmod.event.render.Render3DEvent;
import keystrokesmod.event.world.WorldChangeEvent;
import keystrokesmod.eventbus.annotations.EventListener;
import keystrokesmod.module.Module;
import keystrokesmod.module.impl.world.AntiBot;
import keystrokesmod.module.setting.impl.ButtonSetting;
import keystrokesmod.module.setting.impl.SliderSetting;
import keystrokesmod.utility.render.RenderUtils;
import keystrokesmod.utility.Utils;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.network.Packet;
import net.minecraft.network.play.INetHandlerPlayClient;
import net.minecraft.network.play.server.S12PacketEntityVelocity;
import net.minecraft.network.play.server.S14PacketEntity;
import net.minecraft.network.play.server.S18PacketEntityTeleport;
import net.minecraft.network.play.server.S19PacketEntityHeadLook;
import net.minecraft.network.play.server.S27PacketExplosion;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.Vec3;

import java.awt.Color;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * BacktrackV2 — Advanced backtrack with adaptive delay and visual ESP.
 * 
 * Delays incoming position packets to make the entity appear at a past position.
 * The server still tracks the real position, so attacks should hit if within range.
 */
public class BacktrackV2 extends Module {
    private final SliderSetting range = new SliderSetting("Range", 6.0F, 3.0F, 8.0F, 0.1F, "blocks");
    private final SliderSetting delay = new SliderSetting("Delay", 150, 50, 500, 10, "ms");
    private final ButtonSetting releaseOnHit = new ButtonSetting("Release on hit", true,
            "Release all packets when target takes damage");
    private final ButtonSetting playersOnly = new ButtonSetting("Players only", true);
    private final ButtonSetting teamCheck = new ButtonSetting("Team check", true);
    private final ButtonSetting botCheck = new ButtonSetting("Bot check", true);
    private final ButtonSetting esp = new ButtonSetting("ESP", true, "Show ghost position");

    private final ConcurrentLinkedQueue<PacketEntry> packetQueue = new ConcurrentLinkedQueue<>();
    private EntityLivingBase target;
    private Vec3 trackedPosition = null;
    private AxisAlignedBB ghostBox = null;
    private long backtrackStartTime = 0L;

    public BacktrackV2() {
        super("BacktrackV2", category.combat, "Delays incoming packets to create ghost positions.");
        this.registerSetting(range, delay, releaseOnHit, playersOnly, teamCheck, botCheck, esp);
    }

    @Override
    public void onEnable() {
        releaseAll();
        target = null;
        trackedPosition = null;
        ghostBox = null;
    }

    @Override
    public void onDisable() {
        releaseAll();
        target = null;
        trackedPosition = null;
        ghostBox = null;
    }

    @Override
    public String getInfo() {
        return (int) delay.getInput() + "ms";
    }

    private boolean isInRange(EntityLivingBase entity) {
        return mc.thePlayer.getDistanceToEntity(entity) <= range.getInput();
    }

    private boolean isValidTarget(EntityLivingBase e) {
        if (e == mc.thePlayer || e.isDead) return false;
        if (e instanceof EntityPlayer) {
            EntityPlayer player = (EntityPlayer) e;
            if (Utils.isFriended(player)) return false;
            if (teamCheck.isToggled() && Utils.isTeamMate(player)) return false;
            if (botCheck.isToggled() && AntiBot.isBot(player)) return false;
            return true;
        }
        return !playersOnly.isToggled();
    }

    private boolean shouldQueuePacket(Packet<?> packet) {
        if (target == null) return false;
        
        if (packet instanceof S14PacketEntity) {
            S14PacketEntity p = (S14PacketEntity) packet;
            Entity e = p.getEntity(mc.theWorld);
            return e == target;
        }
        if (packet instanceof S18PacketEntityTeleport) {
            return ((S18PacketEntityTeleport) packet).getEntityId() == target.getEntityId();
        }
        if (packet instanceof S19PacketEntityHeadLook) {
            Entity e = ((S19PacketEntityHeadLook) packet).getEntity(mc.theWorld);
            return e == target;
        }
        if (packet instanceof S12PacketEntityVelocity) {
            return ((S12PacketEntityVelocity) packet).getEntityID() == target.getEntityId();
        }
        if (packet instanceof S27PacketExplosion) {
            return true;
        }
        return false;
    }

    @SuppressWarnings("unchecked")
    private void releaseAll() {
        if (mc.getNetHandler() == null) return;
        PacketEntry entry;
        while ((entry = packetQueue.poll()) != null) {
            try {
                ((Packet<INetHandlerPlayClient>) entry.packet).processPacket(mc.getNetHandler());
            } catch (Exception e) {
                // Ignore
            }
        }
        backtrackStartTime = 0L;
    }

    @EventListener
    public void onPreAttack(PreAttackEvent event) {
        if (!Utils.nullCheck()) return;
        if (event.getEntity() instanceof EntityLivingBase) {
            EntityLivingBase e = (EntityLivingBase) event.getEntity();
            if (isValidTarget(e) && isInRange(e)) {
                target = e;
                if (trackedPosition == null) {
                    trackedPosition = new Vec3(e.posX, e.posY, e.posZ);
                    updateGhostBox();
                }
                if (backtrackStartTime == 0L) {
                    backtrackStartTime = System.currentTimeMillis();
                }
            }
        }
    }

    @EventListener(priority = 5)
    public void onReceivePacket(ReceivePacketEvent event) {
        if (!Utils.nullCheck()) return;

        Packet<?> packet = event.getPacket();
        
        // Update tracked position from movement packets (BEFORE queueing)
        updateTrackedPosition(packet);
        
        // Queue target packets to delay them
        if (target != null && shouldQueuePacket(packet)) {
            if (backtrackStartTime == 0L) backtrackStartTime = System.currentTimeMillis();
            packetQueue.add(new PacketEntry(packet, System.currentTimeMillis()));
            event.cancel();
        }
    }

    private void updateTrackedPosition(Packet<?> packet) {
        if (target == null) return;

        if (packet instanceof S14PacketEntity) {
            S14PacketEntity p = (S14PacketEntity) packet;
            Entity e = p.getEntity(mc.theWorld);
            if (e == null || e != target) return;

            Vec3 base = (trackedPosition != null) ? trackedPosition
                    : new Vec3(target.posX, target.posY, target.posZ);

            double dx = p.func_149062_c() / 32.0;
            double dy = p.func_149061_d() / 32.0;
            double dz = p.func_149064_e() / 32.0;
            trackedPosition = base.addVector(dx, dy, dz);
            updateGhostBox();

        } else if (packet instanceof S18PacketEntityTeleport) {
            S18PacketEntityTeleport p = (S18PacketEntityTeleport) packet;
            if (p.getEntityId() != target.getEntityId()) return;

            trackedPosition = new Vec3(p.getX() / 32.0, p.getY() / 32.0, p.getZ() / 32.0);
            updateGhostBox();
        }
    }

    private void updateGhostBox() {
        if (trackedPosition != null && target != null) {
            double hw = target.width / 2.0;
            ghostBox = new AxisAlignedBB(
                    trackedPosition.xCoord - hw, trackedPosition.yCoord,
                    trackedPosition.zCoord - hw,
                    trackedPosition.xCoord + hw, trackedPosition.yCoord + target.height,
                    trackedPosition.zCoord + hw
            );
        }
    }

    @EventListener
    public void onPreUpdate(PreUpdateEvent event) {
        if (!Utils.nullCheck()) return;

        // Find/update target
        EntityLivingBase newTarget = findTarget();
        if (newTarget != target) {
            releaseAll();
            target = newTarget;
            trackedPosition = null;
            ghostBox = null;
        }

        if (target == null) {
            packetQueue.clear();
            backtrackStartTime = 0L;
            return;
        }

        // Initialize tracked position
        if (trackedPosition == null) {
            trackedPosition = new Vec3(target.posX, target.posY, target.posZ);
            updateGhostBox();
            backtrackStartTime = System.currentTimeMillis();
        }

        // Check release conditions
        boolean shouldRelease = false;
        
        if (!isInRange(target)) shouldRelease = true;
        if (backtrackStartTime > 0 && System.currentTimeMillis() - backtrackStartTime > (int) delay.getInput()) shouldRelease = true;
        if (releaseOnHit.isToggled() && target.hurtTime > 0) shouldRelease = true;
        if (target.isDead) shouldRelease = true;

        if (shouldRelease) {
            releaseAll();
        }
    }

    @EventListener
    public void onWorldChange(WorldChangeEvent event) {
        releaseAll();
        target = null;
        trackedPosition = null;
        ghostBox = null;
    }

    @EventListener(priority = 5)
    public void onRender3D(Render3DEvent event) {
        if (!Utils.nullCheck() || !esp.isToggled()) return;
        if (target == null || ghostBox == null) return;

        // Only render if ghost is at a different position
        AxisAlignedBB currentBox = target.getEntityBoundingBox();
        double dx = ghostBox.minX - currentBox.minX;
        double dy = ghostBox.minY - currentBox.minY;
        double dz = ghostBox.minZ - currentBox.minZ;
        if (Math.abs(dx) < 0.01 && Math.abs(dy) < 0.01 && Math.abs(dz) < 0.01) return;

        // Render ghost box
        double renderPosX = mc.getRenderManager().viewerPosX;
        double renderPosY = mc.getRenderManager().viewerPosY;
        double renderPosZ = mc.getRenderManager().viewerPosZ;

        AxisAlignedBB aabb = new AxisAlignedBB(
                ghostBox.minX - renderPosX,
                ghostBox.minY - renderPosY,
                ghostBox.minZ - renderPosZ,
                ghostBox.maxX - renderPosX,
                ghostBox.maxY - renderPosY,
                ghostBox.maxZ - renderPosZ
        );

        Color color = new Color(100, 150, 255, 80);
        
        GlStateManager.pushMatrix();
        GlStateManager.enableBlend();
        GlStateManager.disableTexture2D();
        GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
        
        RenderUtils.renderBox(
                (int) aabb.minX, (int) aabb.minY, (int) aabb.minZ,
                (int) aabb.maxX, (int) aabb.maxY, (int) aabb.maxZ,
                color.getRGB(), true, true
        );
        
        GlStateManager.enableTexture2D();
        GlStateManager.disableBlend();
        GlStateManager.popMatrix();
    }

    private EntityLivingBase findTarget() {
        ArrayList<EntityLivingBase> candidates = new ArrayList<>();
        for (Entity entity : mc.theWorld.loadedEntityList) {
            if (!(entity instanceof EntityLivingBase)) continue;
            EntityLivingBase e = (EntityLivingBase) entity;
            if (isValidTarget(e) && isInRange(e)) {
                candidates.add(e);
            }
        }
        
        if (candidates.isEmpty()) return null;
        
        candidates.sort(Comparator.comparingDouble(mc.thePlayer::getDistanceToEntity));
        return candidates.get(0);
    }

    private static class PacketEntry {
        final Packet<?> packet;
        final long time;

        PacketEntry(Packet<?> packet, long time) {
            this.packet = packet;
            this.time = time;
        }
    }
}
