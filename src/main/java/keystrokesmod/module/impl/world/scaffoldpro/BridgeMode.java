package keystrokesmod.module.impl.world.scaffoldpro;

import keystrokesmod.event.player.MoveInputEvent;
import keystrokesmod.event.player.PreMotionEvent;
import net.minecraft.client.Minecraft;
import net.minecraft.util.BlockPos;

/**
 * Base class for all ScaffoldPro bridging techniques. Each concrete mode
 * implements its own movement input handling, sprint/sneak rules, yaw/pitch
 * offsets, and placement gating.
 */
public abstract class BridgeMode {
    protected static final Minecraft mc = Minecraft.getMinecraft();

    private final String name;
    private final String description;
    protected int tickCounter = 0;

    protected BridgeMode(String name, String description) {
        this.name = name;
        this.description = description;
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    public void onEnable() {
        tickCounter = 0;
    }

    public void onDisable() {
        tickCounter = 0;
    }

    public void onTick() {
        tickCounter++;
    }

    /**
     * Adjust player movement inputs (strafe oscillation, edge sneaking, telly jumping, etc.).
     */
    public void onMoveInput(MoveInputEvent event, boolean sprintEnabled, boolean sneakEnabled, boolean eagleEnabled) {
    }

    public void onPreMotion(PreMotionEvent event) {
    }

    /**
     * Optional yaw offset (degrees) added to the base placement yaw.
     */
    public float getYawOffset() {
        return 0.0F;
    }

    /**
     * Hint pitch used when no direct hit vector is available or during smooth transitions.
     */
    public float getPitchHint() {
        return 82.0F;
    }

    /**
     * Whether this mode allows sprinting right now.
     */
    public boolean allowSprint(boolean userSprintSetting) {
        return userSprintSetting;
    }

    /**
     * Whether this mode allows block placement on the current tick.
     */
    public boolean canPlaceNow() {
        return true;
    }

    /**
     * Whether this mode recommends diagonal face prioritization.
     */
    public boolean preferDiagonal() {
        return false;
    }

    /**
     * Delay multiplier applied on top of configured placement delays.
     */
    public double getDelayMultiplier() {
        return 1.0;
    }

    /**
     * Checks if the player is standing near the edge of a block with air directly below the offset.
     */
    protected boolean isNearBlockEdge(double margin) {
        if (mc.thePlayer == null || mc.theWorld == null) return false;
        double y = Math.floor(mc.thePlayer.posY - 0.1);
        double[] offsets = new double[]{-margin, margin};
        for (double ox : offsets) {
            for (double oz : offsets) {
                BlockPos pos = new BlockPos(
                        Math.floor(mc.thePlayer.posX + ox),
                        y,
                        Math.floor(mc.thePlayer.posZ + oz)
                );
                if (!mc.theWorld.isAirBlock(pos)) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * Checks if the block directly beneath the player is air.
     */
    protected boolean isOverAir() {
        if (mc.thePlayer == null || mc.theWorld == null) return false;
        BlockPos below = new BlockPos(
                Math.floor(mc.thePlayer.posX),
                Math.floor(mc.thePlayer.posY - 0.5),
                Math.floor(mc.thePlayer.posZ)
        );
        return mc.theWorld.isAirBlock(below);
    }
}
