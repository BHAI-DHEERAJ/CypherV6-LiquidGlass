package keystrokesmod.module.impl.player;

import keystrokesmod.eventbus.annotations.EventListener;
import keystrokesmod.event.client.PreTickEvent;
import keystrokesmod.module.Module;
import keystrokesmod.module.ModuleManager;
import keystrokesmod.module.setting.impl.ButtonSetting;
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

    private static boolean armed = false;
    private static long armedAt = 0L;

    public AutoContainer() {
        super("AutoContainer", category.player,
                "Left-click a container while holding an item to open it, deposit the held stack, and close.");
        this.registerSetting(chestsOnly, autoClose);
    }

    @Override
    public void onDisable() {
        reset();
    }

    private static void reset() {
        armed = false;
        armedAt = 0L;
    }

    /**
     * Called from MixinMinecraft at the head of clickMouse, with the same
     * objectMouseOver that vanilla is about to act on.
     *
     * @return true when the click was consumed to activate the container.
     */
    public static boolean onLeftClick() {
        if (ModuleManager.autoContainer == null || !ModuleManager.autoContainer.isEnabled()) {
            return false;
        }
        if (mc == null || mc.thePlayer == null || mc.theWorld == null || mc.currentScreen != null) {
            return false;
        }

        ItemStack held = mc.thePlayer.getHeldItem();
        if (held == null || held.stackSize <= 0) {
            return false;
        }

        MovingObjectPosition hit = mc.objectMouseOver;
        if (hit == null || hit.typeOfHit != MovingObjectPosition.MovingObjectType.BLOCK) {
            return false;
        }

        Block block = mc.theWorld.getBlockState(hit.getBlockPos()).getBlock();
        if (!isTargetContainer(block, ModuleManager.autoContainer.chestsOnly.isToggled())) {
            return false;
        }

        boolean opened = mc.playerController.onPlayerRightClick(
                mc.thePlayer, mc.theWorld, held, hit.getBlockPos(), hit.sideHit, hit.hitVec);
        if (!opened) {
            return false;
        }

        armed = true;
        armedAt = System.currentTimeMillis();
        return true;
    }

    /**
     * Called from MixinNetHandlerPlayClient at the return of handleOpenWindow,
     * after the server window id has been assigned to openContainer.
     */
    public static void onContainerOpened() {
        if (!armed) {
            return;
        }
        armed = false;

        if (ModuleManager.autoContainer == null || !ModuleManager.autoContainer.isEnabled()) {
            return;
        }
        if (mc == null || mc.thePlayer == null || !(mc.currentScreen instanceof GuiContainer)) {
            return;
        }

        Container container = mc.thePlayer.openContainer;
        if (container == null || container == mc.thePlayer.inventoryContainer) {
            return;
        }

        int slotId = findHotbarSlot(container, mc.thePlayer.inventory.currentItem);
        if (slotId < 0) {
            return;
        }

        // ClickType 1 is shift-click: vanilla transfers the entire hotbar stack
        // into the container, then the server confirms the transaction.
        mc.playerController.windowClick(container.windowId, slotId, 0, 1, mc.thePlayer);
        if (ModuleManager.autoContainer.autoClose.isToggled()) {
            mc.thePlayer.closeScreen();
        }
    }

    private static boolean isTargetContainer(Block block, boolean chestsOnly) {
        if (chestsOnly) {
            return block instanceof BlockChest || block instanceof BlockEnderChest;
        }
        return BlockUtils.isInteractable(block);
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

    @EventListener
    public void onPreTick(PreTickEvent event) {
        if (armed && System.currentTimeMillis() - armedAt > 1000L) {
            reset();
        }
    }
}
