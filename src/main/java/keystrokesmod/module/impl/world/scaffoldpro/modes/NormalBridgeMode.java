package keystrokesmod.module.impl.world.scaffoldpro.modes;

import keystrokesmod.event.player.MoveInputEvent;
import keystrokesmod.module.impl.world.scaffoldpro.BridgeMode;

/**
 * Standard backward bridging with optional user-configured sneak/eagle assist.
 */
public final class NormalBridgeMode extends BridgeMode {
    public NormalBridgeMode() {
        super("Normal", "Standard backward bridging.");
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
    public float getPitchHint() {
        return 81.5F;
    }
}
