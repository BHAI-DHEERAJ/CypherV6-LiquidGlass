package keystrokesmod.utility.interact.moveable;

import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;
import keystrokesmod.Client;
import keystrokesmod.event.render.Render2DEvent;
import keystrokesmod.eventbus.annotations.EventListener;
import keystrokesmod.utility.CoolDown;
import keystrokesmod.utility.render.Animation;
import keystrokesmod.utility.render.AnimationEngine;
import keystrokesmod.utility.render.Easing;
import keystrokesmod.utility.render.Glass;
import keystrokesmod.utility.render.RRectUtils;
import net.minecraft.client.gui.GuiChat;
import net.minecraft.client.gui.ScaledResolution;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

import java.awt.Color;
import java.util.Objects;
import java.util.Set;

import static keystrokesmod.Client.mc;

/**
 * Upgraded Global HUD Editor integrated directly into the chat overlay screen.
 * Provides smooth drag-and-drop, Liquid Glass glowing selection outlines,
 * rounded corner handles, grid snapping, and center alignment guides.
 */
public final class MoveableManager {
    private static final int GRID_SIZE = 8;
    private static final int SNAP_THRESHOLD = 6;

    private static final Set<MoveableRender> moveObjs = new ObjectOpenHashSet<>();
    private static int lastX;
    private static int lastY;
    private static boolean isDragging = false;
    private static @Nullable MoveableRender draggingObj = null;
    private static @Nullable MoveableRender selectedObj = null;
    private static final CoolDown coolDown = new CoolDown(0);

    public static void init() {
        Client.EVENT_BUS.register(MoveableManager.class);
    }

    public static void register(Moveable moveable) {
        moveObjs.add(new MoveableRender(moveable));
    }

    public static void unregister(Moveable moveable) {
        moveObjs.remove(new MoveableRender(moveable));
    }

    @EventListener
    public static void onRender(Render2DEvent event) {
        if (!(mc.currentScreen instanceof GuiChat)) {
            draggingObj = null;
            isDragging = false;
            coolDown.start();
            return;
        }

        AnimationEngine.updateFrame();
        final ScaledResolution sr = new ScaledResolution(mc);
        final int screenW = sr.getScaledWidth();
        final int screenH = sr.getScaledHeight();
        final int centerX = screenW / 2;
        final int centerY = screenH / 2;

        final int x = Mouse.getEventX() * mc.currentScreen.width / Math.max(1, mc.currentScreen.mc.displayWidth);
        final int y = mc.currentScreen.height - Mouse.getEventY() * mc.currentScreen.height / Math.max(1, mc.currentScreen.mc.displayHeight) - 1;

        boolean disabled = false;
        if (!coolDown.finished(100)) {
            lastX = x;
            lastY = y;
            disabled = true;
        }

        final boolean snapGrid = Keyboard.isKeyDown(Keyboard.KEY_LSHIFT) || Keyboard.isKeyDown(Keyboard.KEY_RSHIFT);
        boolean showCenterX = false;
        boolean showCenterY = false;

        if (Mouse.isButtonDown(0) && !disabled) {
            if (!isDragging) {
                for (MoveableRender obj : moveObjs) {
                    if (isHover(obj.moveable, x, y)) {
                        draggingObj = obj;
                        selectedObj = obj;
                        isDragging = true;
                        break;
                    }
                }
            } else if (draggingObj != null) {
                int dx = x - lastX;
                int dy = y - lastY;
                if (snapGrid) {
                    int nextX = Math.round((draggingObj.moveable.getMinX() + dx) / (float) GRID_SIZE) * GRID_SIZE;
                    int nextY = Math.round((draggingObj.moveable.getMinY() + dy) / (float) GRID_SIZE) * GRID_SIZE;
                    dx = nextX - draggingObj.moveable.getMinX();
                    dy = nextY - draggingObj.moveable.getMinY();
                }

                // Center alignment snapping guides
                int elemW = draggingObj.moveable.getMaxX() - draggingObj.moveable.getMinX();
                int elemH = draggingObj.moveable.getMaxY() - draggingObj.moveable.getMinY();
                int elemCenterX = draggingObj.moveable.getMinX() + dx + elemW / 2;
                int elemCenterY = draggingObj.moveable.getMinY() + dy + elemH / 2;

                if (Math.abs(elemCenterX - centerX) <= SNAP_THRESHOLD) {
                    dx += (centerX - elemCenterX);
                    showCenterX = true;
                }
                if (Math.abs(elemCenterY - centerY) <= SNAP_THRESHOLD) {
                    dy += (centerY - elemCenterY);
                    showCenterY = true;
                }

                draggingObj.moveX(dx);
                draggingObj.moveY(dy);
            }
        } else {
            draggingObj = null;
            isDragging = false;
        }

        // Draw subtle center alignment guides while snapping
        if (isDragging && (showCenterX || showCenterY)) {
            Color guide = Glass.withAlpha(new Color(Glass.accentAt(centerY), true), 150);
            if (showCenterX) {
                RRectUtils.drawRound(centerX - 0.5, 0, 1.0, screenH, 0.5, guide);
            }
            if (showCenterY) {
                RRectUtils.drawRound(0, centerY - 0.5, screenW, 1.0, 0.5, guide);
            }
        }

        // Render every moveable HUD element with rounded Liquid Glass selection chrome
        for (MoveableRender obj : moveObjs) {
            obj.update();
            boolean hovered = isHover(obj.moveable, x, y);
            boolean selected = (obj == selectedObj) || (obj == draggingObj);
            if (hovered || selected) {
                drawSelectionFrame(obj.moveable, selected);
            }
        }

        lastX = x;
        lastY = y;
    }

    private static void drawSelectionFrame(@NotNull Moveable m, boolean selected) {
        final float minX = m.getMinX() - 3f;
        final float minY = m.getMinY() - 3f;
        final float w = (m.getMaxX() - m.getMinX()) + 6f;
        final float h = (m.getMaxY() - m.getMinY()) + 6f;
        if (w <= 6f || h <= 6f) return;

        final float r = Math.min(8f, Math.min(w, h) * 0.25f);
        final Color accent = new Color(Glass.accentAt(minY), true);

        if (selected) {
            RRectUtils.drawGlow(minX, minY, w, h, r, 6.0, Glass.withAlpha(accent, 70));
        }
        RRectUtils.drawRoundOutline(minX, minY, w, h, r, 1.0,
                new Color(0, 0, 0, 0),
                Glass.withAlpha(accent, selected ? 200 : 110));

        // Rounded corner handles
        if (selected) {
            float hr = 2.6f;
            RRectUtils.drawCircle(minX, minY, hr, accent);
            RRectUtils.drawCircle(minX + w, minY, hr, accent);
            RRectUtils.drawCircle(minX, minY + h, hr, accent);
            RRectUtils.drawCircle(minX + w, minY + h, hr, accent);
        }
    }

    private static boolean isHover(@NotNull Moveable obj, int mouseX, int mouseY) {
        return mouseX >= obj.getMinX() - 4 && mouseX <= obj.getMaxX() + 4
                && mouseY >= obj.getMinY() - 4 && mouseY <= obj.getMaxY() + 4;
    }

    private static final class MoveableRender {
        public final Moveable moveable;
        private final Animation animationX = new Animation(Easing.EASE_OUT_CIRC, 90);
        private final Animation animationY = new Animation(Easing.EASE_OUT_CIRC, 90);

        private int targetX;
        private int targetY;
        private int lastX;
        private int lastY;

        public MoveableRender(@NotNull Moveable moveable) {
            this.moveable = moveable;
            targetX = lastX = moveable.getMinX();
            targetY = lastY = moveable.getMinY();
        }

        public void update() {
            if (targetX != lastX) {
                animationX.run(targetX);
                double curX = animationX.getValue();
                int motionX = (int) Math.round(curX - lastX);
                lastX += motionX;
                moveable.moveX(motionX);
            }
            if (targetY != lastY) {
                animationY.run(targetY);
                double curY = animationY.getValue();
                int motionY = (int) Math.round(curY - lastY);
                lastY += motionY;
                moveable.moveY(motionY);
            }
            moveable.render();
        }

        public void moveX(int amount) {
            targetX += amount;
        }

        public void moveY(int amount) {
            targetY += amount;
        }

        @Override
        public boolean equals(Object object) {
            if (this == object) return true;
            if (object == null || getClass() != object.getClass()) return false;
            MoveableRender that = (MoveableRender) object;
            return Objects.equals(moveable, that.moveable);
        }

        @Override
        public int hashCode() {
            return Objects.hashCode(moveable);
        }
    }
}
