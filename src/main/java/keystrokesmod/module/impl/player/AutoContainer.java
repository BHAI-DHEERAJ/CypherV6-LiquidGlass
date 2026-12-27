package keystrokesmod.module.impl.player;

import keystrokesmod.eventbus.annotations.EventListener;
import keystrokesmod.event.client.PreTickEvent;
import keystrokesmod.module.Module;
import keystrokesmod.module.ModuleManager;
import keystrokesmod.module.setting.impl.ButtonSetting;
import keystrokesmod.module.setting.impl.SliderSetting;
import keystrokesmod.utility.BlockUtils;
import net.minecraft.block.Block;
import net.minecraft.block.BlockChest;
import net.minecraft.block.BlockEnderChest;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraft.util.MovingObjectPosition;

public class AutoContainer extends Module {
    private final ButtonSetting chestsOnly = new ButtonSetting("Chests only", false);
    private final ButtonSetting autoClose = new ButtonSetting("Auto close", true);
    private final SliderSetting delay = new SliderSetting("Delay", 50, 0, 300, 10, "ms");

    private static long cancelClickUntil = 0L;
    private static boolean armed = false;
    private static long armedAt = 0L;
    private static int lastHandledWindowId = -1;

    public AutoContainer() {
        super("AutoContainer", category.player,
                "Left-click a container while holding an item to open it and deposit the held stack.");
        this.registerSetting(chestsOnly, autoClose, delay);
    }

    @Override
    public void onDisable() {
        reset();
    }

    private static void reset() {
        cancelClickUntil = 0L;
        armed = false;
        armedAt = 0L;
        lastHandledWindowId = -1;
    }

    /** Called from MixinMinecraft on a raw left-button press, before clickMouse runs. */
    public static void onLeftMousePress() {
        if (ModuleManager.autoContainer == null || !ModuleManager.autoContainer.isEnabled()) {
            return;
        }
        if (mc == null || mc.thePlayer == null || mc.theWorld == null || mc.currentScreen != null) {
            return;
        }

        ItemStack held = mc.thePlayer.getHeldItem();
        if (held == null || held.stackSize <= 0) {
            return;
        }

        MovingObjectPosition hit = mc.objectMouseOver;
        if (hit == null || hit.typeOfHit != MovingObjectPosition.MovingObjectType.BLOCK) {
            return;
        }

        Block block = mc.theWorld.getBlockState(hit.getBlockPos()).getBlock();
        if (!isTargetContainer(block, ModuleManager.autoContainer.chestsOnly.isToggled())) {
            return;
        }

        boolean opened = mc.playerController.onPlayerRightClick(
                mc.thePlayer, mc.theWorld, held, hit.getBlockPos(), hit.sideHit, hit.hitVec);
        if (!opened) {
            return;
        }

        cancelClickUntil = System.currentTimeMillis() + 60L;
        armed = true;
        armedAt = System.currentTimeMillis();
        lastHandledWindowId = -1;
    }

    /** Consumes the left click that opened the container so it neither attacks nor digs. */
    public static boolean cancelClickMouse() {
        if (cancelClickUntil == 0L || System.currentTimeMillis() > cancelClickUntil) {
            return false;
        }
        cancelClickUntil = 0L;
        return true;
    }

    private static boolean isTargetContainer(Block block, boolean chestsOnly) {
        if (chestsOnly) {
            return block instanceof BlockChest || block instanceof BlockEnderChest;
        }
        return BlockUtils.isInteractable(block);
    }

    @EventListener
    public void onPreTick(PreTickEvent event) {
        if (!armed || mc == null || mc.thePlayer == null) {
            return;
        }

        Container container = mc.thePlayer.openContainer;
        if (container == null || container == mc.thePlayer.inventoryContainer
                || !(mc.currentScreen instanceof GuiContainer)) {
            return;
        }

        if (System.currentTimeMillis() - armedAt < delay.getInput()) {
            return;
        }

        if (lastHandledWindowId == container.windowId) {
            return;
        }

        int slotId = findHotbarSlot(container, mc.thePlayer.inventory.currentItem);
        if (slotId < 0) {
            armed = false;
            return;
        }

        lastHandledWindowId = container.windowId;
        armed = false;

        // ClickType 1 is shift-click: vanilla transfers the whole stack into the container.
        mc.playerController.windowClick(container.windowId, slotId, 0, 1, mc.thePlayer);
        if (autoClose.isToggled()) {
            mc.thePlayer.closeScreen();
        }
    }

    private static int findHotbarSlot(Container container, int currentItem) {
        for (int i = 0; i < container.inventorySlots.size(); i++) {
            Slot slot = container.inventorySlots.get(i);
            if (slot.inventory == mc.thePlayer.inventory && slot.getSlotIndex() == currentItem) {
                return i;
            }
        }
        return -1;
    }
}
