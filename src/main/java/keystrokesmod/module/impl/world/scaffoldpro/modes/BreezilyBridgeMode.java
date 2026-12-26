package keystrokesmod.module.impl.world.scaffoldpro.modes;

import keystrokesmod.event.player.MoveInputEvent;
import keystrokesmod.module.impl.world.scaffoldpro.BridgeMode;

/**
 * Breezily-style bridging: alternates left/right strafing every few ticks
 * while moving backward without sneaking to stay centered on the bridge edge.
 */
public final class BreezilyBridgeMode extends BridgeMode {
    private static final int STRAFE_SWITCH_TICKS = 4;
    private boolean strafeRight = false;

    public BreezilyBridgeMode() {
        super("BreezilyBridge", "No-sneak side-to-side strafe bridging.");
    }

    @Override
    public void onEnable() {
        super.onEnable();
        strafeRight = false;
    }

    @Override
    public void onMoveInput(MoveInputEvent event, boolean sprintEnabled, boolean sneakEnabled, boolean eagleEnabled) {
        event.setSneak(false);
        if (tickCounter % STRAFE_SWITCH_TICKS == 0) {
            strafeRight = !strafeRight;
        }
        if (event.getForward() != 0 || event.getStrafe() != 0) {
            event.setStrafe(strafeRight ? 0.65F : -0.65F);
        }
    }

    @Override
    public float getYawOffset() {
        return strafeRight ? 12.0F : -12.0F;
    }

    @Override
    public float getPitchHint() {
        return 80.5F;
    }

    @Override
    public boolean allowSprint(boolean userSprintSetting) {
        return false;
    }

    @Override
    public double getDelayMultiplier() {
        return 0.72;
    }
}
