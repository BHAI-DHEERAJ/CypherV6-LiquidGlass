package keystrokesmod.module.impl.combat;

import keystrokesmod.event.player.PreAttackEvent;
import keystrokesmod.event.player.PreUpdateEvent;
import keystrokesmod.eventbus.annotations.EventListener;
import keystrokesmod.module.Module;
import keystrokesmod.module.impl.other.RotationHandler;
import keystrokesmod.module.setting.impl.ButtonSetting;
import keystrokesmod.utility.Utils;
import net.minecraft.entity.Entity;

import java.util.Random;

/**
 * Flicks the head 90° left/right, then back to the original direction, before attacking.
 * <p>
 * The sequence: save original rotation → rotate 90° → rotate back → attack.
 * Both client-side and server-side rotations are applied, so the flick is visible to you
 * and to other players.
 */
public class HeadRot extends Module {
    private final ButtonSetting randomDirection;
    private final ButtonSetting leftOnly;
    private final ButtonSetting rightOnly;

    private final Random random = new Random();

    // State machine for the rotation sequence
    private enum State {
        IDLE,           // Waiting for attack trigger
        ROTATING_AWAY,  // Head is turning 90°
        ROTATING_BACK,  // Head is returning to original
        READY_TO_ATTACK // Original rotation restored, attack can proceed
    }

    private State currentState = State.IDLE;
    private Entity pendingTarget;
    private float originalYaw;
    private float originalPitch;
    private float targetYaw;
    private int stateTimer;

    public HeadRot() {
        super("HeadRot", category.combat, "Flicks head left/right before attacking.");
        this.registerSetting(randomDirection = new ButtonSetting("Random direction", true,
                "Randomly rotates left or right before each attack."));
        this.registerSetting(leftOnly = new ButtonSetting("Left only", false,
                "Always rotate left. Overrides random direction."));
        this.registerSetting(rightOnly = new ButtonSetting("Right only", false,
                "Always rotate right. Overrides random direction."));
    }

    @Override
    public void onDisable() {
        reset();
    }

    private void reset() {
        currentState = State.IDLE;
        pendingTarget = null;
        stateTimer = 0;
    }

    @EventListener(priority = 100)
    public void onPreAttack(PreAttackEvent event) {
        if (!Utils.nullCheck()) return;
        if (currentState != State.IDLE) {
            // Already in a flick sequence, block this attack
            event.setCancelled(true);
            return;
        }

        // Save the target and original rotation
        pendingTarget = event.getEntity();
        originalYaw = mc.thePlayer.rotationYaw;
        originalPitch = mc.thePlayer.rotationPitch;

        // Determine rotation direction
        boolean goLeft;
        if (leftOnly.isToggled()) {
            goLeft = true;
        } else if (rightOnly.isToggled()) {
            goLeft = false;
        } else {
            goLeft = random.nextBoolean();
        }

        // Calculate target yaw (90° left or right)
        targetYaw = goLeft ? originalYaw - 90.0f : originalYaw + 90.0f;
        targetYaw = normalizeYaw(targetYaw);

        // Cancel this attack, start the flick sequence
        event.setCancelled(true);
        currentState = State.ROTATING_AWAY;
        stateTimer = 0;
    }

    @EventListener
    public void onPreUpdate(PreUpdateEvent event) {
        if (!Utils.nullCheck()) {
            reset();
            return;
        }

        stateTimer++;

        switch (currentState) {
            case ROTATING_AWAY:
                // Apply the 90° rotation
                mc.thePlayer.rotationYaw = targetYaw;
                mc.thePlayer.rotationPitch = originalPitch;
                RotationHandler.setRotationYaw(targetYaw);
                RotationHandler.setRotationPitch(originalPitch);

                if (stateTimer >= 2) {
                    // Waited 2 ticks at 90°, now rotate back
                    currentState = State.ROTATING_BACK;
                    stateTimer = 0;
                }
                break;

            case ROTATING_BACK:
                // Return to original rotation
                mc.thePlayer.rotationYaw = originalYaw;
                mc.thePlayer.rotationPitch = originalPitch;
                RotationHandler.setRotationYaw(originalYaw);
                RotationHandler.setRotationPitch(originalPitch);

                if (stateTimer >= 1) {
                    // Rotation restored, ready to attack
                    currentState = State.READY_TO_ATTACK;
                    stateTimer = 0;
                }
                break;

            case READY_TO_ATTACK:
                // Perform the attack now
                if (pendingTarget != null && pendingTarget.isEntityAlive()) {
                    Utils.attackEntity(pendingTarget, true);
                }
                reset();
                break;

            case IDLE:
            default:
                break;
        }
    }

    private float normalizeYaw(float yaw) {
        yaw = yaw % 360.0f;
        if (yaw >= 180.0f) {
            yaw -= 360.0f;
        } else if (yaw < -180.0f) {
            yaw += 360.0f;
        }
        return yaw;
    }
}
