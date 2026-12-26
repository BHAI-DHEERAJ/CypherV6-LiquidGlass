package keystrokesmod.module.impl.world.scaffoldpro;

import keystrokesmod.utility.Utils;
import keystrokesmod.utility.font.FontManager;
import keystrokesmod.utility.render.AnimationEngine;
import keystrokesmod.utility.render.Glass;
import keystrokesmod.utility.render.RRectUtils;
import keystrokesmod.utility.render.RenderUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.util.BlockPos;
import org.jetbrains.annotations.Nullable;

import java.awt.Color;

/**
 * Clean Liquid Glass HUD and optional 3D block-placement preview for ScaffoldPro.
 */
public final class ScaffoldProHUD {
    private static final Minecraft mc = Minecraft.getMinecraft();

    private float smoothBlocks = 0f;
    private int lastMinX, lastMinY, lastMaxX, lastMaxY;

    public int getMinX() { return lastMinX; }
    public int getMinY() { return lastMinY; }
    public int getMaxX() { return lastMaxX; }
    public int getMaxY() { return lastMaxY; }

    public void render2D(float x,
                         float y,
                         String bridgeModeName,
                         String rotationModeName,
                         int blocksRemaining,
                         int placedCount,
                         boolean showBlockCounter,
                         boolean hasValidTarget,
                         boolean runningOut) {
        if (!Utils.nullCheck()) return;
        AnimationEngine.updateFrame();

        smoothBlocks = AnimationEngine.damp(smoothBlocks, blocksRemaining, 10f);

        String statusLabel = runningOut ? "LOW BLOCKS" : (hasValidTarget ? "BRIDGING" : "READY");
        Color statusColor = runningOut
                ? new Color(255, 105, 97)
                : (hasValidTarget ? new Color(76, 217, 100) : new Color(110, 185, 255));

        String line1 = "ScaffoldPro  \u2022  " + bridgeModeName;
        String line2 = "Rot: " + rotationModeName + "  |  Placed: " + placedCount;
        String line3 = showBlockCounter ? ("Blocks: " + Math.round(smoothBlocks)) : "";

        float padX = 10f;
        float padY = 7f;
        float w1 = (float) FontManager.productSans16.width(line1) + 12f;
        float w2 = (float) FontManager.productSans16.width(line2);
        float w3 = showBlockCounter ? (float) FontManager.productSans16.width(line3) : 0f;
        float panelW = Math.max(150f, Math.max(w1, Math.max(w2, w3)) + padX * 2f);
        float lineH = (float) FontManager.productSans16.height() + 3f;
        float panelH = padY * 2f + lineH * (showBlockCounter ? 3f : 2f) + 6f;
        float radius = 8f;

        Color bg = new Color(16, 18, 25, 178);
        RRectUtils.drawSmoothShadow(x, y + 1.5f, panelW, panelH, radius, 6.0, new Color(0, 0, 0, 90));
        if (Glass.glassEnabled()) {
            RRectUtils.drawGlassPanel(x, y, panelW, panelH, radius, bg,
                    Glass.withAlpha(statusColor, hasValidTarget ? 180 : 90),
                    Glass.glassIntensity());
        } else {
            RRectUtils.drawRoundOutline(x, y, panelW, panelH, radius, 1.0, bg,
                    Glass.withAlpha(statusColor, 140));
        }

        // Status indicator dot
        RRectUtils.drawCircle(x + padX + 3f, y + padY + lineH * 0.4f, 3.0f, statusColor);

        float ty = y + padY;
        FontManager.productSans16.drawString(line1, x + padX + 10f, ty, new Color(242, 244, 248).getRGB());
        ty += lineH;
        FontManager.productSans16.drawString(line2, x + padX, ty, new Color(175, 182, 198).getRGB());
        ty += lineH;
        if (showBlockCounter) {
            FontManager.productSans16.drawString(line3, x + padX, ty,
                    runningOut ? new Color(255, 120, 110).getRGB() : new Color(220, 228, 242).getRGB());
            ty += lineH;
        }

        // Compact block fill bar
        float barW = panelW - padX * 2f;
        float barH = 2.5f;
        float barY = y + panelH - padY - 1f;
        float fillPct = Math.max(0f, Math.min(1f, blocksRemaining / 64.0f));
        RRectUtils.drawRound(x + padX, barY, barW, barH, 1.25f, new Color(255, 255, 255, 30));
        if (fillPct > 0.01f) {
            RRectUtils.drawRound(x + padX, barY, Math.max(barH, barW * fillPct), barH, 1.25f, statusColor);
        }

        this.lastMinX = Math.round(x);
        this.lastMinY = Math.round(y);
        this.lastMaxX = Math.round(x + panelW);
        this.lastMaxY = Math.round(y + panelH);
    }

    public void render3DPreview(@Nullable PlacementTarget target, @Nullable BlockPos predictedNext) {
        if (!Utils.nullCheck()) return;

        if (target != null) {
            int color = new Color(90, 195, 255, 115).getRGB();
            RenderUtils.renderBlock(target.getTargetPos(), color, true, true);
        }
        if (predictedNext != null && (target == null || !predictedNext.equals(target.getTargetPos()))) {
            int ghostColor = new Color(255, 255, 255, 55).getRGB();
            RenderUtils.renderBlock(predictedNext, ghostColor, true, false);
        }
    }
}
