package keystrokesmod.module.impl.combat;

import keystrokesmod.event.network.AttackEntityEvent;
import keystrokesmod.event.player.PreUpdateEvent;
import keystrokesmod.event.render.Render2DEvent;
import keystrokesmod.event.world.WorldChangeEvent;
import keystrokesmod.eventbus.annotations.EventListener;
import keystrokesmod.module.Module;
import keystrokesmod.module.setting.impl.ButtonSetting;
import keystrokesmod.module.setting.impl.SliderSetting;
import keystrokesmod.utility.Utils;
import keystrokesmod.utility.WorldEnv;
import keystrokesmod.utility.font.FontManager;
import keystrokesmod.utility.render.AnimationEngine;
import keystrokesmod.utility.render.Glass;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.item.ItemSword;

/**
 * Local-world automatic sword block-hit timing module.
 * Strictly restricted to integrated single-player worlds.
 */
public class BlockHit extends Module {
    private final SliderSetting blockTiming;
    private final SliderSetting blockDuration;
    private final ButtonSetting visualIndicator;
    private final ButtonSetting animation;

    private long pendingBlockAt = 0L;
    private long releaseBlockAt = 0L;
    private boolean blockingByModule = false;
    private float indicatorAlpha = 0f;

    public BlockHit() {
        super("BlockHit", category.combat, "Single-player automatic sword block-hit helper.");
        this.registerSetting(blockTiming = new SliderSetting("Block Timing", 20, 0, 200, 5, "ms"));
        this.registerSetting(blockDuration = new SliderSetting("Block Duration", 120, 40, 400, 10, "ms"));
        this.registerSetting(visualIndicator = new ButtonSetting("Visual Indicator", true));
        this.registerSetting(animation = new ButtonSetting("Animation", true));
    }

    @Override
    public void onEnable() {
        if (!WorldEnv.isSinglePlayerWorld()) {
            Utils.sendMessage("&cBlockHit is restricted to integrated single-player worlds.");
            this.disable();
        }
    }

    @Override
    public void onDisable() {
        releaseBlock();
        pendingBlockAt = 0L;
    }

    @EventListener
    public void onWorldChange(WorldChangeEvent event) {
        releaseBlock();
        if (!WorldEnv.isSinglePlayerWorld() && this.isEnabled()) {
            this.disable();
        }
    }

    @EventListener
    public void onAttack(AttackEntityEvent event) {
        if (!WorldEnv.isSinglePlayerWorld() || mc.currentScreen != null) return;
        if (!holdingSword()) return;
        long now = System.currentTimeMillis();
        pendingBlockAt = now + (long) blockTiming.getInput();
    }

    @EventListener
    public void onPreUpdate(PreUpdateEvent event) {
        if (!WorldEnv.isSinglePlayerWorld()) {
            this.disable();
            return;
        }
        long now = System.currentTimeMillis();
        if (pendingBlockAt > 0L && now >= pendingBlockAt) {
            pendingBlockAt = 0L;
            if (holdingSword() && mc.currentScreen == null && !blockingByModule) {
                int key = mc.gameSettings.keyBindUseItem.getKeyCode();
                KeyBinding.setKeyBindState(key, true);
                blockingByModule = true;
                releaseBlockAt = now + (long) blockDuration.getInput();
            }
        }
        if (blockingByModule && (now >= releaseBlockAt || !holdingSword() || mc.currentScreen != null)) {
            releaseBlock();
        }
    }

    @EventListener
    public void onRender2D(Render2DEvent event) {
        if (!WorldEnv.isSinglePlayerWorld() || !visualIndicator.isToggled()) return;
        float target = blockingByModule ? 1f : 0f;
        indicatorAlpha = animation.isToggled() ? AnimationEngine.damp(indicatorAlpha, target, 12f) : target;
        if (indicatorAlpha <= 0.02f) return;

        ScaledResolution sr = new ScaledResolution(mc);
        String text = "BLOCKING";
        float w = (float) FontManager.productSans16.width(text) + 16f;
        float h = 16f;
        float x = (sr.getScaledWidth() - w) * 0.5f;
        float y = sr.getScaledHeight() * 0.62f;
        Glass.card(x, y, w, h, h * 0.5f, true);
        FontManager.productSans16.drawCenteredString(text, x + w * 0.5f, y + 4.5f,
                Glass.withAlpha(Glass.TEXT, Math.round(255 * indicatorAlpha)).getRGB());
    }

    private boolean holdingSword() {
        return mc.thePlayer != null
                && mc.thePlayer.getHeldItem() != null
                && mc.thePlayer.getHeldItem().getItem() instanceof ItemSword;
    }

    private void releaseBlock() {
        if (blockingByModule) {
            int key = mc.gameSettings.keyBindUseItem.getKeyCode();
            KeyBinding.setKeyBindState(key, false);
            blockingByModule = false;
        }
    }
}
