package keystrokesmod.module.impl.combat;

import keystrokesmod.event.network.AttackEntityEvent;
import keystrokesmod.event.player.PostMotionEvent;
import keystrokesmod.event.player.PreAttackEvent;
import keystrokesmod.event.player.PreMotionEvent;
import keystrokesmod.event.player.PreUpdateEvent;
import keystrokesmod.event.world.WorldChangeEvent;
import keystrokesmod.eventbus.annotations.EventListener;
import keystrokesmod.module.Module;
import keystrokesmod.module.impl.other.RotationHandler;
import keystrokesmod.module.setting.impl.ButtonSetting;
import keystrokesmod.module.setting.impl.ModeSetting;
import keystrokesmod.module.setting.impl.SliderSetting;
import keystrokesmod.utility.Utils;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.MathHelper;

import java.util.concurrent.ThreadLocalRandom;

/**
 * One-tick pre-attack yaw flick.
 *
 * <p>The attack is intercepted, the flick is sent as the normal PreMotion rotation on the next
 * tick, the real attack packet is sent in PostMotion while the server still holds the flick yaw,
 * and the rotation is restored on the following tick. With {@code Look view} enabled the client
 * camera and body are moved with the flick too, the same way GigaLB's look view shows its aim
 * rotation instead of keeping it server-only.</p>
 */
public class HitFlick extends Module {
    private final SliderSetting angle = new SliderSetting("Angle", 90, 0, 180, 1, "°");
    private final ModeSetting direction = new ModeSetting("Direction", new String[]{"Right", "Left", "Random"}, 0);
    private final SliderSetting chance = new SliderSetting("Chance", 100, 0, 100, 1, "%");
    private final ButtonSetting onlyPlayers = new ButtonSetting("Only players", false);
    private final ButtonSetting lookView = new ButtonSetting("Look view", true,
            "Show the flick on your own camera and body, like GigaLB look view.");

    private enum State { IDLE, FLICK_PENDING, ATTACK_PENDING, RESTORE_PENDING }

    private State state = State.IDLE;
    private Entity pendingTarget;
    private float serverYaw;
    private float serverPitch;
    private float flickYaw;
    private float flickPitch;
    private float clientYaw;
    private float clientPitch;
    private float clientPrevYaw;
    private float clientPrevPitch;
    private float clientYawHead;
    private float clientPrevYawHead;
    private float clientRenderYawOffset;
    private float clientPrevRenderYawOffset;
    private boolean clientFlickApplied;
    private boolean internalAttack;

    public HitFlick() {
        super("HitFlick", category.combat,
                "Before an attack, flick the server-side yaw by a set angle for one tick, restore it, then hit.");
        this.registerSetting(angle, direction, chance, onlyPlayers, lookView);
    }

    @Override
    public void onDisable() {
        restoreClientFlick();
        reset();
    }

    private void reset() {
        state = State.IDLE;
        pendingTarget = null;
        internalAttack = false;
        clientFlickApplied = false;
    }

    @EventListener
    public void onWorldChange(WorldChangeEvent event) {
        restoreClientFlick();
        reset();
    }

    @EventListener
    public void onPreAttack(PreAttackEvent event) {
        if (internalAttack) {
            return;
        }
        if (intercept(event.getEntity())) {
            event.cancel();
        }
    }

    @EventListener
    public void onAttackEntity(AttackEntityEvent event) {
        if (internalAttack) {
            return;
        }
        if (intercept(event.getTarget())) {
            event.cancel();
        }
    }

    private boolean intercept(Entity target) {
        if (!Utils.nullCheck()) {
            return false;
        }

        if (state != State.IDLE) {
            // Another click while the one-tick flick / attack is in flight. Let the queued
            // attack finish first instead of starting a second flick on top of it.
            return true;
        }

        if (target == null || target.isDead || target.worldObj != mc.theWorld) {
            return false;
        }
        if (!shouldFlick(target)) {
            return false;
        }

        serverYaw = RotationHandler.getRotationYaw();
        serverPitch = RotationHandler.getRotationPitch();
        flickYaw = MathHelper.wrapAngleTo180_float(serverYaw + signedAngle());
        flickPitch = serverPitch;

        final EntityPlayerSP player = mc.thePlayer;
        clientYaw = player.rotationYaw;
        clientPitch = player.rotationPitch;
        clientPrevYaw = player.prevRotationYaw;
        clientPrevPitch = player.prevRotationPitch;
        clientYawHead = player.rotationYawHead;
        clientPrevYawHead = player.prevRotationYawHead;
        clientRenderYawOffset = player.renderYawOffset;
        clientPrevRenderYawOffset = player.prevRenderYawOffset;

        pendingTarget = target;
        state = State.FLICK_PENDING;
        return true;
    }

    private boolean shouldFlick(Entity target) {
        if (onlyPlayers.isToggled() && !(target instanceof EntityPlayer)) {
            return false;
        }
        return chance.getInput() >= 100.0
                || ThreadLocalRandom.current().nextDouble(0.0, 100.0) <= chance.getInput();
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

    /**
     * Runs last on PreMotion so no other rotation module can overwrite the flick in the same tick,
     * and overrides the outgoing rotation packet directly.
     */
    @EventListener(priority = -100)
    public void onPreMotion(PreMotionEvent event) {
        if (state == State.FLICK_PENDING) {
            if (pendingTarget == null || pendingTarget.isDead || pendingTarget.worldObj != mc.theWorld) {
                reset();
                return;
            }

            event.setYaw(flickYaw);
            event.setPitch(flickPitch);

            if (lookView.isToggled()) {
                applyClientFlick(flickYaw, flickPitch);
            }
            state = State.ATTACK_PENDING;
        } else if (state == State.RESTORE_PENDING) {
            // Normally PreUpdate has already restored the client rotation before this tick's
            // PreMotion event was constructed; this is the fallback if the update hook was skipped.
            restoreClientFlick();
            event.setYaw(clientYaw);
            event.setPitch(clientPitch);
            state = State.IDLE;
        }
    }

    @EventListener
    public void onPostMotion(PostMotionEvent event) {
        if (state != State.ATTACK_PENDING) {
            return;
        }

        final Entity target = pendingTarget;
        final boolean showFlick = lookView.isToggled() && clientFlickApplied;

        if (target == null || target.isDead || target.worldObj != mc.theWorld) {
            restoreClientFlick();
            reset();
            return;
        }

        // The PreMotion rotation packet for this tick already carried the flick yaw, so the server
        // reads this C02 at the flick angle. The restore follows on the next tick.
        internalAttack = true;
        try {
            Utils.attackEntity(target, true);
        } finally {
            internalAttack = false;
        }

        pendingTarget = null;
        if (showFlick) {
            state = State.RESTORE_PENDING;
        } else {
            state = State.IDLE;
        }
    }

    @EventListener
    public void onPreUpdate(PreUpdateEvent event) {
        if (state == State.RESTORE_PENDING) {
            restoreClientFlick();
            state = State.IDLE;
        }
    }

    private void applyClientFlick(float yaw, float pitch) {
        final EntityPlayerSP player = mc.thePlayer;
        if (player == null) {
            return;
        }

        player.rotationYaw = yaw;
        player.prevRotationYaw = yaw;
        player.rotationPitch = pitch;
        player.prevRotationPitch = pitch;
        player.rotationYawHead = yaw;
        player.prevRotationYawHead = yaw;
        player.renderYawOffset = yaw;
        player.prevRenderYawOffset = yaw;
        clientFlickApplied = true;
    }

    private void restoreClientFlick() {
        if (!clientFlickApplied) {
            return;
        }
        final EntityPlayerSP player = mc.thePlayer;
        if (player != null) {
            player.rotationYaw = clientYaw;
            player.prevRotationYaw = clientPrevYaw;
            player.rotationPitch = clientPitch;
            player.prevRotationPitch = clientPrevPitch;
            player.rotationYawHead = clientYawHead;
            player.prevRotationYawHead = clientPrevYawHead;
            player.renderYawOffset = clientRenderYawOffset;
            player.prevRenderYawOffset = clientPrevRenderYawOffset;
        }
        clientFlickApplied = false;
    }
}
