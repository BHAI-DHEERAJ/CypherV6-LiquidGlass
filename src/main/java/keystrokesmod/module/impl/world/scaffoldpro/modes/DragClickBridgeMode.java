package keystrokesmod.module.impl.world.scaffoldpro.modes;

import keystrokesmod.event.player.MoveInputEvent;
import keystrokesmod.module.impl.world.scaffoldpro.BridgeMode;

/**
 * DragClickBridge: simulates high-CPS drag-click placement bursts with
 * rapid zero-sneak timing windows for edge-consistent bridging.
 */
public final class DragClickBridgeMode extends BridgeMode {
    private int burstWindowTicks = 0;

    public DragClickBridgeMode() {
        super("DragClickBridge", "Burst drag-click placement timing for fast edge bridging.");
    }

    @Override
    public void onEnable() {
        super.onEnable();
        burstWindowTicks = 0;
    }

    @Override
    public void onMoveInput(MoveInputEvent event, boolean sprintEnabled, boolean sneakEnabled, boolean eagleEnabled) {
        event.setSneak(false);
        if (mc.thePlayer.onGround && isOverAir()) {
            burstWindowTicks = 3;
        } else if (burstWindowTicks > 0) {
            burstWindowTicks--;
        }
    }

    @Override
    public boolean canPlaceNow() {
        return true;
    }

    @Override
    public float getPitchHint() {
        return 78.2F;
    }

    @Override
    public boolean allowSprint(boolean userSprintSetting) {
        return false;
    }

    @Override
    public double getDelayMultiplier() {
        // Compress delay heavily during the edge burst window
        return burstWindowTicks > 0 ? 0.25 : 0.60;
    }
}
