package keystrokesmod.module.impl.combat;

import keystrokesmod.event.player.PreAttackEvent;
import keystrokesmod.event.player.PreUpdateEvent;
import keystrokesmod.eventbus.annotations.EventListener;
import keystrokesmod.module.Module;
import keystrokesmod.module.impl.other.RotationHandler;
import keystrokesmod.utility.Utils;
import net.minecraft.entity.EntityLivingBase;

/**
 * Flicks player rotation away on hit, then restores it.
 * Similar to HeadRot but happens during the attack sequence.
 * State machine: IDLE → FLICKING_AWAY → RESTORING → IDLE
 */
public class HitFlick extends Module {
    private final keystrokesmod.module.setting.impl.ModeSetting direction;
    private final keystrokesmod.module.setting.impl.SliderSetting customAngle;
    private final keystrokesmod.module.setting.impl.SliderSetting cooldown;
    private final keystrokesmod.module.setting.impl.ButtonSetting blink;

    private long sinceLastFlick;
    private float originalYaw;
    private float flickYaw;
    private FlickState state = FlickState.IDLE;

    private enum FlickState {
        IDLE, FLICKING_AWAY, RESTORING
    }

    public HitFlick() {
        super("HitFlick", category.combat, "Flick rotation away on hit then restore.");
        this.registerSetting(direction = new keystrokesmod.module.setting.impl.ModeSetting("Direction", new String[]{"Left", "Right", "Back", "Custom"}, 0));
        this.registerSetting(customAngle = new keystrokesmod.module.setting.impl.SliderSetting("Custom angle", 90, 1, 180, 1, "degrees"));
        this.registerSetting(cooldown = new keystrokesmod.module.setting.impl.SliderSetting("Cooldown", 1, 1, 40, 1, "ticks"));
        this.registerSetting(blink = new keystrokesmod.module.setting.impl.ButtonSetting("Blink", false, "Pause outgoing packets during flick"));
    }

    @Override
    public void onEnable() {
        sinceLastFlick = 0;
        state = FlickState.IDLE;
    }

    @Override
    public void onDisable() {
        state = FlickState.IDLE;
        sinceLastFlick = 0;
    }

    @EventListener(priority = 50)
    public void onPreAttack(PreAttackEvent event) {
        if (!Utils.nullCheck()) return;
        if (!(event.getEntity() instanceof EntityLivingBase)) return;
        if (state != FlickState.IDLE) return;
        if (sinceLastFlick < (int) cooldown.getInput()) return;

        // Save original rotation and calculate flick target
        originalYaw = mc.thePlayer.rotationYaw;
        flickYaw = normalizeYaw(originalYaw + getFlickAngle());

        // Start the flick sequence
        state = FlickState.FLICKING_AWAY;
    }

    @EventListener
    public void onPreUpdate(PreUpdateEvent event) {
        if (!Utils.nullCheck()) return;

        if (state == FlickState.IDLE) {
            sinceLastFlick++;
            return;
        }

        if (state == FlickState.FLICKING_AWAY) {
            // Apply the flick rotation
            mc.thePlayer.rotationYaw = flickYaw;
            RotationHandler.setRotationYaw(flickYaw);
            
            // Transition to restoring on next tick
            state = FlickState.RESTORING;
        } else if (state == FlickState.RESTORING) {
            // Restore original rotation
            mc.thePlayer.rotationYaw = originalYaw;
            RotationHandler.setRotationYaw(originalYaw);
            
            // Done, reset state
            state = FlickState.IDLE;
            sinceLastFlick = 0;
        }
    }

    private float getFlickAngle() {
        switch ((int) direction.getInput()) {
            case 0: return -90f;  // Left
            case 1: return 90f;   // Right
            case 2: return 180f;  // Back
            case 3: return (float) customAngle.getInput(); // Custom
            default: return 90f;
        }
    }

    private float normalizeYaw(float yaw) {
        yaw = yaw % 360.0f;
        if (yaw >= 180.0f) yaw -= 360.0f;
        if (yaw < -180.0f) yaw += 360.0f;
        return yaw;
    }
}
