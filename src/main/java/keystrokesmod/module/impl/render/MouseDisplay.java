package keystrokesmod.module.impl.render;

import keystrokesmod.event.render.Render2DEvent;
import keystrokesmod.eventbus.annotations.EventListener;
import keystrokesmod.module.Module;
import keystrokesmod.module.setting.impl.ButtonSetting;
import keystrokesmod.module.setting.impl.ColorSetting;
import keystrokesmod.module.setting.impl.SliderSetting;
import keystrokesmod.utility.Utils;
import keystrokesmod.utility.interact.moveable.Moveable;
import keystrokesmod.utility.interact.moveable.MoveableManager;
import keystrokesmod.utility.render.AnimatedColor;
import keystrokesmod.utility.render.AnimationEngine;
import keystrokesmod.utility.render.Glass;
import keystrokesmod.utility.render.RRectUtils;
import net.minecraft.client.gui.GuiChat;
import net.minecraft.client.renderer.GlStateManager;
import org.lwjgl.input.Mouse;

import java.awt.Color;

/**
 * Detailed modern Liquid Glass MouseDisplay illustration showing animated
 * LMB/RMB button presses, optional scroll wheel animation, and click glow.
 */
public class MouseDisplay extends Module implements Moveable {
    private final SliderSetting posX;
    private final SliderSetting posY;
    private final SliderSetting mouseSize;
    private final ColorSetting leftButtonColor;
    private final ColorSetting rightButtonColor;
    private final ColorSetting idleColor;
    private final ColorSetting pressedColor;
    private final SliderSetting animSpeed;
    private final ButtonSetting showScrollWheel;
    private final ButtonSetting showClickIndicators;
    private final SliderSetting cornerRadius;
    private final ButtonSetting glassEffect;
    private final ButtonSetting shadow;

    private float leftAnim = 0f;
    private float rightAnim = 0f;
    private float wheelAnim = 0f;
    private int lastMinX, lastMinY, lastMaxX, lastMaxY;

    public MouseDisplay() {
        super("MouseDisplay", category.render, "Liquid Glass animated mouse illustration HUD.");
        this.registerSetting(posX = new SliderSetting("Position X", 104, 0, 1920, 1, "px"));
        this.registerSetting(posY = new SliderSetting("Position Y", 80, 0, 1080, 1, "px"));
        this.registerSetting(mouseSize = new SliderSetting("Mouse Size", 1.0, 0.5, 2.0, 0.05, "x"));
        this.registerSetting(leftButtonColor = new ColorSetting("Left Button Color", new Color(95, 190, 255, 230).getRGB()));
        this.registerSetting(rightButtonColor = new ColorSetting("Right Button Color", new Color(165, 130, 255, 230).getRGB()));
        this.registerSetting(idleColor = new ColorSetting("Idle Color", new Color(24, 26, 36, 175).getRGB()));
        this.registerSetting(pressedColor = new ColorSetting("Pressed Color", new Color(110, 185, 255, 225).getRGB()));
        this.registerSetting(animSpeed = new SliderSetting("Animation Speed", 16, 4, 30, 1));
        this.registerSetting(showScrollWheel = new ButtonSetting("Show Scroll Wheel", true));
        this.registerSetting(showClickIndicators = new ButtonSetting("Show Click Indicators", true));
        this.registerSetting(cornerRadius = new SliderSetting("Corner Radius", 14, 6, 24, 1, "px"));
        this.registerSetting(glassEffect = new ButtonSetting("Glass Effect", true));
        this.registerSetting(shadow = new ButtonSetting("Shadow", true));
    }

    @Override
    public void onEnable() {
        MoveableManager.register(this);
    }

    @Override
    public void onDisable() {
        MoveableManager.unregister(this);
    }

    @EventListener
    public void onRender2D(Render2DEvent event) {
        if (!Utils.nullCheck() || mc.currentScreen instanceof GuiChat) {
            return;
        }
        render();
    }

    @Override
    public void render() {
        if (!Utils.nullCheck()) return;
        AnimationEngine.updateFrame();

        final float speed = (float) animSpeed.getInput();
        final boolean lDown = Mouse.isButtonDown(0);
        final boolean rDown = Mouse.isButtonDown(1);
        final int dWheel = Mouse.getDWheel();
        leftAnim = AnimationEngine.damp(leftAnim, lDown ? 1f : 0f, speed);
        rightAnim = AnimationEngine.damp(rightAnim, rDown ? 1f : 0f, speed);
        if (dWheel != 0) {
            wheelAnim = dWheel > 0 ? -1f : 1f;
        }
        wheelAnim = AnimationEngine.damp(wheelAnim, 0f, 8f);

        final float sc = (float) mouseSize.getInput();
        final float x0 = (float) posX.getInput();
        final float y0 = (float) posY.getInput();
        final float w = 40f;
        final float h = 62f;
        final float bodyR = (float) Math.min(cornerRadius.getInput(), w * 0.5f);
        final float btnH = 26f;
        final float gap = 2.5f;
        final float btnW = (w - gap * 3f) * 0.5f;

        Color idle = new Color(idleColor.getValue(), true);
        Color lCol = new Color(leftButtonColor.getValue(), true);
        Color rCol = new Color(rightButtonColor.getValue(), true);
        Color pFallback = new Color(pressedColor.getValue(), true);

        GlStateManager.pushMatrix();
        GlStateManager.translate(x0, y0, 0);
        GlStateManager.scale(sc, sc, 1f);

        if (shadow.isToggled()) {
            RRectUtils.drawSmoothShadow(0, 2, w, h, bodyR, 8.0, new Color(0, 0, 0, 95));
        }

        // Main curved mouse body
        if (glassEffect.isToggled()) {
            RRectUtils.drawGlassPanel(0, 0, w, h, bodyR, idle,
                    new Color(255, 255, 255, 55), Glass.glassIntensity());
        } else {
            RRectUtils.drawRoundOutline(0, 0, w, h, bodyR, 1.0, idle, new Color(255, 255, 255, 38));
        }

        // Left button
        Color lFill = AnimatedColor.lerp(new Color(255, 255, 255, 18), lCol.getAlpha() > 0 ? lCol : pFallback, leftAnim);
        if (showClickIndicators.isToggled() && leftAnim > 0.05f) {
            RRectUtils.drawGlow(gap, gap, btnW, btnH, 9f, 6.0 * leftAnim,
                    Glass.withAlpha(lCol, Math.round(115 * leftAnim)));
        }
        RRectUtils.drawRound(gap, gap + leftAnim * 0.8f, btnW, btnH - leftAnim * 0.4f, 9f, lFill);

        // Right button
        Color rFill = AnimatedColor.lerp(new Color(255, 255, 255, 18), rCol.getAlpha() > 0 ? rCol : pFallback, rightAnim);
        if (showClickIndicators.isToggled() && rightAnim > 0.05f) {
            RRectUtils.drawGlow(gap * 2f + btnW, gap, btnW, btnH, 9f, 6.0 * rightAnim,
                    Glass.withAlpha(rCol, Math.round(115 * rightAnim)));
        }
        RRectUtils.drawRound(gap * 2f + btnW, gap + rightAnim * 0.8f, btnW, btnH - rightAnim * 0.4f, 9f, rFill);

        // Subtle center divider line
        RRectUtils.drawRound(w * 0.5f - 0.5f, btnH + gap + 3f, 1f, 18f, 0.5f, new Color(255, 255, 255, 26));

        // Scroll wheel
        if (showScrollWheel.isToggled()) {
            float wheelW = 4.6f;
            float wheelH = 11f;
            float wx = (w - wheelW) * 0.5f;
            float wy = gap + 7f + wheelAnim * 2.5f;
            RRectUtils.drawRound(wx, wy, wheelW, wheelH, wheelW * 0.5f,
                    new Color(235, 240, 250, 210));
        }

        GlStateManager.popMatrix();

        lastMinX = Math.round(x0);
        lastMinY = Math.round(y0);
        lastMaxX = Math.round(x0 + w * sc);
        lastMaxY = Math.round(y0 + h * sc);
    }

    @Override public int getMinX() { return lastMinX; }
    @Override public int getMaxX() { return lastMaxX; }
    @Override public int getMinY() { return lastMinY; }
    @Override public int getMaxY() { return lastMaxY; }

    @Override public void moveX(int amount) { posX.setValue(Math.max(0, posX.getInput() + amount)); }
    @Override public void moveY(int amount) { posY.setValue(Math.max(0, posY.getInput() + amount)); }
}
