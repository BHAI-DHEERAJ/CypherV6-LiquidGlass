package keystrokesmod.utility.render;

import keystrokesmod.module.impl.client.Gui;
import keystrokesmod.utility.Theme;
import keystrokesmod.utility.Utils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ScaledResolution;

import java.awt.Color;

/**
 * Unified iOS-inspired Liquid Glass design system and surface primitives
 * shared across ClickGUI, HUD Editor, NametagsLB, Keystrokes, CPS, MouseDisplay,
 * Notifications, TargetHUD, and custom overlays.
 */
public final class Glass {
    private Glass() {
    }

    // ---------------------------------------------------------------- tokens
    public static final Color PANEL_GLASS = new Color(16, 18, 25, 165);
    public static final Color PANEL_SOLID_DARK = new Color(14, 15, 20, 230);
    public static final Color PANEL_SOLID = new Color(18, 20, 26, 238);
    public static final Color INSET = new Color(255, 255, 255, 18);
    public static final Color HOVER = new Color(255, 255, 255, 26);
    public static final Color LINE = new Color(255, 255, 255, 32);
    public static final Color SHADOW = new Color(0, 0, 0, 100);

    public static final Color TEXT = new Color(242, 244, 248);
    public static final Color TEXT_DIM = new Color(160, 166, 180);
    public static final Color TEXT_DISABLED = new Color(110, 114, 128);

    public static final float RADIUS_PANEL = 10f;
    public static final float RADIUS_ROW = 6f;
    public static final float RADIUS_PILL = 4f;

    public static final int BLUR_RADIUS = 8;
    public static final float BLUR_COMPRESSION = 1.4f;

    public static float pad() {
        return 6f;
    }

    public static float radius(float base) {
        final int scale = new ScaledResolution(Minecraft.getMinecraft()).getScaleFactor();
        return base * Math.max(1f, scale) * 0.6f;
    }

    public static boolean shadowsEnabled() {
        try {
            return Gui.shadows != null && Gui.shadows.isToggled() && Gui.getQualityIndex() > 0;
        } catch (NullPointerException ignored) {
            return true;
        }
    }

    public static boolean animationsEnabled() {
        try {
            return Gui.animations == null || Gui.animations.isToggled();
        } catch (NullPointerException ignored) {
            return true;
        }
    }

    public static boolean glassEnabled() {
        try {
            return Gui.glass == null || Gui.glass.isToggled();
        } catch (NullPointerException ignored) {
            return true;
        }
    }

    public static float glassIntensity() {
        try {
            return Gui.glassIntensity != null ? (float) (Gui.glassIntensity.getInput() / 100.0) : 0.75f;
        } catch (NullPointerException ignored) {
            return 0.75f;
        }
    }

    public static int blurRadius() {
        try {
            if (Gui.getQualityIndex() < 2) return 0; // Blur pass on High quality only
            return Gui.blurIntensity != null ? (int) Math.round(Gui.blurIntensity.getInput()) : BLUR_RADIUS;
        } catch (NullPointerException ignored) {
            return BLUR_RADIUS;
        }
    }

    public static float shadowIntensity() {
        try {
            return Gui.shadowIntensity != null ? (float) (Gui.shadowIntensity.getInput() / 100.0) : 0.60f;
        } catch (NullPointerException ignored) {
            return 0.60f;
        }
    }

    public static float backgroundOpacity() {
        try {
            return Gui.backgroundOpacity != null ? (float) (Gui.backgroundOpacity.getInput() / 100.0) : 0.68f;
        } catch (NullPointerException ignored) {
            return 0.68f;
        }
    }

    public static float uiScale() {
        try {
            return Gui.uiScale != null ? (float) Gui.uiScale.getInput() : 1.0f;
        } catch (NullPointerException ignored) {
            return 1.0f;
        }
    }

    public static float panelRadius() {
        try {
            return radius((float) Gui.cornerRadius.getInput());
        } catch (NullPointerException ignored) {
            return radius(RADIUS_PANEL);
        }
    }

    public static int accentAt(double y) {
        try {
            return Theme.getGradient((int) Gui.theme.getInput(), y);
        } catch (NullPointerException ignored) {
            return new Color(110, 175, 255).getRGB();
        }
    }

    // ------------------------------------------------------------- primitives

    /**
     * Primary Liquid Glass card surface used across the client.
     */
    public static void card(float x, float y, float width, float height, float radius, boolean accent) {
        if (width <= 0f || height <= 0f) return;
        AnimationEngine.updateFrame();

        final float alphaScale = backgroundOpacity();
        final Color tint = withAlpha(glassEnabled() ? PANEL_GLASS : PANEL_SOLID_DARK,
                Math.round((glassEnabled() ? 195 : 238) * alphaScale));

        if (shadowsEnabled()) {
            shadow(x, y, width, height, radius);
        }

        final boolean glass = glassEnabled();
        final int br = blurRadius();
        if (glass && br > 0) {
            RRectUtils.drawBlurredPanel(x, y, width, height, radius, br, BLUR_COMPRESSION);
        }

        final Color accentCol = new Color(accentAt(y), true);
        if (glass) {
            RRectUtils.drawGlassPanel(x, y, width, height, radius,
                    tint,
                    withAlpha(accentCol, accent ? 195 : 55),
                    glassIntensity());
        } else {
            RRectUtils.drawRoundOutline(x, y, width, height, radius, 1.0,
                    tint,
                    accent ? withAlpha(accentCol, 185) : LINE);
        }
    }

    /** Pseudo-3D tilted Liquid Glass card with depth shadow. */
    public static void card3D(float x, float y, float width, float height, float radius,
                              float tiltX, float tiltY, boolean accent) {
        if (width <= 0f || height <= 0f) return;
        final Color tint = withAlpha(glassEnabled() ? PANEL_GLASS : PANEL_SOLID_DARK,
                Math.round((glassEnabled() ? 195 : 238) * backgroundOpacity()));
        final Color accentCol = new Color(accentAt(y), true);
        RRectUtils.draw3DPanel(x, y, width, height, radius, tiltX, tiltY,
                tint, withAlpha(accentCol, accent ? 195 : 65), glassIntensity());
    }

    public static void surface(float x, float y, float width, float height, float radius, Color color) {
        if (width <= 0f || height <= 0f) return;
        RRectUtils.drawRound(x, y, width, height, radius, color);
    }

    public static void line(float x, float y, float width, Color color) {
        surface(x, y, width, 1f, 0.5f, color);
    }

    public static void shadow(float x, float y, float width, float height, float radius) {
        final float strength = shadowIntensity();
        if (strength <= 0.01f) return;
        final int a = Math.round(SHADOW.getAlpha() * strength);
        RRectUtils.drawSmoothShadow(x, y + 1.5f, width, height, radius, 7.0 + 4.0 * strength,
                new Color(0, 0, 0, a));
    }

    public static void glow(float x, float y, float width, float height, float radius, Color color, float spread) {
        RRectUtils.drawGlow(x, y, width, height, radius, spread, color);
    }

    /** Animated iOS-style rounded toggle pill. */
    public static void pill(float x, float y, float width, float height, float progress) {
        final float r = height * 0.5f;
        final float p = clamp(progress, 0f, 1f);
        surface(x, y, width, height, r, INSET);
        if (p > 0.01f) {
            final Color accent = new Color(accentAt(y), true);
            RRectUtils.drawRound(x, y, Math.max(height, width * p), height, r, accent);
        }
    }

    /** Rounded progress bar with optional soft accent glow. */
    public static void progress(float x, float y, float width, float height, float progress) {
        final float r = height * 0.5f;
        surface(x, y, width, height, r, INSET);
        final float filled = width * clamp(progress, 0f, 1f);
        if (filled <= 0.01f) return;
        final Color accent = new Color(accentAt(y), true);
        RRectUtils.drawRound(x, y, Math.max(height, filled), height, r, accent);
    }

    // ---------------------------------------------------------------- helpers

    public static float clamp(float value, float min, float max) {
        return value < min ? min : Math.min(value, max);
    }

    public static Color withAlpha(Color color, int alpha) {
        return new Color(color.getRed(), color.getGreen(), color.getBlue(),
                (int) clamp(alpha, 0, 255));
    }

    public static Color fade(Color color, float factor) {
        return withAlpha(color, Math.round(color.getAlpha() * clamp(factor, 0f, 1f)));
    }

    public static float smooth(float t) {
        t = clamp(t, 0f, 1f);
        return t * t * (3f - 2f * t);
    }

    public static int textColor(boolean enabled, boolean hover) {
        if (hover) return TEXT.getRGB();
        return enabled ? TEXT.getRGB() : TEXT_DIM.getRGB();
    }

    public static int accentInt(double y) {
        return accentAt(y);
    }

    public static int scaledHeight() {
        return new ScaledResolution(Minecraft.getMinecraft()).getScaledHeight();
    }

    public static int chroma(double y) {
        return Utils.getChroma(2, (long) y);
    }
}
