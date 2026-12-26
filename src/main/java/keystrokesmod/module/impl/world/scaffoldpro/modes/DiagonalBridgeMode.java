package keystrokesmod.module.impl.world.scaffoldpro.modes;

import keystrokesmod.event.player.MoveInputEvent;
import keystrokesmod.module.impl.world.scaffoldpro.BridgeMode;

/**
 * Diagonal bridging mode that prioritizes dual-axis horizontal block faces
 * and snaps yaw alignment along the nearest 45-degree diagonal.
 */
public final class DiagonalBridgeMode extends BridgeMode {
    public DiagonalBridgeMode() {
        super("DiagonalBridge", "45-degree diagonal placement with horizontal face priority.");
    }

    @Override
    public void onMoveInput(MoveInputEvent event, boolean sprintEnabled, boolean sneakEnabled, boolean eagleEnabled) {
        if (sneakEnabled) {
            event.setSneak(true);
        } else if (eagleEnabled && mc.thePlayer.onGround && isOverAir()) {
            event.setSneak(true);
        }
    }

    @Override
    public float getYawOffset() {
        if (mc.thePlayer == null) return 45.0F;
        float yaw = mc.thePlayer.rotationYaw % 90.0F;
        if (yaw < 0) yaw += 90.0F;
        return 45.0F - yaw;
    }

    @Override
    public float getPitchHint() {
        return 77.5F;
    }

    @Override
    public boolean preferDiagonal() {
        return true;
    }

    @Override
    public double getDelayMultiplier() {
        return 0.80;
    }
}
