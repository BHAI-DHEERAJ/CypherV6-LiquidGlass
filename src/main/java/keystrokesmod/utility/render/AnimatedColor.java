package keystrokesmod.utility.render;

import java.awt.Color;

/**
 * Smooth frame-rate independent color interpolation helper.
 */
public final class AnimatedColor {
    private float r;
    private float g;
    private float b;
    private float a;

    public AnimatedColor(Color initial) {
        this.r = initial.getRed();
        this.g = initial.getGreen();
        this.b = initial.getBlue();
        this.a = initial.getAlpha();
    }

    public Color update(Color target, float speed) {
        r = AnimationEngine.damp(r, target.getRed(), speed);
        g = AnimationEngine.damp(g, target.getGreen(), speed);
        b = AnimationEngine.damp(b, target.getBlue(), speed);
        a = AnimationEngine.damp(a, target.getAlpha(), speed);
        return get();
    }

    public void setImmediate(Color color) {
        this.r = color.getRed();
        this.g = color.getGreen();
        this.b = color.getBlue();
        this.a = color.getAlpha();
    }

    public Color get() {
        return new Color(clampByte(r), clampByte(g), clampByte(b), clampByte(a));
    }

    public int getRGB() {
        return (clampByte(a) << 24) | (clampByte(r) << 16) | (clampByte(g) << 8) | clampByte(b);
    }

    public static Color lerp(Color from, Color to, float t) {
        final float k = AnimationEngine.clamp01(t);
        return new Color(
                clampByte(from.getRed() + (to.getRed() - from.getRed()) * k),
                clampByte(from.getGreen() + (to.getGreen() - from.getGreen()) * k),
                clampByte(from.getBlue() + (to.getBlue() - from.getBlue()) * k),
                clampByte(from.getAlpha() + (to.getAlpha() - from.getAlpha()) * k)
        );
    }

    private static int clampByte(float v) {
        int i = Math.round(v);
        return i < 0 ? 0 : Math.min(255, i);
    }
}
