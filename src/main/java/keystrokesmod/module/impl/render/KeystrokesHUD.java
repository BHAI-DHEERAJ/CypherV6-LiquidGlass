package keystrokesmod.module.impl.render;

import keystrokesmod.event.render.Render2DEvent;
import keystrokesmod.eventbus.annotations.EventListener;
import keystrokesmod.module.Module;
import keystrokesmod.module.setting.impl.ButtonSetting;
import keystrokesmod.module.setting.impl.ColorSetting;
import keystrokesmod.module.setting.impl.SliderSetting;
import keystrokesmod.utility.Utils;
import keystrokesmod.utility.font.FontManager;
import keystrokesmod.utility.interact.moveable.Moveable;
import keystrokesmod.utility.interact.moveable.MoveableManager;
import keystrokesmod.utility.render.AnimatedColor;
import keystrokesmod.utility.render.AnimationEngine;
import keystrokesmod.utility.render.Glass;
import keystrokesmod.utility.render.RRectUtils;
import net.minecraft.client.gui.GuiChat;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.settings.KeyBinding;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

import java.awt.Color;

/**
 * Modern iOS Liquid Glass Keystrokes HUD with smooth press animations,
 * subtle glow, rounded keys, and drag-and-drop positioning via MoveableManager.
 */
public class KeystrokesHUD extends Module implements Moveable {
    private final SliderSetting posX;
    private final SliderSetting posY;
    private final SliderSetting keySize;
    private final SliderSetting keySpacing;
    private final SliderSetting cornerRadius;
    private final SliderSetting bgOpacity;
    private final ColorSetting pressedColor;
    private final ColorSetting idleColor;
    private final ColorSetting textColor;
    private final SliderSetting animSpeed;
    private final ButtonSetting glassEffect;
    private final ButtonSetting shadow;
    private final SliderSetting scale;
    private final ButtonSetting showMouse;
    private final ButtonSetting showSpace;
    private final ButtonSetting showShift;

    private final KeyState w = new KeyState("W");
    private final KeyState a = new KeyState("A");
    private final KeyState s = new KeyState("S");
    private final KeyState d = new KeyState("D");
    private final KeyState lmb = new KeyState("LMB");
    private final KeyState rmb = new KeyState("RMB");
    private final KeyState space = new KeyState("SPACE");
    private final KeyState shift = new KeyState("SHIFT");

    private int lastMinX, lastMinY, lastMaxX, lastMaxY;

    public KeystrokesHUD() {
        super("KeystrokesHUD", category.render, "Liquid Glass keystrokes display with smooth animations.");
        this.registerSetting(posX = new SliderSetting("Position X", 12, 0, 1920, 1, "px"));
        this.registerSetting(posY = new SliderSetting("Position Y", 80, 0, 1080, 1, "px"));
        this.registerSetting(keySize = new SliderSetting("Key Size", 24, 16, 40, 1, "px"));
        this.registerSetting(keySpacing = new SliderSetting("Key Spacing", 3, 1, 10, 1, "px"));
        this.registerSetting(cornerRadius = new SliderSetting("Corner Radius", 6, 2, 16, 1, "px"));
        this.registerSetting(bgOpacity = new SliderSetting("Background Opacity", 65, 15, 100, 5, "%"));
        this.registerSetting(pressedColor = new ColorSetting("Pressed Color", new Color(110, 185, 255, 220).getRGB()));
        this.registerSetting(idleColor = new ColorSetting("Idle Color", new Color(16, 18, 25, 165).getRGB()));
        this.registerSetting(textColor = new ColorSetting("Text Color", new Color(242, 244, 248, 255).getRGB()));
        this.registerSetting(animSpeed = new SliderSetting("Animation Speed", 14, 4, 30, 1));
        this.registerSetting(glassEffect = new ButtonSetting("Glass Effect", true));
        this.registerSetting(shadow = new ButtonSetting("Shadow", true));
        this.registerSetting(scale = new SliderSetting("Scale", 1.0, 0.5, 2.0, 0.05, "x"));
        this.registerSetting(showMouse = new ButtonSetting("Show Mouse Buttons", true));
        this.registerSetting(showSpace = new ButtonSetting("Show Space", true));
        this.registerSetting(showShift = new ButtonSetting("Show Shift", false));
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

        final float ks = (float) keySize.getInput();
        final float gap = (float) keySpacing.getInput();
        final float sc = (float) scale.getInput();
        final float x0 = (float) posX.getInput();
        final float y0 = (float) posY.getInput();
        final float totalW = ks * 3f + gap * 2f;

        float cy = 0f;

        // Pass absolute screen-space coordinates to RRectUtils because its GLSL shaders
        // evaluate gl_FragCoord against un-transformed screen-space uniforms.
        // Row 1: W
        drawKey(w, x0 + (ks + gap) * sc, y0 + cy * sc, ks * sc, ks * sc, sc, isBindDown(mc.gameSettings.keyBindForward));
        cy += ks + gap;

        // Row 2: A S D
        drawKey(a, x0, y0 + cy * sc, ks * sc, ks * sc, sc, isBindDown(mc.gameSettings.keyBindLeft));
        drawKey(s, x0 + (ks + gap) * sc, y0 + cy * sc, ks * sc, ks * sc, sc, isBindDown(mc.gameSettings.keyBindBack));
        drawKey(d, x0 + (ks + gap) * 2f * sc, y0 + cy * sc, ks * sc, ks * sc, sc, isBindDown(mc.gameSettings.keyBindRight));
        cy += ks + gap;

        // Row 3: LMB / RMB
        if (showMouse.isToggled()) {
            float mw = (totalW - gap) * 0.5f;
            float mh = ks * 0.72f;
            drawKey(lmb, x0, y0 + cy * sc, mw * sc, mh * sc, sc, isBindDown(mc.gameSettings.keyBindAttack) || Mouse.isButtonDown(0));
            drawKey(rmb, x0 + (mw + gap) * sc, y0 + cy * sc, mw * sc, mh * sc, sc, isBindDown(mc.gameSettings.keyBindUseItem) || Mouse.isButtonDown(1));
            cy += mh + gap;
        }

        // Row 4: SPACE
        if (showSpace.isToggled()) {
            float sh = Math.max(12f, ks * 0.52f);
            drawKey(space, x0, y0 + cy * sc, totalW * sc, sh * sc, sc, isBindDown(mc.gameSettings.keyBindJump));
            cy += sh + gap;
        }

        // Row 5: SHIFT
        if (showShift.isToggled()) {
            float sh = Math.max(12f, ks * 0.52f);
            drawKey(shift, x0, y0 + cy * sc, totalW * sc, sh * sc, sc, isBindDown(mc.gameSettings.keyBindSneak));
            cy += sh + gap;
        }

        float finalH = Math.max(ks, cy - gap);
        this.lastMinX = Math.round(x0);
        this.lastMinY = Math.round(y0);
        this.lastMaxX = Math.round(x0 + totalW * sc);
        this.lastMaxY = Math.round(y0 + finalH * sc);
    }

    private boolean isBindDown(KeyBinding binding) {
        if (binding == null) return false;
        if (binding.isKeyDown()) return true;
        int code = binding.getKeyCode();
        try {
            if (code > 0 && code < Keyboard.KEYBOARD_SIZE) {
                return Keyboard.isKeyDown(code);
            } else if (code < 0) {
                int mouseButton = code + 100;
                if (mouseButton >= 0 && mouseButton < Mouse.getButtonCount()) {
                    return Mouse.isButtonDown(mouseButton);
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private void drawKey(KeyState state, float x, float y, float w, float h, float sc, boolean pressed) {
        final float speed = (float) animSpeed.getInput();
        state.press = AnimationEngine.damp(state.press, pressed ? 1f : 0f, speed);

        final Color idleBase = new Color(idleColor.getValue(), true);
        final Color pressBase = new Color(pressedColor.getValue(), true);
        final int alpha = (int) Math.round(255 * (bgOpacity.getInput() / 100.0));
        final Color targetBg = AnimatedColor.lerp(
                Glass.withAlpha(idleBase, alpha),
                Glass.withAlpha(pressBase, Math.min(255, alpha + 45)),
                state.press);
        final float radius = (float) Math.min(cornerRadius.getInput() * sc, Math.min(w, h) * 0.5f);

        if (shadow.isToggled()) {
            RRectUtils.drawSmoothShadow(x, y + sc, w, h, radius, 5.0 * sc, new Color(0, 0, 0, 75));
        }

        if (state.press > 0.05f) {
            RRectUtils.drawGlow(x, y, w, h, radius, 5.0 * sc * state.press,
                    Glass.withAlpha(pressBase, Math.round(95 * state.press)));
        }

        if (glassEffect.isToggled()) {
            RRectUtils.drawGlassPanel(x, y, w, h, radius, targetBg,
                    Glass.withAlpha(pressBase, Math.round(45 + 150 * state.press)),
                    Glass.glassIntensity());
        } else {
            RRectUtils.drawRound(x, y, w, h, radius, targetBg);
        }

        int txt = textColor.getValue();
        float tx = x + w * 0.5f;
        float ty = y + h * 0.5f;
        if ("SPACE".equals(state.label)) {
            float lineW = w * 0.45f;
            float lineH = Math.max(1.5f, 2f * sc);
            RRectUtils.drawRound(tx - lineW * 0.5f, ty - lineH * 0.5f, lineW, lineH, lineH * 0.5f, new Color(txt, true));
        } else {
            GlStateManager.pushMatrix();
            GlStateManager.translate(tx, ty, 0f);
            GlStateManager.scale(sc, sc, 1f);
            float fh = (float) FontManager.productSans16.height();
            FontManager.productSans16.drawCenteredString(state.label, 0, -fh * 0.5f + 0.5f, txt);
            GlStateManager.popMatrix();
        }
    }

    @Override
    public int getMinX() { return lastMinX; }
    @Override
    public int getMaxX() { return lastMaxX; }
    @Override
    public int getMinY() { return lastMinY; }
    @Override
    public int getMaxY() { return lastMaxY; }

    @Override
    public void moveX(int amount) {
        posX.setValue(Math.max(0, posX.getInput() + amount));
    }

    @Override
    public void moveY(int amount) {
        posY.setValue(Math.max(0, posY.getInput() + amount));
    }

    private static final class KeyState {
        final String label;
        float press = 0f;

        KeyState(String label) {
            this.label = label;
        }
    }
}
