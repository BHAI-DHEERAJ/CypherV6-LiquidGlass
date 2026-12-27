package keystrokesmod.module.impl.world;

import keystrokesmod.event.player.PreUpdateEvent;
import keystrokesmod.eventbus.annotations.EventListener;
import keystrokesmod.module.Module;
import keystrokesmod.module.setting.impl.ButtonSetting;
import keystrokesmod.module.setting.impl.ModeSetting;
import keystrokesmod.module.setting.impl.SliderSetting;
import keystrokesmod.utility.Utils;
import net.minecraft.block.BlockAir;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.item.ItemBlock;
import net.minecraft.util.BlockPos;
import org.lwjgl.input.Keyboard;

public class Bridging extends Module {
    private final ModeSetting mode = new ModeSetting("Mode", new String[]{"Eagle", "Edge Sneak", "GodBridge Assist"}, 0);
    private final SliderSetting edgeDelay = new SliderSetting("Edge Delay", 0, 0, 200, 10, "ms");
    private final SliderSetting sneakTime = new SliderSetting("Sneak Time", 80, 0, 300, 10, "ms");
    private final ButtonSetting onlyBlocks = new ButtonSetting("Only Holding Blocks", true);
    private final ButtonSetting onlyBackward = new ButtonSetting("Only Backward", false);
    private final ButtonSetting noSprint = new ButtonSetting("Disable Sprint", false);
    private final ButtonSetting jumpAssist = new ButtonSetting("Jump Assist", false);

    private boolean sneaking;
    private long lastEdgeMs;
    private long sneakUntilMs;
    private boolean wasOverEdge;

    public Bridging() {
        super("Bridging", category.world, "Legit bridging assist (eagle/godbridge timing).");
        this.registerSetting(mode, edgeDelay, sneakTime, onlyBlocks, onlyBackward, noSprint, jumpAssist);
    }

    @Override
    public void onEnable() {
        reset();
    }

    @Override
    public void onDisable() {
        reset();
    }

    @Override
    public String getInfo() {
        return mode.getSelected();
    }

    @EventListener
    public void onPreUpdate(PreUpdateEvent event) {
        if (!Utils.nullCheck()) {
            reset();
            return;
        }

        if (onlyBlocks.isToggled() && !holdingBlock()) {
            releaseSneak();
            return;
        }
        if (onlyBackward.isToggled() && !mc.gameSettings.keyBindBack.isKeyDown()) {
            releaseSneak();
            return;
        }

        boolean overEdge = mc.thePlayer.onGround && isOverEdge();
        long now = System.currentTimeMillis();
        int m = (int) mode.getInput();

        if (noSprint.isToggled() && overEdge) {
            mc.thePlayer.setSprinting(false);
            KeyBinding.setKeyBindState(mc.gameSettings.keyBindSprint.getKeyCode(), false);
        }

        if (m == 0) { // Eagle
            if (overEdge) {
                if (!wasOverEdge) lastEdgeMs = now;
                if (now - lastEdgeMs >= (long) edgeDelay.getInput()) {
                    forceSneak(true);
                    sneakUntilMs = now + (long) sneakTime.getInput();
                }
            } else {
                if (sneaking && now < sneakUntilMs) {
                    forceSneak(true);
                } else {
                    releaseSneak();
                }
            }
        } else if (m == 1) { // Edge Sneak
            if (overEdge) {
                forceSneak(true);
                sneakUntilMs = now + (long) sneakTime.getInput();
            } else if (sneaking && now < sneakUntilMs) {
                forceSneak(true);
            } else {
                releaseSneak();
            }
        } else { // GodBridge Assist
            if (overEdge) {
                forceSneak(true);
                sneakUntilMs = now + (long) sneakTime.getInput();
                if (jumpAssist.isToggled() && mc.gameSettings.keyBindBack.isKeyDown() && mc.thePlayer.onGround) {
                    // Timing assist: small jump when moving off edge while holding back (godbridge rhythm helper)
                    mc.thePlayer.jump();
                }
            } else {
                if (sneaking && now < sneakUntilMs) {
                    forceSneak(true);
                } else {
                    releaseSneak();
                }
            }
        }

        wasOverEdge = overEdge;
    }

    private boolean holdingBlock() {
        return mc.thePlayer.getHeldItem() != null && mc.thePlayer.getHeldItem().getItem() instanceof ItemBlock;
    }

    private boolean isOverEdge() {
        double x = mc.thePlayer.posX;
        double y = mc.thePlayer.posY - 1.0;
        double z = mc.thePlayer.posZ;
        // Check a small radius around feet; edge = air under any nearby foot position.
        for (double dx = -0.3; dx <= 0.3; dx += 0.3) {
            for (double dz = -0.3; dz <= 0.3; dz += 0.3) {
                BlockPos pos = new BlockPos(x + dx, y, z + dz);
                if (mc.theWorld.getBlockState(pos).getBlock() instanceof BlockAir) {
                    return true;
                }
            }
        }
        return false;
    }

    private void forceSneak(boolean down) {
        sneaking = down;
        KeyBinding.setKeyBindState(mc.gameSettings.keyBindSneak.getKeyCode(), down);
    }

    private void releaseSneak() {
        if (!sneaking) return;
        sneaking = false;
        int key = mc.gameSettings.keyBindSneak.getKeyCode();
        KeyBinding.setKeyBindState(key, Keyboard.isKeyDown(key));
    }

    private void reset() {
        if (sneaking && mc.gameSettings != null) {
            int key = mc.gameSettings.keyBindSneak.getKeyCode();
            KeyBinding.setKeyBindState(key, Keyboard.isKeyDown(key));
        }
        sneaking = false;
        wasOverEdge = false;
        lastEdgeMs = 0;
        sneakUntilMs = 0;
    }
}
