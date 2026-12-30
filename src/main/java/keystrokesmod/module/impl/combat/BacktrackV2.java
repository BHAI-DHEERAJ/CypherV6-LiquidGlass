package keystrokesmod.module.impl.combat;

import keystrokesmod.event.network.ReceivePacketEvent;
import keystrokesmod.event.player.PreAttackEvent;
import keystrokesmod.event.player.PreUpdateEvent;
import keystrokesmod.event.render.Render3DEvent;
import keystrokesmod.event.world.WorldChangeEvent;
import keystrokesmod.eventbus.annotations.EventListener;
import keystrokesmod.eventbus.types.Priority;
import keystrokesmod.module.Module;
import keystrokesmod.module.impl.other.RotationHandler;
import keystrokesmod.module.impl.world.AntiBot;
import keystrokesmod.module.setting.impl.ButtonSetting;
import keystrokesmod.module.setting.impl.SliderSetting;
import keystrokesmod.utility.render.RenderUtils;
import keystrokesmod.utility.Utils;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.network.Packet;
import net.minecraft.network.play.INetHandlerPlayClient;
import net.minecraft.network.play.server.S08PacketPlayerPosLook;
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
 * Delays incoming position/velocity packets to create a "ghost" of the target
 * at a past position, making them easier to hit. Supports adaptive delay that
 * adjusts based on distance, safe zone detection, and visual indicators.
 */
public class BacktrackV2 extends Module {
    private final SliderSetting range = new SliderSetting("Range", 3.5F, 1.0F, 8.0F, 0.1F, "blocks");
    private final ButtonSetting adaptive = new ButtonSetting("Adaptive", true,
            "Adjust delay based on distance to target");
    private final SliderSetting normalDelay = new SliderSetting("Normal delay", 100, 50, 1000, 10, "ms");
    private final SliderSetting adaptiveDelay = new SliderSetting("Adaptive delay", 100, 50, 1000, 10, "ms");
    private final ButtonSetting releaseOnHit = new ButtonSetting("Release on hit", true,
            "Release all packets when target takes damage");
    private final ButtonSetting playersOnly = new ButtonSetting("Players only", true);
    private final ButtonSetting teamCheck = new ButtonSetting("Team check", true);
    private final ButtonSetting botCheck = new ButtonSetting("Bot check", true);
    private final ButtonSetting esp = new ButtonSetting("ESP", true, "Show ghost position");

    private final ConcurrentLinkedQueue<PacketEntry> incomingQueue = new ConcurrentLinkedQueue<>();
    private Vec3 trackedPosition = null;
    private EntityLivingBase target;
    private EntityLivingBase lastAttacked;
    private long lastAttackTime = 0L;
    private static final long COMBAT_LOCK_MS = 3000L;
    private AxisAlignedBB realAABB;
    private long backtrackStartTime = 0L;

    public BacktrackV2() {
        super("BacktrackV2", category.combat, "Advanced backtrack with adaptive delay and visual ESP.");
        this.registerSetting(range, adaptive, normalDelay, adaptiveDelay, releaseOnHit, 
                playersOnly, teamCheck, botCheck, esp);
    }

    @Override
    public void onEnable() {
        releaseAll();
        trackedPosition = null;
        realAABB = null;
        backtrackStartTime = 0L;
        target = null;
        lastAttacked = null;
        lastAttackTime = 0L;
    }

    @Override
    public void onDisable() {
        releaseAll();
        trackedPosition = null;
        realAABB = null;
        target = null;
        lastAttacked = null;
        lastAttackTime = 0L;
    }

    @Override
    public String getInfo() {
        return currentMaxDelay() + "ms";
    }

    private int currentMaxDelay() {
        return adaptive.isToggled() ? (int) adaptiveDelay.getInput() : (int) normalDelay.getInput();
    }

    private boolean isInCombat() {
        if (lastAttacked == null || lastAttacked != target || lastAttacked.isDead) return false;
        return System.currentTimeMillis() - lastAttackTime <= COMBAT_LOCK_MS;
    }

    private boolean canBacktrack() {
        if (target == null || target.isDead) return false;
        if (trackedPosition == null) return false;
        if (distanceTo(trackedPosition) > range.getInput()) return false;
        if (backtrackStartTime > 0 && System.currentTimeMillis() - backtrackStartTime > currentMaxDelay()) return false;
        
        double distReal = distanceTo(trackedPosition);
        double distCurrent = mc.thePlayer.getDistanceToEntity(target);
        
        return adaptive.isToggled() ? distReal > distCurrent : distReal > distCurrent + 0.1;
    }

    private boolean shouldQueueIncoming(Packet<?> p) {
        if (p instanceof S12PacketEntityVelocity) {
            return ((S12PacketEntityVelocity) p).getEntityID() == target.getEntityId();
        }
        if (p instanceof S27PacketExplosion) return true;
        if (p instanceof S14PacketEntity) {
            Entity e = ((S14PacketEntity) p).getEntity(mc.theWorld);
            return e != null && e == target;
        }
        if (p instanceof S18PacketEntityTeleport) {
            return ((S18PacketEntityTeleport) p).getEntityId() == target.getEntityId();
        }
        if (p instanceof S19PacketEntityHeadLook) {
            return ((S19PacketEntityHeadLook) p).getEntity(mc.theWorld) == target;
        }
        return false;
    }

    private void releaseIncoming() {
        if (mc.getNetHandler() == null) return;
        PacketEntry entry;
        while ((entry = incomingQueue.poll()) != null) {
            processPacketUnchecked(entry.packet);
        }
        backtrackStartTime = 0L;
    }

    @SuppressWarnings("unchecked")
    private static <T extends INetHandlerPlayClient> void processPacketUnchecked(Packet<T> packet) {
        packet.processPacket((T) mc.getNetHandler());
    }

    private void releaseAll() {
        releaseIncoming();
    }

    private void updateRealPosition(Packet<?> packet) {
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

        } else if (packet instanceof S18PacketEntityTeleport) {
            S18PacketEntityTeleport p = (S18PacketEntityTeleport) packet;
            if (p.getEntityId() != target.getEntityId()) return;

            trackedPosition = new Vec3(p.getX() / 32.0, p.getY() / 32.0, p.getZ() / 32.0);
        }

        if (trackedPosition != null) {
            double hw = target.width / 2.0;
            realAABB = new AxisAlignedBB(
                    trackedPosition.xCoord - hw, trackedPosition.yCoord,
                    trackedPosition.zCoord - hw,
                    trackedPosition.xCoord + hw, trackedPosition.yCoord + target.height,
                    trackedPosition.zCoord + hw
            );
        }
    }

    @EventListener
    public void onPreAttack(PreAttackEvent event) {
        if (!Utils.nullCheck()) return;
        if (event.getEntity() instanceof EntityLivingBase) {
            lastAttacked = (EntityLivingBase) event.getEntity();
            lastAttackTime = System.currentTimeMillis();
        }
    }

    @EventListener(priority = Priority.HIGH)
    public void onReceivePacket(ReceivePacketEvent event) {
        if (!Utils.nullCheck()) return;
        if (event.isCancelled()) return;

        Packet<?> packet = event.getPacket();
        updateRealPosition(packet);
        
        if (target == null) return;
        
        if (canBacktrack() && shouldQueueIncoming(packet)) {
            if (backtrackStartTime == 0L) backtrackStartTime = System.currentTimeMillis();
            incomingQueue.add(new PacketEntry(packet, System.currentTimeMillis()));
            event.setCancelled(true);
        } else if (!canBacktrack() && !incomingQueue.isEmpty()) {
            releaseIncoming();
        }
    }

    @EventListener
    public void onPreUpdate(PreUpdateEvent event) {
        if (!Utils.nullCheck()) return;

        EntityLivingBase newTarget = resolveTarget();
        if (newTarget != target) {
            releaseAll();
            realAABB = null;
            trackedPosition = null;
        }
        target = newTarget;

        if (target == null) return;

        if (trackedPosition == null) {
            trackedPosition = new Vec3(target.posX, target.posY, target.posZ);
            double hw = target.width / 2.0;
            realAABB = new AxisAlignedBB(
                    trackedPosition.xCoord - hw, trackedPosition.yCoord,
                    trackedPosition.zCoord - hw,
                    trackedPosition.xCoord + hw, trackedPosition.yCoord + target.height,
                    trackedPosition.zCoord + hw
            );
        }

        boolean shouldRelease = false;
        if (mc.thePlayer.hurtTime == mc.thePlayer.maxHurtTime && mc.thePlayer.maxHurtTime > 0) shouldRelease = true;
        if (distanceTo(trackedPosition) > range.getInput()) shouldRelease = true;
        if (backtrackStartTime > 0 && System.currentTimeMillis() - backtrackStartTime > currentMaxDelay()) shouldRelease = true;
        if (releaseOnHit.isToggled() && target.hurtTime == 1) shouldRelease = true;

        if (shouldRelease) {
            releaseAll();
        }
    }

    @EventListener
    public void onWorldChange(WorldChangeEvent event) {
        releaseAll();
        target = null;
        lastAttacked = null;
        trackedPosition = null;
        realAABB = null;
    }

    @EventListener(priority = Priority.HIGH)
    public void onRender3D(Render3DEvent event) {
        if (!Utils.nullCheck() || !esp.isToggled()) return;
        if (target == null || realAABB == null) return;

        // Only render if ghost is at a different position
        AxisAlignedBB visual = target.getEntityBoundingBox();
        double dx = realAABB.minX - visual.minX;
        double dy = realAABB.minY - visual.minY;
        double dz = realAABB.minZ - visual.minZ;
        if (Math.abs(dx) < 0.01 && Math.abs(dy) < 0.01 && Math.abs(dz) < 0.01) return;

        // Render a box at the tracked position to show where the target "ghost" is
        double renderPosX = mc.getRenderManager().viewerPosX;
        double renderPosY = mc.getRenderManager().viewerPosY;
        double renderPosZ = mc.getRenderManager().viewerPosZ;

        AxisAlignedBB aabb = new AxisAlignedBB(
                realAABB.minX - renderPosX,
                realAABB.minY - renderPosY,
                realAABB.minZ - renderPosZ,
                realAABB.maxX - renderPosX,
                realAABB.maxY - renderPosY,
                realAABB.maxZ - renderPosZ
        );

        // Render entity box with blue color for ghost
        int color = new Color(100, 100, 255, 100).getRGB();
        RenderUtils.renderEntity(target, 1, 0.0, 0.0, color, false);
    }

    private EntityLivingBase resolveTarget() {
        if (lastAttacked != null && !lastAttacked.isDead
                && System.currentTimeMillis() - lastAttackTime <= COMBAT_LOCK_MS
                && mc.thePlayer.getDistanceToEntity(lastAttacked) <= range.getInput() * 2.0F) {
            return lastAttacked;
        }

        ArrayList<EntityLivingBase> candidates = new ArrayList<>();
        for (Entity entity : mc.theWorld.loadedEntityList) {
            if (!(entity instanceof EntityLivingBase)) continue;
            EntityLivingBase e = (EntityLivingBase) entity;
            if (isValidTarget(e) && mc.thePlayer.getDistanceToEntity(e) <= range.getInput()) {
                candidates.add(e);
            }
        }
        
        if (candidates.isEmpty()) return null;
        
        // Sort by angle to find closest in crosshair
        candidates.sort(Comparator.comparingDouble(this::angleToEntity));
        return candidates.get(0);
    }

    private boolean isValidTarget(EntityLivingBase e) {
        if (e == mc.thePlayer) return false;
        if (e.isDead) return false;
        
        if (e instanceof EntityPlayer) {
            EntityPlayer player = (EntityPlayer) e;
            if (!playersOnly.isToggled() && !(e instanceof EntityPlayer)) return false;
            if (Utils.isFriended(player)) return false;
            if (teamCheck.isToggled() && Utils.isTeamMate(player)) return false;
            if (botCheck.isToggled() && AntiBot.isBot(player)) return false;
            return true;
        }
        return false;
    }

    private double distanceTo(Vec3 v) {
        return mc.thePlayer.getDistance(v.xCoord, v.yCoord, v.zCoord);
    }

    private double angleToEntity(EntityLivingBase e) {
        double dx = e.posX - mc.thePlayer.posX;
        double dz = e.posZ - mc.thePlayer.posZ;
        float angle = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90);
        float yaw = RotationHandler.getRotationYaw();
        float diff = Math.abs(angle - yaw) % 360;
        if (diff > 180) diff = 360 - diff;
        return diff;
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
