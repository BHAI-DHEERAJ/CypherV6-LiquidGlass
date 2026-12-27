package keystrokesmod.module.impl.legit;

import keystrokesmod.event.player.PreAttackEvent;
import keystrokesmod.event.player.PreUpdateEvent;
import keystrokesmod.eventbus.annotations.EventListener;
import keystrokesmod.module.Module;
import keystrokesmod.module.impl.world.AntiBot;
import keystrokesmod.module.setting.impl.ButtonSetting;
import keystrokesmod.module.setting.impl.DescriptionSetting;
import keystrokesmod.module.setting.impl.ModeSetting;
import keystrokesmod.module.setting.impl.SliderSetting;
import keystrokesmod.utility.Utils;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.network.play.client.C0BPacketEntityAction;
import org.jetbrains.annotations.NotNull;

import java.util.concurrent.ThreadLocalRandom;

public class WTap extends Module {
    private final ModeSetting mode = new ModeSetting("Mode", new String[]{"W-Tap", "S-Tap", "Packet", "W+S"}, 0);
    private final SliderSetting delayMs = new SliderSetting("Release Delay", 60, 20, 300, 10, "ms");
    private final SliderSetting holdMs = new SliderSetting("Hold", 80, 20, 300, 10, "ms");
    private final SliderSetting chance = new SliderSetting("Chance", 100, 0, 100, 1, "%");
    private final SliderSetting range = new SliderSetting("Range", 6.0, 1.0, 8.0, 0.1);
    private final ButtonSetting onlyPlayers = new ButtonSetting("Only Players", true);
    private final ButtonSetting onlySprinting = new ButtonSetting("Only Sprinting", true);
    private final ButtonSetting onlyMoving = new ButtonSetting("Only Moving", true);
    private final ButtonSetting onlyGround = new ButtonSetting("Only On Ground", false);
    private final ButtonSetting noLiquid = new ButtonSetting("No Liquid", true);

    private long releaseUntil;
    private long holdUntil;
    private boolean forwardSuppressed;
    private boolean backPressed;
    private boolean pendingReSprint;

    public WTap() {
        super("WTap", category.combat, "Resets sprint after hit for extra knockback.");
        this.registerSetting(new DescriptionSetting("Sprint reset on hit."));
        this.registerSetting(mode, delayMs, holdMs, chance, range, onlyPlayers, onlySprinting, onlyMoving, onlyGround, noLiquid);
    }

    @Override
    public void onEnable() {
        resetState();
    }

    @Override
    public void onDisable() {
        resetState();
    }

    @Override
    public String getInfo() {
        return mode.getSelected();
    }

    @EventListener
    public void onAttack(@NotNull PreAttackEvent event) {
        if (!canTrigger(event.getEntity())) return;
        if (ThreadLocalRandom.current().nextDouble(0, 100) > chance.getInput()) return;

        final int m = (int) mode.getInput();
        final long now = System.currentTimeMillis();
        final long hold = (long) holdMs.getInput();

        if (m == 2) {
            // Packet mode: server-side sprint reset without messing with movement keys.
            if (mc.thePlayer.isSprinting()) {
                mc.thePlayer.sendQueue.addToSendQueue(new C0BPacketEntityAction(mc.thePlayer, C0BPacketEntityAction.Action.STOP_SPRINTING));
                mc.thePlayer.setSprinting(false);
                pendingReSprint = true;
                releaseUntil = now + (long) delayMs.getInput();
            }
            return;
        }

        // Key-based modes.
        mc.thePlayer.setSprinting(false);
        releaseUntil = now + hold;

        if (m == 0 || m == 3) { // W-Tap / W+S
            suppressForward();
        }
        if (m == 1 || m == 3) { // S-Tap / W+S
            pressBack();
            holdUntil = now + hold;
        }
    }

    @EventListener
    public void onPreUpdate(PreUpdateEvent event) {
        if (!Utils.nullCheck()) {
            resetState();
            return;
        }

        final long now = System.currentTimeMillis();

        if (pendingReSprint && now >= releaseUntil) {
            pendingReSprint = false;
            if (canSprintNow()) {
                mc.thePlayer.setSprinting(true);
                mc.thePlayer.sendQueue.addToSendQueue(new C0BPacketEntityAction(mc.thePlayer, C0BPacketEntityAction.Action.START_SPRINTING));
            }
        }

        if (forwardSuppressed && now >= releaseUntil) {
            restoreForward();
            if (canSprintNow() && mc.gameSettings.keyBindForward.isKeyDown()) {
                mc.thePlayer.setSprinting(true);
            }
        }

        if (backPressed && now >= holdUntil) {
            restoreBack();
        }
    }

    private boolean canTrigger(Entity target) {
        if (!Utils.nullCheck() || target == null) return false;
        if (onlyPlayers.isToggled() && !(target instanceof EntityPlayer)) return false;
        if (target instanceof EntityPlayer && AntiBot.isBot(target)) return false;
        if (onlySprinting.isToggled() && !mc.thePlayer.isSprinting()) return false;
        if (onlyMoving.isToggled() && !Utils.isMoving()) return false;
        if (onlyGround.isToggled() && !mc.thePlayer.onGround) return false;
        if (noLiquid.isToggled() && (mc.thePlayer.isInWater() || mc.thePlayer.isInLava())) return false;
        if (mc.thePlayer.getDistanceToEntity(target) > range.getInput()) return false;
        return true;
    }

    private boolean canSprintNow() {
        return Utils.nullCheck()
                && mc.gameSettings.keyBindForward.isKeyDown()
                && !mc.thePlayer.isCollidedHorizontally
                && !mc.thePlayer.isSneaking()
                && !mc.thePlayer.isUsingItem()
                && (mc.thePlayer.getFoodStats().getFoodLevel() > 6.0F || mc.thePlayer.capabilities.allowFlying)
                && !mc.thePlayer.isInWater()
                && !mc.thePlayer.isInLava();
    }

    private void suppressForward() {
        forwardSuppressed = true;
        KeyBinding.setKeyBindState(mc.gameSettings.keyBindForward.getKeyCode(), false);
    }

    private void restoreForward() {
        if (!forwardSuppressed) return;
        forwardSuppressed = false;
        // Restore to actual physical key state.
        int key = mc.gameSettings.keyBindForward.getKeyCode();
        KeyBinding.setKeyBindState(key, org.lwjgl.input.Keyboard.isKeyDown(key));
    }

    private void pressBack() {
        backPressed = true;
        KeyBinding.setKeyBindState(mc.gameSettings.keyBindBack.getKeyCode(), true);
    }

    private void restoreBack() {
        if (!backPressed) return;
        backPressed = false;
        int key = mc.gameSettings.keyBindBack.getKeyCode();
        KeyBinding.setKeyBindState(key, org.lwjgl.input.Keyboard.isKeyDown(key));
    }

    private void resetState() {
        if (forwardSuppressed) {
            forwardSuppressed = false;
            if (mc.gameSettings != null) {
                int key = mc.gameSettings.keyBindForward.getKeyCode();
                KeyBinding.setKeyBindState(key, org.lwjgl.input.Keyboard.isKeyDown(key));
            }
        }
        if (backPressed) {
            backPressed = false;
            if (mc.gameSettings != null) {
                int key = mc.gameSettings.keyBindBack.getKeyCode();
                KeyBinding.setKeyBindState(key, org.lwjgl.input.Keyboard.isKeyDown(key));
            }
        }
        pendingReSprint = false;
        releaseUntil = 0;
        holdUntil = 0;
    }
}
