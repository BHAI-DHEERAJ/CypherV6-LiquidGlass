package keystrokesmod.module.impl.world.scaffoldpro.modes;

import keystrokesmod.event.player.MoveInputEvent;
import keystrokesmod.module.impl.world.scaffoldpro.BridgeMode;

/**
 * Fast & consistent SpeedBridge (Ninja-style): sneaks briefly only while
 * crossing over air near the block edge, then releases immediately on solid ground.
 */
public final class SpeedBridgeMode extends BridgeMode {
    private int sneakHoldTicks = 0;

    public SpeedBridgeMode() {
        super("SpeedBridge", "Fast edge-timed sneak/un-sneak bridging.");
    }

    @Override
    public void onEnable() {
        super.onEnable();
        sneakHoldTicks = 0;
    }

    @Override
    public void onMoveInput(MoveInputEvent event, boolean sprintEnabled, boolean sneakEnabled, boolean eagleEnabled) {
        if (mc.thePlayer.onGround && isOverAir()) {
            sneakHoldTicks = 2;
        } else if (sneakHoldTicks > 0) {
            sneakHoldTicks--;
        }

        if (sneakHoldTicks > 0) {
            event.setSneak(true);
            event.setSneakSlowDown(0.3);
        } else {
            event.setSneak(false);
        }
    }

    @Override
    public float getPitchHint() {
        return 80.5F;
    }

    @Override
    public double getDelayMultiplier() {
        return 0.78;
    }
}
