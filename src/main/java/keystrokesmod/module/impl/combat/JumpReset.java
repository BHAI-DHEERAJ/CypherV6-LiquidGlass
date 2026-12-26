package keystrokesmod.module.impl.combat;

import keystrokesmod.event.player.PreUpdateEvent;
import keystrokesmod.event.render.Render2DEvent;
import keystrokesmod.event.world.WorldChangeEvent;
import keystrokesmod.eventbus.annotations.EventListener;
import keystrokesmod.module.Module;
import keystrokesmod.module.setting.impl.ButtonSetting;
import keystrokesmod.module.setting.impl.ModeSetting;
import keystrokesmod.module.setting.impl.SliderSetting;
import keystrokesmod.utility.Utils;
import keystrokesmod.utility.WorldEnv;
import keystrokesmod.utility.font.FontManager;
import keystrokesmod.utility.render.AnimationEngine;
import keystrokesmod.utility.render.Glass;
import net.minecraft.client.gui.ScaledResolution;

/**
 * Local-world jump-reset timing module for single-player combat testing.
 * Strictly disabled on remote multiplayer servers.
 */
public class JumpReset extends Module {
    private final ModeSetting mode;
    private final SliderSetting timing;
    private final SliderSetting minDamage;
    private final ButtonSetting visualIndicator;
    private final ButtonSetting debugInfo;

    private int lastHurtTime = 0;
    private long scheduledJumpAt = 0L;
    private long lastActiveMs = 0L;
    private float lastHealth = 20f;
    private float indicatorAlpha = 0f;

    public JumpReset() {
        super("JumpReset", category.combat, "Single-player jump-reset knockback tester.");
        this.registerSetting(mode = new ModeSetting("Mode", new String[]{"Instant", "Delayed", "Smart"}, 2));
        this.registerSetting(timing = new SliderSetting("Timing", 0, 0, 200, 5, "ms"));
        this.registerSetting(minDamage = new SliderSetting("Minimum Damage", 0.5, 0.0, 10.0, 0.5));
        this.registerSetting(visualIndicator = new ButtonSetting("Visual Indicator", true));
        this.registerSetting(debugInfo = new ButtonSetting("Debug Information", false));
    }

    @Override
    public void onEnable() {
        if (!WorldEnv.isSinglePlayerWorld()) {
            Utils.sendMessage("&cJumpReset is restricted to integrated single-player worlds.");
            this.disable();
            return;
        }
        lastHealth = mc.thePlayer != null ? mc.thePlayer.getHealth() : 20f;
    }

    @EventListener
    public void onWorldChange(WorldChangeEvent event) {
        scheduledJumpAt = 0L;
        lastHurtTime = 0;
        if (!WorldEnv.isSinglePlayerWorld() && this.isEnabled()) {
            this.disable();
        }
    }

    @EventListener
    public void onPreUpdate(PreUpdateEvent event) {
        if (!WorldEnv.isSinglePlayerWorld()) {
            this.disable();
            return;
        }

        final float currentHealth = mc.thePlayer.getHealth();
        final float dmgTaken = Math.max(0f, lastHealth - currentHealth);
        lastHealth = currentHealth;

        final int hurtTime = mc.thePlayer.hurtTime;
        final boolean freshHit = hurtTime > lastHurtTime && hurtTime >= 9;
        lastHurtTime = hurtTime;

        if (freshHit && mc.thePlayer.onGround && dmgTaken >= minDamage.getInput()) {
            long delay = mode.getInput() == 0 ? 0L : (long) timing.getInput();
            if (mode.getInput() == 2 && !mc.thePlayer.isSprinting()) {
                return;
            }
            scheduledJumpAt = System.currentTimeMillis() + delay;
            if (debugInfo.isToggled()) {
                Utils.sendMessage(String.format("&7[JumpReset] dmg=%.1f delay=%dms ground=true", dmgTaken, delay));
            }
        }

        if (scheduledJumpAt > 0L && System.currentTimeMillis() >= scheduledJumpAt) {
            scheduledJumpAt = 0L;
            if (mc.thePlayer.onGround && mc.currentScreen == null) {
                mc.thePlayer.jump();
                lastActiveMs = System.currentTimeMillis();
            }
        }
    }

    @EventListener
    public void onRender2D(Render2DEvent event) {
        if (!WorldEnv.isSinglePlayerWorld() || !visualIndicator.isToggled()) return;
        boolean active = (System.currentTimeMillis() - lastActiveMs) < 350L;
        indicatorAlpha = AnimationEngine.damp(indicatorAlpha, active ? 1f : 0f, 12f);
        if (indicatorAlpha <= 0.02f) return;

        ScaledResolution sr = new ScaledResolution(mc);
        String text = "JUMP RESET";
        float w = (float) FontManager.productSans16.width(text) + 16f;
        float h = 16f;
        float x = (sr.getScaledWidth() - w) * 0.5f;
        float y = sr.getScaledHeight() * 0.67f;
        Glass.card(x, y, w, h, h * 0.5f, true);
        FontManager.productSans16.drawCenteredString(text, x + w * 0.5f, y + 4.5f,
                Glass.withAlpha(Glass.TEXT, Math.round(255 * indicatorAlpha)).getRGB());
    }
}
