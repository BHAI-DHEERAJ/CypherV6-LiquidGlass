package keystrokesmod.module.impl.world;

import keystrokesmod.event.player.MoveInputEvent;
import keystrokesmod.event.player.PreMotionEvent;
import keystrokesmod.event.player.PreUpdateEvent;
import keystrokesmod.event.player.RotationEvent;
import keystrokesmod.event.player.SafeWalkEvent;
import keystrokesmod.event.player.SprintEvent;
import keystrokesmod.event.render.Render2DEvent;
import keystrokesmod.event.render.Render3DEvent;
import keystrokesmod.eventbus.annotations.EventListener;
import keystrokesmod.module.Module;
import keystrokesmod.module.impl.other.RotationHandler;
import keystrokesmod.module.impl.other.SlotHandler;
import keystrokesmod.module.impl.render.FreeLook;
import keystrokesmod.module.impl.world.scaffoldpro.BlockPlacementEngine;
import keystrokesmod.module.impl.world.scaffoldpro.BridgeMode;
import keystrokesmod.module.impl.world.scaffoldpro.PlacementTarget;
import keystrokesmod.module.impl.world.scaffoldpro.RotationController;
import keystrokesmod.module.impl.world.scaffoldpro.ScaffoldProHUD;
import keystrokesmod.module.impl.world.scaffoldpro.TowerController;
import keystrokesmod.module.impl.world.scaffoldpro.modes.BreezilyBridgeMode;
import keystrokesmod.module.impl.world.scaffoldpro.modes.DiagonalBridgeMode;
import keystrokesmod.module.impl.world.scaffoldpro.modes.DragClickBridgeMode;
import keystrokesmod.module.impl.world.scaffoldpro.modes.EagleBridgeMode;
import keystrokesmod.module.impl.world.scaffoldpro.modes.GodBridgeMode;
import keystrokesmod.module.impl.world.scaffoldpro.modes.MoonwalkBridgeMode;
import keystrokesmod.module.impl.world.scaffoldpro.modes.NormalBridgeMode;
import keystrokesmod.module.impl.world.scaffoldpro.modes.SpeedBridgeMode;
import keystrokesmod.module.impl.world.scaffoldpro.modes.TellyBridgeMode;
import keystrokesmod.module.impl.world.scaffoldpro.modes.WitchlyBridgeMode;
import keystrokesmod.module.setting.impl.ButtonSetting;
import keystrokesmod.module.setting.impl.ModeSetting;
import keystrokesmod.module.setting.impl.SliderSetting;
import keystrokesmod.utility.Utils;
import keystrokesmod.utility.interact.moveable.Moveable;
import keystrokesmod.utility.interact.moveable.MoveableManager;
import net.minecraft.client.gui.GuiChat;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.List;

/**
 * ScaffoldPro: Modular, feature-rich Minecraft 1.8.9 bridging module featuring
 * Server-Side & Client-Side Free Look modes, 10 distinct bridging techniques,
 * GCD-corrected rotations, 5 tower modes, smart placement prediction, and a
 * draggable Liquid Glass HUD.
 */
public class ScaffoldPro extends Module implements Moveable {
    // Operating Modes
    private final ModeSetting scaffoldMode = new ModeSetting("Scaffold Mode", new String[]{"Server-Side", "Client-Side"}, 0);

    // 10 Independent Bridging Mode Implementations
    private final List<BridgeMode> bridgeModes = Arrays.asList(
            new NormalBridgeMode(),
            new GodBridgeMode(),
            new TellyBridgeMode(),
            new BreezilyBridgeMode(),
            new WitchlyBridgeMode(),
            new MoonwalkBridgeMode(),
            new DiagonalBridgeMode(),
            new SpeedBridgeMode(),
            new EagleBridgeMode(),
            new DragClickBridgeMode()
    );
    private final ModeSetting bridgingStyle;

    // Rotation Settings
    private final ModeSetting rotationMode = new ModeSetting("Rotation Mode", RotationController.Mode.labels(), 0);
    private final SliderSetting rotationSpeed = new SliderSetting("Rotation Speed", 65, 5, 180, 1, "deg",
            () -> rotationMode.getInput() != RotationController.Mode.INSTANT.ordinal());
    private final SliderSetting customYaw = new SliderSetting("Custom Yaw", 180, -180, 180, 1, "deg",
            () -> rotationMode.getInput() == RotationController.Mode.CUSTOM.ordinal());
    private final SliderSetting customPitch = new SliderSetting("Custom Pitch", 82, -90, 90, 0.5, "deg",
            () -> rotationMode.getInput() == RotationController.Mode.CUSTOM.ordinal());
    private final ButtonSetting gcdCorrection = new ButtonSetting("Rotation Correction", true);
    private final ButtonSetting freeLook = new ButtonSetting("Free Look", true,
            () -> scaffoldMode.getInput() == 1);

    // Timing & Delay Settings
    private final SliderSetting placementDelay = new SliderSetting("Placement Delay", 35, 0, 250, 5, "ms");
    private final SliderSetting minDelay = new SliderSetting("Min Delay", 20, 0, 250, 5, "ms");
    private final SliderSetting maxDelay = new SliderSetting("Max Delay", 55, 0, 250, 5, "ms");

    // Movement & Assist Settings
    private final ButtonSetting sprint = new ButtonSetting("Sprint", false);
    private final ButtonSetting sneak = new ButtonSetting("Sneak", false);
    private final ButtonSetting eagle = new ButtonSetting("Eagle", true);
    private final ButtonSetting keepY = new ButtonSetting("Keep Y", false);
    private final SliderSetting expand = new SliderSetting("Expand", 0.0, 0.0, 3.0, 0.1, "b");
    private final ButtonSetting safeWalk = new ButtonSetting("Safe Walk", true);
    private final ButtonSetting downwardMode = new ButtonSetting("Downward Mode", false);

    // Tower Settings
    private final ButtonSetting tower = new ButtonSetting("Tower", false);
    private final ModeSetting towerMode = new ModeSetting("Tower Mode", TowerController.Mode.labels(), 0, tower::isToggled);
    private final SliderSetting towerSpeed = new SliderSetting("Tower Speed", 1.0, 0.5, 2.0, 0.05, "x",
            () -> tower.isToggled() && towerMode.getInput() != TowerController.Mode.JUMP.ordinal());
    private final SliderSetting towerJumpTiming = new SliderSetting("Tower Jump Timing", 1, 1, 10, 1, "t",
            () -> tower.isToggled() && (towerMode.getInput() == TowerController.Mode.WATCHDOG.ordinal()
                    || towerMode.getInput() == TowerController.Mode.JUMP.ordinal()
                    || towerMode.getInput() == TowerController.Mode.CUSTOM.ordinal()));
    private final SliderSetting towerHorizontal = new SliderSetting("Tower Motion XZ", 0.85, 0.0, 1.0, 0.05, "x", tower::isToggled);

    // Placement & Visual Settings
    private final ButtonSetting autoBlock = new ButtonSetting("Auto Block Selection", true);
    private final ButtonSetting swingHand = new ButtonSetting("Swing Hand", true);
    private final ButtonSetting silentSwing = new ButtonSetting("Silent Swing", false, swingHand::isToggled);
    private final ButtonSetting showHud = new ButtonSetting("Show HUD", true);
    private final ButtonSetting showBlockCounter = new ButtonSetting("Show Block Counter", true, showHud::isToggled);
    private final ButtonSetting showPreview = new ButtonSetting("Placement Preview", true);
    private final SliderSetting hudX = new SliderSetting("HUD X", 12, 0, 1920, 1, "px", showHud::isToggled);
    private final SliderSetting hudY = new SliderSetting("HUD Y", 210, 0, 1080, 1, "px", showHud::isToggled);

    // Subsystems
    private final BlockPlacementEngine placementEngine = new BlockPlacementEngine();
    private final RotationController rotationController = new RotationController();
    private final TowerController towerController = new TowerController();
    private final ScaffoldProHUD hud = new ScaffoldProHUD();

    private BridgeMode activeMode;
    private double startY = 0.0;
    private @Nullable PlacementTarget currentTarget = null;
    private int blocksRemaining = 0;

    public ScaffoldPro() {
        super("ScaffoldPro", category.world, "Advanced modular ScaffoldPro with 10 bridging styles, Free Look, tower modes, and Liquid Glass HUD.");

        String[] styleNames = new String[bridgeModes.size()];
        for (int i = 0; i < bridgeModes.size(); i++) {
            styleNames[i] = bridgeModes.get(i).getName();
        }
        this.bridgingStyle = new ModeSetting("Bridging Style", styleNames, 0);
        this.activeMode = bridgeModes.get(0);

        this.registerSetting(
                scaffoldMode, bridgingStyle,
                rotationMode, rotationSpeed, customYaw, customPitch, gcdCorrection, freeLook,
                placementDelay, minDelay, maxDelay,
                sprint, sneak, eagle, keepY, expand, safeWalk, downwardMode,
                tower, towerMode, towerSpeed, towerJumpTiming, towerHorizontal,
                autoBlock, swingHand, silentSwing,
                showHud, showBlockCounter, showPreview, hudX, hudY
        );
    }

    private BridgeMode getSelectedMode() {
        int idx = (int) bridgingStyle.getInput();
        if (idx < 0 || idx >= bridgeModes.size()) {
            idx = 0;
        }
        BridgeMode selected = bridgeModes.get(idx);
        if (selected != activeMode) {
            if (activeMode != null) {
                activeMode.onDisable();
            }
            activeMode = selected;
            activeMode.onEnable();
        }
        return activeMode;
    }

    private boolean isClientSideMode() {
        return scaffoldMode.getInput() == 1;
    }

    private boolean isFreeLookActive() {
        return (isClientSideMode() && freeLook.isToggled()) || FreeLook.isActive();
    }

    @Override
    public void onEnable() {
        placementEngine.reset();
        rotationController.reset();
        towerController.reset();
        currentTarget = null;
        if (Utils.nullCheck()) {
            startY = Math.floor(mc.thePlayer.posY);
            blocksRemaining = placementEngine.countHotbarBlocks();
        }
        getSelectedMode().onEnable();
        MoveableManager.register(this);
    }

    @Override
    public void onDisable() {
        MoveableManager.unregister(this);
        if (activeMode != null) {
            activeMode.onDisable();
        }
        SlotHandler.resetSlot();
        placementEngine.reset();
        rotationController.reset();
        towerController.reset();
        currentTarget = null;
    }

    @EventListener
    public void onPreUpdate(PreUpdateEvent event) {
        if (!Utils.nullCheck()) return;

        BridgeMode mode = getSelectedMode();
        mode.onTick();

        if (keepY.isToggled() && mc.thePlayer.onGround) {
            // Track initial ground Y when starting Keep Y; allow stepping up cleanly
            if (mc.thePlayer.posY < startY || startY <= 0.0) {
                startY = Math.floor(mc.thePlayer.posY);
            }
        } else if (!keepY.isToggled()) {
            startY = Math.floor(mc.thePlayer.posY);
        }

        blocksRemaining = placementEngine.countHotbarBlocks();
        if (blocksRemaining <= 0) {
            currentTarget = null;
            return;
        }

        if (!placementEngine.selectBlockSlot(autoBlock.isToggled())) {
            currentTarget = null;
            return;
        }

        currentTarget = placementEngine.findTarget(
                startY,
                keepY.isToggled(),
                downwardMode.isToggled(),
                expand.getInput(),
                true,
                mode.preferDiagonal()
        );

        if (currentTarget != null && mode.canPlaceNow()) {
            double mult = mode.getDelayMultiplier();
            double baseD = placementDelay.getInput() * mult;
            double minD = minDelay.getInput() * mult;
            double maxD = maxDelay.getInput() * mult;
            if (placementEngine.canAttemptPlace(minD, maxD)) {
                placementEngine.place(
                        currentTarget,
                        swingHand.isToggled(),
                        silentSwing.isToggled(),
                        baseD,
                        minD,
                        maxD
                );
            }
        }
    }

    @EventListener
    public void onRotation(@NotNull RotationEvent event) {
        if (!Utils.nullCheck() || blocksRemaining <= 0) return;

        BridgeMode mode = getSelectedMode();
        RotationController.Mode rotMode = getRotationMode();

        rotationController.apply(
                event,
                rotMode,
                currentTarget,
                mode.getYawOffset(),
                mode.getPitchHint(),
                !isClientSideMode(),
                isFreeLookActive(),
                (float) rotationSpeed.getInput(),
                (float) customYaw.getInput(),
                (float) customPitch.getInput(),
                gcdCorrection.isToggled(),
                RotationHandler.MoveFix.Silent
        );
    }

    @EventListener
    public void onMoveInput(@NotNull MoveInputEvent event) {
        if (!Utils.nullCheck()) return;
        BridgeMode mode = getSelectedMode();
        mode.onMoveInput(event, sprint.isToggled(), sneak.isToggled(), eagle.isToggled());
    }

    @EventListener
    public void onPreMotion(PreMotionEvent event) {
        if (!Utils.nullCheck()) return;
        BridgeMode mode = getSelectedMode();
        mode.onPreMotion(event);

        if (tower.isToggled()) {
            TowerController.Mode tMode = getTowerMode();
            towerController.onPreMotion(
                    event,
                    tMode,
                    towerSpeed.getInput(),
                    (int) Math.round(towerJumpTiming.getInput()),
                    towerHorizontal.getInput(),
                    blocksRemaining > 0
            );
        }
    }

    @EventListener
    public void onSprint(@NotNull SprintEvent event) {
        if (!Utils.nullCheck()) return;
        BridgeMode mode = getSelectedMode();
        if (!mode.allowSprint(sprint.isToggled())) {
            event.setSprint(false);
        }
    }

    @EventListener
    public void onSafeWalk(@NotNull SafeWalkEvent event) {
        if (safeWalk.isToggled() && Utils.nullCheck() && mc.thePlayer.onGround) {
            event.setSafeWalk(true);
        }
    }

    @EventListener
    public void onRender2D(Render2DEvent event) {
        if (!Utils.nullCheck() || !showHud.isToggled() || mc.currentScreen instanceof GuiChat) {
            return;
        }
        render();
    }

    @EventListener
    public void onRender3D(Render3DEvent event) {
        if (!Utils.nullCheck() || !showPreview.isToggled()) return;
        hud.render3DPreview(currentTarget, placementEngine.getPredictedNextPos());
    }

    private RotationController.Mode getRotationMode() {
        RotationController.Mode[] modes = RotationController.Mode.values();
        int idx = (int) rotationMode.getInput();
        return (idx >= 0 && idx < modes.length) ? modes[idx] : RotationController.Mode.SILENT;
    }

    private TowerController.Mode getTowerMode() {
        TowerController.Mode[] modes = TowerController.Mode.values();
        int idx = (int) towerMode.getInput();
        return (idx >= 0 && idx < modes.length) ? modes[idx] : TowerController.Mode.VANILLA;
    }

    @Override
    public String getInfo() {
        return getSelectedMode().getName();
    }

    // ---- Moveable HUD Support ----

    @Override
    public void render() {
        if (!Utils.nullCheck() || !showHud.isToggled()) return;
        hud.render2D(
                (float) hudX.getInput(),
                (float) hudY.getInput(),
                getSelectedMode().getName(),
                getRotationMode().label,
                blocksRemaining,
                placementEngine.getPlacementsCount(),
                showBlockCounter.isToggled(),
                currentTarget != null,
                blocksRemaining <= 8
        );
    }

    @Override
    public int getMinX() { return hud.getMinX(); }
    @Override
    public int getMaxX() { return hud.getMaxX(); }
    @Override
    public int getMinY() { return hud.getMinY(); }
    @Override
    public int getMaxY() { return hud.getMaxY(); }

    @Override
    public void moveX(int amount) {
        hudX.setValue(Math.max(0, hudX.getInput() + amount));
    }

    @Override
    public void moveY(int amount) {
        hudY.setValue(Math.max(0, hudY.getInput() + amount));
    }
}
