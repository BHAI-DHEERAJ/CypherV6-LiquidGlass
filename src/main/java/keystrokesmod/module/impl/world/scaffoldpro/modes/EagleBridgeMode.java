package keystrokesmod.module.impl.world.scaffoldpro.modes;

import keystrokesmod.event.player.MoveInputEvent;
import keystrokesmod.module.impl.world.scaffoldpro.BridgeMode;

/**
 * EagleBridge mode: proactively engages sneak when approaching block edges
 * with a configurable safety margin for consistent, fall-safe bridging.
 */
public final class EagleBridgeMode extends BridgeMode {
    private static final double DEFAULT_EDGE_MARGIN = 0.24;

    public EagleBridgeMode() {
        super("EagleBridge", "Sneak-assisted edge placement for reliable bridging.");
    }

    @Override
    public void onMoveInput(MoveInputEvent event, boolean sprintEnabled, boolean sneakEnabled, boolean eagleEnabled) {
        if (!mc.thePlayer.onGround) {
            event.setSneak(false);
            return;
        }
        if (isOverAir() || isNearBlockEdge(DEFAULT_EDGE_MARGIN)) {
            event.setSneak(true);
            event.setSneakSlowDown(0.3);
        } else {
            event.setSneak(sneakEnabled);
        }
    }

    @Override
    public float getPitchHint() {
        return 81.0F;
    }

    @Override
    public boolean allowSprint(boolean userSprintSetting) {
        return userSprintSetting && !isOverAir();
    }

    @Override
    public double getDelayMultiplier() {
        return 0.90;
    }
}
