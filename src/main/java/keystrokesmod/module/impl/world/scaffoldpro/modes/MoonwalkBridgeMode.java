package keystrokesmod.module.impl.world.scaffoldpro.modes;

import keystrokesmod.event.player.MoveInputEvent;
import keystrokesmod.module.impl.world.scaffoldpro.BridgeMode;

/**
 * Moonwalk-style bridging: angled backward movement paired with alternating
 * quick A/D micro-taps to maintain a flat no-sneak bridge line.
 */
public final class MoonwalkBridgeMode extends BridgeMode {
    private static final int TAP_CYCLE = 5;

    public MoonwalkBridgeMode() {
        super("Moonwalk", "Angled backward walk with timed micro-strafes.");
    }

    @Override
    public void onMoveInput(MoveInputEvent event, boolean sprintEnabled, boolean sneakEnabled, boolean eagleEnabled) {
        event.setSneak(false);
        int phase = tickCounter % TAP_CYCLE;
        if (event.getForward() != 0 || event.getStrafe() != 0) {
            if (phase == 0) {
                event.setStrafe(0.45F);
            } else if (phase == 2) {
                event.setStrafe(-0.45F);
            }
        }
    }

    @Override
    public float getYawOffset() {
        return 22.5F;
    }

    @Override
    public float getPitchHint() {
        return 80.0F;
    }

    @Override
    public boolean allowSprint(boolean userSprintSetting) {
        return false;
    }

    @Override
    public double getDelayMultiplier() {
        return 0.68;
    }
}
