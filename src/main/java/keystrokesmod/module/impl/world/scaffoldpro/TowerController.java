package keystrokesmod.module.impl.world.scaffoldpro;

import keystrokesmod.event.player.PreMotionEvent;
import keystrokesmod.utility.MoveUtil;
import keystrokesmod.utility.Utils;
import net.minecraft.client.Minecraft;

/**
 * Modular Tower controller implementing Vanilla, Watchdog, Motion, Jump,
 * and Custom tower modes with configurable speed, jump timing, and horizontal motion.
 */
public final class TowerController {
    private static final Minecraft mc = Minecraft.getMinecraft();

    public enum Mode {
        VANILLA("Vanilla"),
        WATCHDOG("Watchdog"),
        MOTION("Motion"),
        JUMP("Jump"),
        CUSTOM("Custom");

        public final String label;

        Mode(String label) {
            this.label = label;
        }

        public static String[] labels() {
            Mode[] values = values();
            String[] out = new String[values.length];
            for (int i = 0; i < values.length; i++) {
                out[i] = values[i].label;
            }
            return out;
        }
    }

    private int airTicks = 0;
    private int groundTicks = 0;

    public void reset() {
        airTicks = 0;
        groundTicks = 0;
    }

    public boolean isTowering() {
        return Utils.nullCheck() && mc.gameSettings.keyBindJump.isKeyDown();
    }

    public void onPreMotion(PreMotionEvent event,
                            Mode mode,
                            double towerSpeed,
                            int jumpTimingTicks,
                            double horizontalMotion,
                            boolean hasBlocks) {
        if (!Utils.nullCheck() || !hasBlocks || !isTowering()) {
            reset();
            return;
        }

        if (mc.thePlayer.onGround) {
            groundTicks++;
            airTicks = 0;
        } else {
            airTicks++;
            groundTicks = 0;
        }

        // Apply configured horizontal motion damping while towering
        if (horizontalMotion < 0.999) {
            mc.thePlayer.motionX *= horizontalMotion;
            mc.thePlayer.motionZ *= horizontalMotion;
        }

        switch (mode) {
            case VANILLA:
                mc.thePlayer.motionY = 0.42 * towerSpeed;
                break;

            case WATCHDOG:
                // Controlled stepped vertical velocity matching Watchdog tick intervals
                if (mc.thePlayer.onGround && groundTicks >= Math.max(1, jumpTimingTicks)) {
                    mc.thePlayer.motionY = 0.41999998688697815;
                } else if (airTicks == 1) {
                    mc.thePlayer.motionY = 0.33;
                } else if (airTicks == 2) {
                    mc.thePlayer.motionY = 1.0 - mc.thePlayer.posY % 1.0;
                    if (mc.thePlayer.motionY < 0.0) {
                        mc.thePlayer.motionY = 0.0;
                    }
                } else if (airTicks >= 3) {
                    mc.thePlayer.motionY = -0.0784000015258789;
                }
                break;

            case MOTION:
                double yMod = mc.thePlayer.posY % 1.0;
                if (mc.thePlayer.onGround || yMod < 0.05) {
                    mc.thePlayer.motionY = 0.42 * Math.min(1.5, towerSpeed);
                } else if (airTicks == 2) {
                    mc.thePlayer.motionY = Math.max(0.0, 0.75 - yMod) * 0.55;
                }
                break;

            case JUMP:
                if (mc.thePlayer.onGround && groundTicks >= Math.max(1, jumpTimingTicks)) {
                    MoveUtil.jump();
                }
                break;

            case CUSTOM:
                if (mc.thePlayer.onGround) {
                    if (groundTicks >= Math.max(1, jumpTimingTicks)) {
                        mc.thePlayer.motionY = 0.42 * towerSpeed;
                    }
                } else if (airTicks == 1) {
                    mc.thePlayer.motionY = 0.34 * towerSpeed;
                } else if (airTicks == 2 && towerSpeed > 1.0) {
                    mc.thePlayer.motionY *= 0.85;
                }
                break;
        }
    }
}
