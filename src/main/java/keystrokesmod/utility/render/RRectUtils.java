package keystrokesmod.utility.render;

import keystrokesmod.utility.ShaderUtils;
import keystrokesmod.utility.render.blur.GaussianBlur;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import org.lwjgl.opengl.GL11;

import java.awt.Color;

/**
 * Universal rounded, gradient, Liquid Glass, shadow, glow, circle, arc, and 3D-perspective
 * rendering engine for Minecraft 1.8.9 (OpenGL 2.1 / GLSL 1.20) with graceful fallbacks.
 */
public class RRectUtils {
    private static final Minecraft mc = Minecraft.getMinecraft();

    public static final ShaderUtils roundedShader = loadShaderSafe("keystrokesmod:shaders/rrect.frag");
    public static final ShaderUtils roundedOutlineShader = loadShaderSafe("keystrokesmod:shaders/rrectOutline.frag");
    private static final ShaderUtils roundedGradientShader = loadShaderSafe("keystrokesmod:shaders/rrectGradient.frag");
    private static final ShaderUtils liquidGlassShader = loadShaderSafe("keystrokesmod:shaders/liquidGlass.frag");
    private static final ShaderUtils softShadowShader = loadShaderSafe("keystrokesmod:shaders/softShadow.frag");
    private static final ShaderUtils circleShader = loadShaderSafe("keystrokesmod:shaders/circle.frag");

    private static ShaderUtils loadShaderSafe(String path) {
        try {
            return new ShaderUtils(path);
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static void drawGradientRoundCorner(double x, double y, double width, double height, double radius) {
        drawRoundedGradient(x, y, width, height, radius,
                ColorUtils.getBackgroundColor(1),
                ColorUtils.getBackgroundColor(2),
                ColorUtils.getBackgroundColor(2),
                ColorUtils.getBackgroundColor(1));
    }

    public static void drawRoundedGradient(double x, double y, double width, double height, double radius,
                                           Color topLeft, Color bottomLeft, Color bottomRight, Color topRight) {
        if (width <= 0 || height <= 0) return;
        final double r = clampRadius(radius, width, height);
        if (roundedGradientShader == null) {
            drawGradientRect(x, y, x + width, y + height, topLeft.getRGB(), bottomRight.getRGB());
            return;
        }
        GlStateManager.pushMatrix();
        GlStateManager.color(1, 1, 1, 1);
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, 1, 0);
        GlStateManager.disableAlpha();
        roundedGradientShader.init();
        setupRoundedRectUniforms(x, y, width, height, r, roundedGradientShader);
        roundedGradientShader.setUniformf("color1", topLeft.getRed() / 255f, topLeft.getGreen() / 255f, topLeft.getBlue() / 255f, topLeft.getAlpha() / 255f);
        roundedGradientShader.setUniformf("color2", bottomLeft.getRed() / 255f, bottomLeft.getGreen() / 255f, bottomLeft.getBlue() / 255f, bottomLeft.getAlpha() / 255f);
        roundedGradientShader.setUniformf("color3", bottomRight.getRed() / 255f, bottomRight.getGreen() / 255f, bottomRight.getBlue() / 255f, bottomRight.getAlpha() / 255f);
        roundedGradientShader.setUniformf("color4", topRight.getRed() / 255f, topRight.getGreen() / 255f, topRight.getBlue() / 255f, topRight.getAlpha() / 255f);
        ShaderUtils.drawQuads(x - 1, y - 1, width + 2, height + 2);
        roundedGradientShader.unload();
        GlStateManager.enableAlpha();
        GlStateManager.disableBlend();
        GlStateManager.popMatrix();
    }

    public static void drawRoundedRect(double x, double y, double width, double height, double radius, Color color) {
        drawRound(x, y, width, height, radius, color);
    }

    public static void drawRound(double x, double y, double width, double height, double radius, Color color) {
        if (width <= 0 || height <= 0 || color == null || color.getAlpha() <= 0) return;
        final double r = clampRadius(radius, width, height);
        if (roundedShader == null) {
            drawFallbackRect(x, y, width, height, color);
            return;
        }
        GlStateManager.color(1, 1, 1, 1);
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, 1, 0);
        roundedShader.init();
        setupRoundedRectUniforms(x, y, width, height, r, roundedShader);
        roundedShader.setUniformf("color", color.getRed() / 255f, color.getGreen() / 255f, color.getBlue() / 255f, color.getAlpha() / 255f);
        ShaderUtils.drawQuads(x - 1, y - 1, width + 2, height + 2);
        roundedShader.unload();
        GlStateManager.disableBlend();
    }

    public static void drawRoundedOutline(double x, double y, double width, double height, double radius,
                                          double outlineThickness, Color color, Color outlineColor) {
        drawRoundOutline(x, y, width, height, radius, outlineThickness, color, outlineColor);
    }

    public static void drawRoundOutline(double x, double y, double width, double height, double radius,
                                        double outlineThickness, Color color, Color outlineColor) {
        if (width <= 0 || height <= 0) return;
        final double r = clampRadius(radius, width, height);
        if (roundedOutlineShader == null) {
            drawRound(x, y, width, height, r, color);
            return;
        }
        GlStateManager.color(1, 1, 1, 1);
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, 1, 0);
        roundedOutlineShader.init();
        ScaledResolution sr = new ScaledResolution(mc);
        setupRoundedRectUniforms(x, y, width, height, r, roundedOutlineShader);
        roundedOutlineShader.setUniformf("outlineThickness", outlineThickness * sr.getScaleFactor());
        roundedOutlineShader.setUniformf("color", color.getRed() / 255f, color.getGreen() / 255f, color.getBlue() / 255f, color.getAlpha() / 255f);
        roundedOutlineShader.setUniformf("outlineColor", outlineColor.getRed() / 255f, outlineColor.getGreen() / 255f, outlineColor.getBlue() / 255f, outlineColor.getAlpha() / 255f);
        ShaderUtils.drawQuads(x - (2 + outlineThickness), y - (2 + outlineThickness),
                width + (4 + outlineThickness * 2), height + (4 + outlineThickness * 2));
        roundedOutlineShader.unload();
        GlStateManager.disableBlend();
    }

    /**
     * Single-pass SDF soft drop shadow. Falls back gracefully to stacked faint rounded rects.
     */
    public static void drawSmoothShadow(double x, double y, double width, double height,
                                        double radius, double softness, Color color) {
        if (width <= 0 || height <= 0 || softness <= 0 || color == null || color.getAlpha() <= 0) return;
        final double r = clampRadius(radius, width, height);
        if (softShadowShader == null) {
            for (int i = 3; i >= 1; i--) {
                double grow = i * (softness * 0.25);
                int alpha = Math.max(1, color.getAlpha() / (i + 2));
                drawRound(x - grow, y - grow + i * 0.6, width + grow * 2, height + grow * 2,
                        r + grow, new Color(color.getRed(), color.getGreen(), color.getBlue(), alpha));
            }
            return;
        }
        ScaledResolution sr = new ScaledResolution(mc);
        float sf = Math.max(1, sr.getScaleFactor());
        double pad = softness;
        GlStateManager.color(1, 1, 1, 1);
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, 1, 0);
        GlStateManager.disableAlpha();
        softShadowShader.init();
        softShadowShader.setUniformf("rectSize", (width + pad * 2) * sf, (height + pad * 2) * sf);
        softShadowShader.setUniformf("radius", r * sf);
        softShadowShader.setUniformf("softness", pad * sf);
        softShadowShader.setUniformf("color", color.getRed() / 255f, color.getGreen() / 255f, color.getBlue() / 255f, color.getAlpha() / 255f);
        ShaderUtils.drawQuads(x - pad, y - pad, width + pad * 2, height + pad * 2);
        softShadowShader.unload();
        GlStateManager.enableAlpha();
        GlStateManager.disableBlend();
    }

    /** Soft colored ambient glow around any rounded surface. */
    public static void drawGlow(double x, double y, double width, double height,
                                double radius, double spread, Color color) {
        drawSmoothShadow(x, y, width, height, radius, spread, color);
    }

    /**
     * iOS-inspired Liquid Glass panel using the dedicated GLSL 1.20 shader with specular top rim,
     * inner highlight band, animated diagonal sheen, and subtle accent edge tint.
     */
    public static void drawGlassPanel(double x, double y, double width, double height, double radius,
                                      Color tintColor, Color accentColor, float glassIntensity) {
        if (width <= 0 || height <= 0) return;
        final double r = clampRadius(radius, width, height);
        if (liquidGlassShader == null) {
            drawRoundOutline(x, y, width, height, r, 1.0, tintColor,
                    new Color(accentColor.getRed(), accentColor.getGreen(), accentColor.getBlue(),
                            Math.min(180, Math.max(40, accentColor.getAlpha()))));
            return;
        }
        GlStateManager.color(1, 1, 1, 1);
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, 1, 0);
        GlStateManager.disableAlpha();
        liquidGlassShader.init();
        setupRoundedRectUniforms(x, y, width, height, r, liquidGlassShader);
        liquidGlassShader.setUniformf("tintColor",
                tintColor.getRed() / 255f, tintColor.getGreen() / 255f, tintColor.getBlue() / 255f, tintColor.getAlpha() / 255f);
        liquidGlassShader.setUniformf("accentColor",
                accentColor.getRed() / 255f, accentColor.getGreen() / 255f, accentColor.getBlue() / 255f, accentColor.getAlpha() / 255f);
        liquidGlassShader.setUniformf("glassIntensity", Math.max(0f, Math.min(1.5f, glassIntensity)));
        liquidGlassShader.setUniformf("time", AnimationEngine.getTime());
        ShaderUtils.drawQuads(x - 1, y - 1, width + 2, height + 2);
        liquidGlassShader.unload();
        GlStateManager.enableAlpha();
        GlStateManager.disableBlend();
    }

    /** Blurred panel masked cleanly to a rounded rect, degrading gracefully if blur fails. */
    public static void drawBlurredPanel(double x, double y, double width, double height, double radius,
                                        int blurRadius, float compression) {
        if (width <= 0 || height <= 0 || blurRadius <= 0) return;
        if (GaussianBlur.startBlur()) {
            drawRound(x, y, width, height, radius, new Color(0, 0, 0, 255));
            GaussianBlur.endBlur(Math.min(32, blurRadius), compression);
        }
    }

    /** Animated fluid gradient surface that shifts softly across time. */
    public static void drawFluidSurface(double x, double y, double width, double height, double radius,
                                        Color colorA, Color colorB, float speed) {
        final float t = AnimationEngine.getTime() * speed;
        final float w1 = 0.5f + 0.5f * (float) Math.sin(t);
        final float w2 = 0.5f + 0.5f * (float) Math.cos(t * 0.8f);
        Color c1 = AnimatedColor.lerp(colorA, colorB, w1);
        Color c2 = AnimatedColor.lerp(colorB, colorA, w2);
        drawRoundedGradient(x, y, width, height, radius, c1, c2, colorB, colorA);
    }

    /**
     * Pseudo-3D tilted Liquid Glass panel with subtle perspective matrix transformation,
     * elevation shadow, and specular rim.
     */
    public static void draw3DPanel(double x, double y, double width, double height, double radius,
                                   float tiltXDeg, float tiltYDeg, Color tint, Color accent, float glassIntensity) {
        if (width <= 0 || height <= 0) return;
        final double cx = x + width * 0.5;
        final double cy = y + height * 0.5;
        GlStateManager.pushMatrix();
        GlStateManager.translate(cx, cy, 0);
        if (Math.abs(tiltXDeg) > 0.01f) {
            GL11.glRotatef(tiltXDeg, 1f, 0f, 0f);
        }
        if (Math.abs(tiltYDeg) > 0.01f) {
            GL11.glRotatef(tiltYDeg, 0f, 1f, 0f);
        }
        GlStateManager.translate(-cx, -cy, 0);
        drawSmoothShadow(x, y + 2.5, width, height, radius, 8.0, new Color(0, 0, 0, 85));
        drawGlassPanel(x, y, width, height, radius, tint, accent, glassIntensity);
        GlStateManager.popMatrix();
    }

    /** Anti-aliased filled circle. */
    public static void drawCircle(double cx, double cy, double radius, Color color) {
        drawArc(cx, cy, radius, 0.0, 0.0f, (float) (Math.PI * 2.0), color);
    }

    /** Anti-aliased circle ring or arc. thickness=0 draws a filled circle/sector. */
    public static void drawArc(double cx, double cy, double radius, double thickness,
                               float startAngleRad, float sweepAngleRad, Color color) {
        if (radius <= 0 || color == null || color.getAlpha() <= 0) return;
        final double size = radius * 2.0;
        final double x = cx - radius;
        final double y = cy - radius;
        if (circleShader == null) {
            drawRound(x, y, size, size, radius, color);
            return;
        }
        ScaledResolution sr = new ScaledResolution(mc);
        float sf = Math.max(1, sr.getScaleFactor());
        GlStateManager.color(1, 1, 1, 1);
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, 1, 0);
        GlStateManager.disableAlpha();
        circleShader.init();
        circleShader.setUniformf("rectSize", size * sf, size * sf);
        circleShader.setUniformf("color", color.getRed() / 255f, color.getGreen() / 255f, color.getBlue() / 255f, color.getAlpha() / 255f);
        circleShader.setUniformf("thickness", (float) (thickness / Math.max(1.0, radius)));
        circleShader.setUniformf("startAngle", startAngleRad);
        circleShader.setUniformf("sweepAngle", sweepAngleRad);
        ShaderUtils.drawQuads(x, y, size, size);
        circleShader.unload();
        GlStateManager.enableAlpha();
        GlStateManager.disableBlend();
    }

    static double clampRadius(double radius, double width, double height) {
        return Math.max(0.0, Math.min(radius, Math.min(width, height) * 0.5));
    }

    static void setupRoundedRectUniforms(double x, double y, double width, double height, double radius, ShaderUtils shader) {
        ScaledResolution sr = new ScaledResolution(mc);
        float sf = sr.getScaleFactor();
        shader.setUniformf("location", x * sf, (mc.displayHeight - (height * sf)) - (y * sf));
        shader.setUniformf("rectSize", width * sf, height * sf);
        shader.setUniformf("radius", radius * sf);
    }

    private static void drawFallbackRect(double x, double y, double width, double height, Color color) {
        float a = color.getAlpha() / 255f;
        float r = color.getRed() / 255f;
        float g = color.getGreen() / 255f;
        float b = color.getBlue() / 255f;
        GlStateManager.disableTexture2D();
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, 1, 0);
        GlStateManager.color(r, g, b, a);
        Tessellator t = Tessellator.getInstance();
        WorldRenderer wr = t.getWorldRenderer();
        wr.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION);
        wr.pos(x, y + height, 0).endVertex();
        wr.pos(x + width, y + height, 0).endVertex();
        wr.pos(x + width, y, 0).endVertex();
        wr.pos(x, y, 0).endVertex();
        t.draw();
        GlStateManager.disableBlend();
        GlStateManager.enableTexture2D();
    }

    protected static float zLevel;

    public static void drawGradientRect(double left, double top, double right, double bottom, int startColor, int endColor) {
        float f = (float) (startColor >> 24 & 255) / 255.0F;
        float f1 = (float) (startColor >> 16 & 255) / 255.0F;
        float f2 = (float) (startColor >> 8 & 255) / 255.0F;
        float f3 = (float) (startColor & 255) / 255.0F;
        float f4 = (float) (endColor >> 24 & 255) / 255.0F;
        float f5 = (float) (endColor >> 16 & 255) / 255.0F;
        float f6 = (float) (endColor >> 8 & 255) / 255.0F;
        float f7 = (float) (endColor & 255) / 255.0F;
        GlStateManager.disableTexture2D();
        GlStateManager.enableBlend();
        GlStateManager.disableAlpha();
        GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
        GlStateManager.shadeModel(7425);
        Tessellator tessellator = Tessellator.getInstance();
        WorldRenderer worldrenderer = tessellator.getWorldRenderer();
        worldrenderer.begin(7, DefaultVertexFormats.POSITION_COLOR);
        worldrenderer.pos(right, top, zLevel).color(f1, f2, f3, f).endVertex();
        worldrenderer.pos(left, top, zLevel).color(f1, f2, f3, f).endVertex();
        worldrenderer.pos(left, bottom, zLevel).color(f5, f6, f7, f4).endVertex();
        worldrenderer.pos(right, bottom, zLevel).color(f5, f6, f7, f4).endVertex();
        tessellator.draw();
        GlStateManager.shadeModel(7424);
        GlStateManager.disableBlend();
        GlStateManager.enableAlpha();
        GlStateManager.enableTexture2D();
    }
}