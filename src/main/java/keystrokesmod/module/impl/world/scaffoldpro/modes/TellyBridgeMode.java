package keystrokesmod.module.impl.world.scaffoldpro.modes;

import keystrokesmod.event.player.MoveInputEvent;
import keystrokesmod.event.player.PreMotionEvent;
import keystrokesmod.module.impl.world.scaffoldpro.BridgeMode;
import keystrokesmod.utility.MoveUtil;

/**
 * Jump-based Telly bridging: sprint-jumps off the block edge while looking
 * forward, then rotates and places blocks mid-air during the descent window.
 */
public final class TellyBridgeMode extends BridgeMode {
    private int offGroundTicks = 0;

    public TellyBridgeMode() {
        super("TellyBridge", "Sprint-jump Telly bridging with mid-air placement window.");
    }

    @Override
    public void onEnable() {
        super.onEnable();
        offGroundTicks = 0;
    }

    @Override
    public void onPreMotion(PreMotionEvent event) {
        if (mc.thePlayer.onGround) {
            offGroundTicks = 0;
        } else {
            offGroundTicks++;
        }
    }

    @Override
    public void onMoveInput(MoveInputEvent event, boolean sprintEnabled, boolean sneakEnabled, boolean eagleEnabled) {
        event.setSneak(false);
        if (mc.thePlayer.onGround && MoveUtil.isMoving()) {
            event.setJump(true);
        }
    }

    @Override
    public boolean canPlaceNow() {
        // Place only once airborne past initial takeoff tick so the sprint jump keeps full momentum
        return !mc.thePlayer.onGround && offGroundTicks >= 2;
    }

    @Override
    public boolean allowSprint(boolean userSprintSetting) {
        return userSprintSetting;
    }

    @Override
    public float getPitchHint() {
        return canPlaceNow() ? 83.0F : 40.0F;
    }

    @Override
    public double getDelayMultiplier() {
        return 0.55;
    }
}
