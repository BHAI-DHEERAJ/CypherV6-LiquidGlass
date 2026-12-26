package keystrokesmod.module.impl.world.scaffoldpro.modes;

import keystrokesmod.event.player.MoveInputEvent;
import keystrokesmod.module.impl.world.scaffoldpro.BridgeMode;

/**
 * Witchly-style advanced bridging combining a sharper angled yaw snap,
 * rapid 2-tick alternating strafe pulses, and aggressive placement timing.
 */
public final class WitchlyBridgeMode extends BridgeMode {
    private boolean pulse = false;

    public WitchlyBridgeMode() {
        super("WitchlyBridge", "High-cadence angled snap bridging technique.");
    }

    @Override
    public void onMoveInput(MoveInputEvent event, boolean sprintEnabled, boolean sneakEnabled, boolean eagleEnabled) {
        event.setSneak(false);
        if (tickCounter % 2 == 0) {
            pulse = !pulse;
        }
        if (event.getForward() != 0 || event.getStrafe() != 0) {
            event.setStrafe(pulse ? 0.85F : -0.85F);
        }
    }

    @Override
    public float getYawOffset() {
        return pulse ? 34.0F : -34.0F;
    }

    @Override
    public float getPitchHint() {
        return 78.8F;
    }

    @Override
    public boolean preferDiagonal() {
        return true;
    }

    @Override
    public boolean allowSprint(boolean userSprintSetting) {
        return false;
    }

    @Override
    public double getDelayMultiplier() {
        return 0.50;
    }
}
