package keystrokesmod.module.impl.combat;

import keystrokesmod.event.client.ClickEvent;
import keystrokesmod.event.network.AttackEntityEvent;
import keystrokesmod.event.player.PostMotionEvent;
import keystrokesmod.event.player.PreAttackEvent;
import keystrokesmod.eventbus.annotations.EventListener;
import keystrokesmod.module.Module;
import keystrokesmod.module.impl.other.RotationHandler;
import keystrokesmod.module.setting.impl.ButtonSetting;
import keystrokesmod.module.setting.impl.ModeSetting;
import keystrokesmod.module.setting.impl.SliderSetting;
import keystrokesmod.utility.Utils;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.MathHelper;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.network.play.client.C03PacketPlayer;

import java.util.concurrent.ThreadLocalRandom;

public class HitFlick extends Module {
    private final SliderSetting angle = new SliderSetting("Angle", 90, 0, 180, 1, "°");
    private final ModeSetting direction = new ModeSetting("Direction", new String[]{"Right", "Left", "Random"}, 0);
    private final SliderSetting chance = new SliderSetting("Chance", 100, 0, 100, 1, "%");
    private final ButtonSetting onlyPlayers = new ButtonSetting("Only players", false);

    private enum State { IDLE, WAIT_FLICK, WAIT_ATTACK }

    private State state = State.IDLE;
    private Entity pendingTarget;
    private float restoreYaw;
    private float restorePitch;
    private float flickYaw;
    private boolean internalAttack;
    private boolean swingSuppressed;
    private long swingSuppressUntil;

    public HitFlick() {
        super("HitFlick", category.combat,
                "Before an attack, flick the server-side yaw by a set angle for one tick, restore it, then hit.");
        this.registerSetting(angle, direction, chance, onlyPlayers);
    }

    @Override
    public void onDisable() {
        if (state == State.WAIT_ATTACK && mc != null && mc.thePlayer != null) {
            mc.thePlayer.sendQueue.addToSendQueue(
                    new C03PacketPlayer.C05PacketPlayerLook(restoreYaw, restorePitch, mc.thePlayer.onGround));
        }
        reset();
    }

    private void reset() {
        state = State.IDLE;
        pendingTarget = null;
        internalAttack = false;
        swingSuppressed = false;
        swingSuppressUntil = 0L;
    }

    /** Suppresses the vanilla swing that precedes attackEntity on a flicked click. */
    @EventListener(priority = 10)
    public void onClick(ClickEvent event) {
        swingSuppressed = false;
        if (!Utils.nullCheck() || mc.currentScreen != null || state != State.IDLE) {
            return;
        }
        MovingObjectPosition hit = mc.objectMouseOver;
        if (hit == null || hit.typeOfHit != MovingObjectPosition.MovingObjectType.ENTITY || hit.entityHit == null) {
            return;
        }
        if (!shouldFlick(hit.entityHit)) {
            return;
        }
        event.cancel();
        swingSuppressed = true;
        swingSuppressUntil = System.currentTimeMillis() + 80L;
    }

    @EventListener
    public void onPreAttack(PreAttackEvent event) {
        if (intercept(event.getEntity())) {
            event.cancel();
        }
    }

    @EventListener
    public void onAttackEntity(AttackEntityEvent event) {
        if (intercept(event.getTarget())) {
            event.cancel();
        }
    }

    private boolean intercept(Entity target) {
        if (internalAttack || !Utils.nullCheck()) {
            return false;
        }

        if (state != State.IDLE) {
            swingSuppressed = false;
            return true;
        }

        final long now = System.currentTimeMillis();
        final boolean alreadyRolled = swingSuppressed && now <= swingSuppressUntil;
        swingSuppressed = false;
        swingSuppressUntil = 0L;

        if (target == null || target.isDead || (!alreadyRolled && !shouldFlick(target))) {
            return false;
        }

        restoreYaw = RotationHandler.getRotationYaw();
        restorePitch = RotationHandler.getRotationPitch();
        flickYaw = MathHelper.wrapAngleTo180_float(restoreYaw + signedAngle());
        pendingTarget = target;
        state = State.WAIT_FLICK;
        return true;
    }

    private boolean shouldFlick(Entity target) {
        if (onlyPlayers.isToggled() && !(target instanceof EntityPlayer)) {
            return false;
        }
        return ThreadLocalRandom.current().nextDouble(0.0, 100.0) <= chance.getInput();
    }

    private float signedAngle() {
        final float magnitude = (float) angle.getInput();
        switch ((int) direction.getInput()) {
            case 1:
                return -magnitude;
            case 2:
                return ThreadLocalRandom.current().nextBoolean() ? magnitude : -magnitude;
            default:
                return magnitude;
        }
    }

    @EventListener
    public void onPostMotion(PostMotionEvent event) {
        if (state == State.IDLE) {
            return;
        }
        if (!Utils.nullCheck()) {
            reset();
            return;
        }

        if (state == State.WAIT_FLICK) {
            if (pendingTarget == null || pendingTarget.isDead || pendingTarget.worldObj != mc.theWorld) {
                reset();
                return;
            }
            mc.thePlayer.sendQueue.addToSendQueue(
                    new C03PacketPlayer.C05PacketPlayerLook(flickYaw, restorePitch, mc.thePlayer.onGround));
            state = State.WAIT_ATTACK;
            return;
        }

        // Restore is sent after onUpdateWalkingPlayer's rotation packet, so it is the last
        // rotation the server sees before the delayed attack packet.
        mc.thePlayer.sendQueue.addToSendQueue(
                new C03PacketPlayer.C05PacketPlayerLook(restoreYaw, restorePitch, mc.thePlayer.onGround));

        Entity target = pendingTarget;
        reset();
        if (target != null && !target.isDead && target.worldObj == mc.theWorld) {
            internalAttack = true;
            try {
                Utils.attackEntity(target, true);
            } finally {
                internalAttack = false;
            }
        }
    }
}
