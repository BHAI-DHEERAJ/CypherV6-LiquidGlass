package keystrokesmod.module.impl.world.scaffoldpro;

import keystrokesmod.event.player.RotationEvent;
import keystrokesmod.module.impl.other.RotationHandler;
import keystrokesmod.utility.RotationUtils;
import keystrokesmod.utility.aim.AimSimulator;
import net.minecraft.client.Minecraft;
import net.minecraft.util.MathHelper;
import net.minecraft.util.Vec3;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Rotation controller supporting Silent, Visible, Smooth, Instant, Downward,
 * Custom yaw/pitch, GCD sensitivity correction, rotation speed limits, and
 * Free Look separation between camera and placement rotations.
 */
public final class RotationController {
    private static final Minecraft mc = Minecraft.getMinecraft();

    public enum Mode {
        SILENT("Silent"),
        VISIBLE("Visible"),
        SMOOTH("Smooth"),
        INSTANT("Instant"),
        DOWNWARD("Downward"),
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

    private float serverYaw;
    private float serverPitch;
    private float prevServerYaw;
    private float prevServerPitch;
    private boolean initialized = false;

    public void reset() {
        if (mc.thePlayer != null) {
            serverYaw = mc.thePlayer.rotationYaw;
            serverPitch = mc.thePlayer.rotationPitch;
            prevServerYaw = serverYaw;
            prevServerPitch = serverPitch;
        }
        initialized = false;
    }

    public float getServerYaw() {
        return serverYaw;
    }

    public float getServerPitch() {
        return serverPitch;
    }

    public float getPrevServerYaw() {
        return prevServerYaw;
    }

    public float getPrevServerPitch() {
        return prevServerPitch;
    }

    /**
     * Computes raw yaw/pitch aiming at the given target hit vector.
     */
    public float[] calculateLookAngles(@NotNull Vec3 hitVec) {
        Vec3 eyes = mc.thePlayer.getPositionEyes(1.0F);
        double dx = hitVec.xCoord - eyes.xCoord;
        double dy = hitVec.yCoord - eyes.yCoord;
        double dz = hitVec.zCoord - eyes.zCoord;
        double distXZ = Math.sqrt(dx * dx + dz * dz);

        float yaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0D);
        float pitch = (float) (-Math.toDegrees(Math.atan2(dy, distXZ)));
        return new float[]{MathHelper.wrapAngleTo180_float(yaw), RotationUtils.clampTo90(pitch)};
    }

    /**
     * Applies the chosen rotation mode, speed limits, GCD correction, and
     * Free Look separation to the RotationEvent.
     */
    public void apply(@NotNull RotationEvent event,
                      @NotNull Mode mode,
                      @Nullable PlacementTarget target,
                      float bridgeYawOffset,
                      float bridgePitchHint,
                      boolean serverSideScaffold,
                      boolean freeLookActive,
                      float rotationSpeed,
                      float customYawOffset,
                      float customPitch,
                      boolean applyGcdCorrection,
                      RotationHandler.MoveFix moveFix) {
        if (mc.thePlayer == null) return;

        if (!initialized) {
            serverYaw = mc.thePlayer.rotationYaw;
            serverPitch = mc.thePlayer.rotationPitch;
            prevServerYaw = serverYaw;
            prevServerPitch = serverPitch;
            initialized = true;
        }

        prevServerYaw = serverYaw;
        prevServerPitch = serverPitch;

        float targetYaw = mc.thePlayer.rotationYaw + 180.0F + bridgeYawOffset;
        float targetPitch = bridgePitchHint;

        if (target != null && mode != Mode.DOWNWARD && mode != Mode.CUSTOM) {
            float[] calc = calculateLookAngles(target.getHitVec());
            targetYaw = calc[0] + bridgeYawOffset * 0.25F;
            targetPitch = calc[1];
        }

        switch (mode) {
            case DOWNWARD:
                targetYaw = MathHelper.wrapAngleTo180_float(mc.thePlayer.rotationYaw + 180.0F + bridgeYawOffset);
                targetPitch = 82.0F;
                break;
            case CUSTOM:
                targetYaw = MathHelper.wrapAngleTo180_float(mc.thePlayer.rotationYaw + customYawOffset + bridgeYawOffset);
                targetPitch = RotationUtils.clampTo90(customPitch);
                break;
            case INSTANT:
                // Jump straight to target angles
                break;
            case SMOOTH:
            case SILENT:
            case VISIBLE:
            default:
                targetYaw = MathHelper.wrapAngleTo180_float(targetYaw);
                targetPitch = RotationUtils.clampTo90(targetPitch);
                break;
        }

        float nextYaw;
        float nextPitch;
        if (mode == Mode.INSTANT) {
            nextYaw = targetYaw;
            nextPitch = targetPitch;
        } else {
            float maxStep = Math.max(1.0F, Math.min(180.0F, rotationSpeed));
            nextYaw = AimSimulator.rotMove(targetYaw, serverYaw, maxStep);
            nextPitch = AimSimulator.rotMove(targetPitch, serverPitch, maxStep * 0.85F);
        }

        if (applyGcdCorrection) {
            float[] fixed = applyGcd(serverYaw, serverPitch, nextYaw, nextPitch);
            nextYaw = fixed[0];
            nextPitch = fixed[1];
        }

        nextYaw = MathHelper.wrapAngleTo180_float(nextYaw);
        nextPitch = RotationUtils.clampTo90(nextPitch);

        serverYaw = nextYaw;
        serverPitch = nextPitch;

        // Visible mode turns the local player camera directly unless Free Look is active
        boolean visible = (mode == Mode.VISIBLE) && !freeLookActive && serverSideScaffold;
        if (visible) {
            mc.thePlayer.rotationYaw = nextYaw;
            mc.thePlayer.rotationPitch = nextPitch;
        }

        // Always send placement rotation via RotationEvent so client-side Free Look
        // keeps the player's camera completely decoupled from block-placement angles.
        event.setYaw(nextYaw);
        event.setPitch(nextPitch);
        event.setMoveFix(freeLookActive ? RotationHandler.MoveFix.Silent : moveFix);
    }

    /**
     * Snaps rotation deltas to Minecraft's mouse sensitivity GCD step so rotations
     * match real hardware mouse input.
     */
    private float[] applyGcd(float prevYaw, float prevPitch, float yaw, float pitch) {
        double f = mc.gameSettings.mouseSensitivity * 0.6F + 0.2F;
        double gcd = f * f * f * 8.0D * 0.15D;
        if (gcd <= 1e-5) {
            return new float[]{yaw, pitch};
        }

        float dyaw = MathHelper.wrapAngleTo180_float(yaw - prevYaw);
        float dpitch = pitch - prevPitch;

        dyaw = (float) (Math.round(dyaw / gcd) * gcd);
        dpitch = (float) (Math.round(dpitch / gcd) * gcd);

        return new float[]{prevYaw + dyaw, RotationUtils.clampTo90(prevPitch + dpitch)};
    }
}
