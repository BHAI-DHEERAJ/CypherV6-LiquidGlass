package keystrokesmod.module.impl.client;

import keystrokesmod.Client;
import keystrokesmod.clickgui.ClickGui;
import keystrokesmod.module.Module;
import keystrokesmod.module.setting.impl.ButtonSetting;
import keystrokesmod.module.setting.impl.ModeSetting;
import keystrokesmod.module.setting.impl.SliderSetting;
import keystrokesmod.utility.Theme;
import keystrokesmod.utility.Utils;

public class Gui extends Module {
    public static ButtonSetting removePlayerModel, resetPosition, translucentBackground, removeWatermark, rainBowOutlines, toolTip, autoArrange;
    public static ButtonSetting glass, shadows, animations;
    public static SliderSetting cornerRadius;
    public static SliderSetting glassIntensity;
    public static SliderSetting blurIntensity;
    public static SliderSetting animationSpeed;
    public static SliderSetting shadowIntensity;
    public static SliderSetting backgroundOpacity;
    public static SliderSetting uiScale;
    public static ModeSetting renderQuality;
    public static ModeSetting font;
    public static ModeSetting theme;

    public Gui() {
        super("Gui", Module.category.trash, 54);
        this.registerSetting(rainBowOutlines = new ButtonSetting("Accent outline", true,
                "Tints the outline of an open or hovered ClickGUI category. Off leaves it white."));
        this.registerSetting(removePlayerModel = new ButtonSetting("Remove player model", false));
        this.registerSetting(removeWatermark = new ButtonSetting("Remove watermark", false));
        this.registerSetting(translucentBackground = new ButtonSetting("Translucent background", true));
        this.registerSetting(autoArrange = new ButtonSetting("Auto arrange", true));
        this.registerSetting(toolTip = new ButtonSetting("Tool tip", true));

        // Unified Liquid Glass design system controls
        this.registerSetting(glass = new ButtonSetting("Glass", true,
                "Enable iOS-inspired Liquid Glass panels with specular highlights and optional blur."));
        this.registerSetting(glassIntensity = new SliderSetting("Glass intensity", 75, 0, 100, 5, "%"));
        this.registerSetting(blurIntensity = new SliderSetting("Blur intensity", 8, 2, 16, 1, "px"));
        this.registerSetting(shadows = new ButtonSetting("Shadows", true,
                "Draw soft SDF drop shadows under panels and HUD cards."));
        this.registerSetting(shadowIntensity = new SliderSetting("Shadow intensity", 60, 0, 100, 5, "%"));
        this.registerSetting(animations = new ButtonSetting("Animations", true,
                "Animate hovers, toggles, expansions, and HUD transitions smoothly."));
        this.registerSetting(animationSpeed = new SliderSetting("Animation speed", 1.0, 0.4, 2.5, 0.1, "x"));
        this.registerSetting(cornerRadius = new SliderSetting("Corner radius", 10, 4, 20, 1, "px"));
        this.registerSetting(backgroundOpacity = new SliderSetting("Background opacity", 68, 20, 95, 5, "%"));
        this.registerSetting(uiScale = new SliderSetting("UI scale", 1.0, 0.75, 1.5, 0.05, "x"));
        this.registerSetting(renderQuality = new ModeSetting("Render quality", new String[]{"Low", "Balanced", "High"}, 2));
        this.registerSetting(resetPosition = new ButtonSetting("Reset position", ClickGui::resetPosition));
        this.registerSetting(font = new ModeSetting("Font", new String[]{"Minecraft", "Product Sans", "Tenacity", "Poppins", "Poppins Medium"}, 1));
        this.registerSetting(theme = new ModeSetting("Theme", Theme.themes, 0, "Liquid glass is the default."));
    }

    public static int getColor() {
        return Theme.getGradient((int) theme.getInput(), 12);
    }

    public static int getQualityIndex() {
        try {
            return renderQuality != null ? (int) renderQuality.getInput() : 2;
        } catch (NullPointerException ignored) {
            return 2;
        }
    }

    public void onEnable() {
        if (Utils.nullCheck() && mc.currentScreen != Client.clickGui) {
            mc.displayGuiScreen(Client.clickGui);
            Client.clickGui.initMain();
        }
        this.disable();
    }
}
