package keystrokesmod.module.impl.combat;

import keystrokesmod.event.player.PreAttackEvent;
import keystrokesmod.event.player.PreUpdateEvent;
import keystrokesmod.event.render.Render3DEvent;
import keystrokesmod.eventbus.annotations.EventListener;
import keystrokesmod.module.Module;
import keystrokesmod.module.impl.other.RotationHandler;
import keystrokesmod.module.setting.impl.ButtonSetting;
import keystrokesmod.module.setting.impl.SliderSetting;
import keystrokesmod.utility.Utils;
import net.minecraft.entity.Entity;

import java.util.Random;

/**
 * Flicks the head left/right, then back to the original direction, before attacking.
 * <p>
 * The sequence: save original rotation → rotate → rotate back → attack.
 * Both client-side and server-side rotations are applied, so the flick is visible to you
 * and to other players. Includes visual indicator showing head movement.
 */
public class HeadRot extends Module {
    private final ButtonSetting randomDirection;
    private final ButtonSetting leftOnly;
    private final ButtonSetting rightOnly;
    private final SliderSetting rotationAngle;
    private final ButtonSetting showMovement;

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
        this.registerSetting(rotationAngle = new SliderSetting("Rotation angle", 90, 30, 180, 1, "degrees"));
        this.registerSetting(showMovement = new ButtonSetting("Show movement", true,
                "Show visual indicator of head rotation."));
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
            event.cancel();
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

        // Calculate target yaw (configurable angle left or right)
        float angle = (float) rotationAngle.getInput();
        targetYaw = goLeft ? originalYaw - angle : originalYaw + angle;
        targetYaw = normalizeYaw(targetYaw);

        // Cancel this attack, start the flick sequence
        event.cancel();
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

    @EventListener
    public void onRender3D(Render3DEvent event) {
        if (!showMovement.isToggled() || currentState == State.IDLE) return;
        if (mc.thePlayer == null) return;

        // Draw rotation arc indicator
        float partialTicks = event.getPartialTicks();
        double x = mc.thePlayer.lastTickPosX + (mc.thePlayer.posX - mc.thePlayer.lastTickPosX) * partialTicks;
        double y = mc.thePlayer.lastTickPosY + (mc.thePlayer.posY - mc.thePlayer.lastTickPosY) * partialTicks + 1.5;
        double z = mc.thePlayer.lastTickPosZ + (mc.thePlayer.posZ - mc.thePlayer.lastTickPosZ) * partialTicks;

        // Determine colors based on current state
        java.awt.Color color;
        float alpha;
        
        switch (currentState) {
            case ROTATING_AWAY:
                color = new java.awt.Color(255, 100, 100); // Red during rotation away
                alpha = 0.8f;
                break;
            case ROTATING_BACK:
                color = new java.awt.Color(100, 255, 100); // Green during rotation back
                alpha = 0.6f;
                break;
            case READY_TO_ATTACK:
                color = new java.awt.Color(100, 100, 255); // Blue when ready
                alpha = 0.4f;
                break;
            default:
                return;
        }

        // Draw arc from original to target yaw
        float startYaw = originalYaw;
        float endYaw = targetYaw;
        float arcRadius = 0.8f;
        
        // Normalize for proper arc drawing
        float diff = normalizeYaw(endYaw - startYaw);
        int segments = 20;
        
        org.lwjgl.opengl.GL11.glPushMatrix();
        org.lwjgl.opengl.GL11.glDisable(org.lwjgl.opengl.GL11.GL_TEXTURE_2D);
        org.lwjgl.opengl.GL11.glEnable(org.lwjgl.opengl.GL11.GL_BLEND);
        org.lwjgl.opengl.GL11.glBlendFunc(org.lwjgl.opengl.GL11.GL_SRC_ALPHA, org.lwjgl.opengl.GL11.GL_ONE_MINUS_SRC_ALPHA);
        org.lwjgl.opengl.GL11.glDisable(org.lwjgl.opengl.GL11.GL_DEPTH_TEST);
        org.lwjgl.opengl.GL11.glLineWidth(2.0f);
        
        org.lwjgl.opengl.GL11.glBegin(org.lwjgl.opengl.GL11.GL_LINE_STRIP);
        
        for (int i = 0; i <= segments; i++) {
            float progress = (float) i / segments;
            float angle = normalizeYaw(startYaw + diff * progress);
            
            // Convert to radians (Minecraft yaw: 0 = south, 90 = west)
            double rad = Math.toRadians(angle);
            
            double px = x - Math.sin(rad) * arcRadius;
            double pz = z + Math.cos(rad) * arcRadius;
            
            // Fade alpha along the arc
            int segAlpha = (int)(alpha * 255 * (1.0f - Math.abs(progress - 0.5f) * 2));
            
            org.lwjgl.opengl.GL11.glColor4f(color.getRed() / 255f, color.getGreen() / 255f, color.getBlue() / 255f, segAlpha / 255f);
            org.lwjgl.opengl.GL11.glVertex3d(px, y, pz);
        }
        
        org.lwjgl.opengl.GL11.glEnd();
        org.lwjgl.opengl.GL11.glEnable(org.lwjgl.opengl.GL11.GL_DEPTH_TEST);
        org.lwjgl.opengl.GL11.glDisable(org.lwjgl.opengl.GL11.GL_BLEND);
        org.lwjgl.opengl.GL11.glEnable(org.lwjgl.opengl.GL11.GL_TEXTURE_2D);
        org.lwjgl.opengl.GL11.glPopMatrix();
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
