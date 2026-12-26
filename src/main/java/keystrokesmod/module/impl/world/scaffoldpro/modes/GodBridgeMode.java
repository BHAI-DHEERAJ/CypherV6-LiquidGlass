package keystrokesmod.module.impl.world.scaffoldpro.modes;

import keystrokesmod.event.player.MoveInputEvent;
import keystrokesmod.module.impl.world.scaffoldpro.BridgeMode;
import keystrokesmod.utility.MoveUtil;

/**
 * GodBridge-style angled bridging with periodic jump-reset cycles
 * (commonly every 7-8 blocks) and micro-strafe alignment without sneaking.
 */
public final class GodBridgeMode extends BridgeMode {
    private static final int DEFAULT_JUMP_INTERVAL_TICKS = 16;
    private int sideSign = 1;

    public GodBridgeMode() {
        super("GodBridge", "Angled no-sneak bridging with rhythmic jump resets.");
    }

    @Override
    public void onEnable() {
        super.onEnable();
        sideSign = 1;
    }

    @Override
    public void onMoveInput(MoveInputEvent event, boolean sprintEnabled, boolean sneakEnabled, boolean eagleEnabled) {
        // Never hold sneak during GodBridge
        event.setSneak(false);

        if (tickCounter > 0 && tickCounter % DEFAULT_JUMP_INTERVAL_TICKS == 0) {
            if (mc.thePlayer.onGround && MoveUtil.isMoving()) {
                event.setJump(true);
                sideSign = -sideSign;
            }
        }

        // Subtle alignment strafe so player tracks the 45-degree edge cleanly
        if (event.getForward() < 0 || Math.abs(event.getStrafe()) < 0.01F) {
            event.setStrafe(sideSign * 0.25F);
        }
    }

    @Override
    public float getYawOffset() {
        return 45.0F * sideSign;
    }

    @Override
    public float getPitchHint() {
        return 76.2F;
    }

    @Override
    public boolean allowSprint(boolean userSprintSetting) {
        return false;
    }

    @Override
    public double getDelayMultiplier() {
        return 0.65;
    }
}
