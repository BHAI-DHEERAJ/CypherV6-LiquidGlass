package keystrokesmod.module.impl.render;

import keystrokesmod.event.client.MouseEvent;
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
import keystrokesmod.utility.render.AnimationEngine;
import keystrokesmod.utility.render.Glass;
import keystrokesmod.utility.render.RRectUtils;
import net.minecraft.client.gui.GuiChat;
import net.minecraft.client.renderer.GlStateManager;

import java.awt.Color;
import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Smooth, rounded Liquid Glass CPS Display tracking Left & Right clicks
 * with configurable counting window and optional peak CPS readout.
 */
public class CPSDisplay extends Module implements Moveable {
    private final ButtonSetting showLeft;
    private final ButtonSetting showRight;
    private final ButtonSetting showMax;
    private final SliderSetting countingWindow;
    private final ButtonSetting animation;
    private final ColorSetting color;
    private final ButtonSetting background;
    private final SliderSetting cornerRadius;
    private final SliderSetting scale;
    private final SliderSetting posX;
    private final SliderSetting posY;
    private final SliderSetting textSize;

    private final Deque<Long> leftClicks = new ArrayDeque<>();
    private final Deque<Long> rightClicks = new ArrayDeque<>();
    private float smoothLeft = 0f;
    private float smoothRight = 0f;
    private int peakLeft = 0;
    private int peakRight = 0;

    private int lastMinX, lastMinY, lastMaxX, lastMaxY;

    public CPSDisplay() {
        super("CPSDisplay", category.render, "Modern Liquid Glass CPS counter with smooth animations.");
        this.registerSetting(showLeft = new ButtonSetting("Show Left CPS", true));
        this.registerSetting(showRight = new ButtonSetting("Show Right CPS", true));
        this.registerSetting(showMax = new ButtonSetting("Show Max CPS", false));
        this.registerSetting(countingWindow = new SliderSetting("Counting Window", 1000, 500, 3000, 100, "ms"));
        this.registerSetting(animation = new ButtonSetting("Animation", true));
        this.registerSetting(color = new ColorSetting("Color", new Color(242, 244, 248, 255).getRGB()));
        this.registerSetting(background = new ButtonSetting("Background", true));
        this.registerSetting(cornerRadius = new SliderSetting("Corner Radius", 8, 2, 16, 1, "px"));
        this.registerSetting(scale = new SliderSetting("Scale", 1.0, 0.5, 2.0, 0.05, "x"));
        this.registerSetting(posX = new SliderSetting("Position X", 12, 0, 1920, 1, "px"));
        this.registerSetting(posY = new SliderSetting("Position Y", 180, 0, 1080, 1, "px"));
        this.registerSetting(textSize = new SliderSetting("Text Size", 1.0, 0.75, 1.5, 0.05, "x"));
    }

    @Override
    public void onEnable() {
        leftClicks.clear();
        rightClicks.clear();
        peakLeft = 0;
        peakRight = 0;
        MoveableManager.register(this);
    }

    @Override
    public void onDisable() {
        MoveableManager.unregister(this);
    }

    @EventListener
    public void onMouse(MouseEvent event) {
        if (!event.isButtonstate()) return;
        long now = System.currentTimeMillis();
        if (event.getButton() == 0) {
            leftClicks.addLast(now);
        } else if (event.getButton() == 1) {
            rightClicks.addLast(now);
        }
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

        final long now = System.currentTimeMillis();
        final long window = (long) countingWindow.getInput();
        while (!leftClicks.isEmpty() && now - leftClicks.peekFirst() > window) leftClicks.pollFirst();
        while (!rightClicks.isEmpty() && now - rightClicks.peekFirst() > window) rightClicks.pollFirst();

        final float factor = 1000f / Math.max(100f, window);
        final int curL = Math.round(leftClicks.size() * factor);
        final int curR = Math.round(rightClicks.size() * factor);
        if (curL > peakLeft) peakLeft = curL;
        if (curR > peakRight) peakRight = curR;

        smoothLeft = animation.isToggled() ? AnimationEngine.damp(smoothLeft, curL, 12f) : curL;
        smoothRight = animation.isToggled() ? AnimationEngine.damp(smoothRight, curR, 12f) : curR;

        StringBuilder sb = new StringBuilder();
        if (showLeft.isToggled()) {
            sb.append(Math.round(smoothLeft)).append(" L");
            if (showMax.isToggled()) sb.append(" (").append(peakLeft).append(")");
        }
        if (showLeft.isToggled() && showRight.isToggled()) {
            sb.append("  |  ");
        }
        if (showRight.isToggled()) {
            sb.append(Math.round(smoothRight)).append(" R");
            if (showMax.isToggled()) sb.append(" (").append(peakRight).append(")");
        }
        if (sb.length() == 0) {
            sb.append("0 CPS");
        } else {
            sb.append(" CPS");
        }

        final String text = sb.toString();
        final float ts = (float) textSize.getInput();
        final float sc = (float) scale.getInput();
        final float padX = 10f;
        final float padY = 5f;
        final float tw = (float) FontManager.productSans16.width(text) * ts;
        final float th = (float) FontManager.productSans16.height() * ts;
        final float w = tw + padX * 2f;
        final float h = th + padY * 2f;
        final float x0 = (float) posX.getInput();
        final float y0 = (float) posY.getInput();
        final float r = (float) Math.min(cornerRadius.getInput(), h * 0.5f);

        GlStateManager.pushMatrix();
        GlStateManager.translate(x0, y0, 0);
        GlStateManager.scale(sc, sc, 1f);

        if (background.isToggled()) {
            Glass.card(0f, 0f, w, h, r, false);
            RRectUtils.drawRoundedGradient(0, h - 2f, w, 2f, 1f,
                    new Color(Glass.accentAt(y0), true),
                    new Color(Glass.accentAt(y0 + h), true),
                    new Color(Glass.accentAt(y0 + h), true),
                    new Color(Glass.accentAt(y0), true));
        }

        GlStateManager.pushMatrix();
        GlStateManager.translate(w * 0.5f, h * 0.5f, 0);
        GlStateManager.scale(ts, ts, 1f);
        FontManager.productSans16.drawCenteredString(text, 0f, -FontManager.productSans16.height() * 0.5f + 0.5f, color.getValue());
        GlStateManager.popMatrix();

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
