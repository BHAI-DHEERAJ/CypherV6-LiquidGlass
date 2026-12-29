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
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.Vec3;

import java.util.Random;

public class AutoContainer extends Module {
    private final ButtonSetting chestsOnly = new ButtonSetting("Chests only", false);
    private final ButtonSetting autoClose = new ButtonSetting("Auto close", true);
    
    // Timing settings to make it look realistic
    private final SliderSetting openDelay = new SliderSetting("Open delay", 100, 0, 500, 10, "ms");
    private final SliderSetting depositDelay = new SliderSetting("Deposit delay", 150, 0, 500, 10, "ms");
    private final SliderSetting closeDelay = new SliderSetting("Close delay", 200, 0, 1000, 10, "ms");
    private final ButtonSetting randomizeDelay = new ButtonSetting("Randomize delay", true, "Add ±20% random variation to delays");

    private static boolean armed = false;
    private static long armedAt = 0L;
    private static BlockPos targetPos = null;
    private static EnumFacing targetSide = null;
    private static Vec3 targetHitVec = null;
    
    private enum State {
        IDLE,
        WAITING_TO_OPEN,
        WAITING_TO_DEPOSIT,
        WAITING_TO_CLOSE,
        DONE
    }
    
    private static State currentState = State.IDLE;
    private static long stateStartTime = 0L;
    private static long openDelayMs = 0L;
    private static long depositDelayMs = 0L;
    private static long closeDelayMs = 0L;
    
    private static final Random random = new Random();

    public AutoContainer() {
        super("AutoContainer", category.player,
                "Left-click a container while holding an item to open it, deposit the held stack, and close.");
        this.registerSetting(chestsOnly, autoClose, openDelay, depositDelay, closeDelay, randomizeDelay);
    }

    @Override
    public void onDisable() {
        reset();
    }

    private static void reset() {
        armed = false;
        armedAt = 0L;
        targetPos = null;
        targetSide = null;
        targetHitVec = null;
        currentState = State.IDLE;
        stateStartTime = 0L;
    }
    
    private static long getDelayWithRandomization(long baseDelay) {
        if (ModuleManager.autoContainer != null && ModuleManager.autoContainer.randomizeDelay.isToggled()) {
            // Add ±20% random variation
            double variation = (random.nextDouble() * 0.4) - 0.2; // -0.2 to +0.2
            return (long) (baseDelay * (1.0 + variation));
        }
        return baseDelay;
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
        if (currentState != State.IDLE) {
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

        // Store target info for later
        targetPos = hit.getBlockPos();
        targetSide = hit.sideHit;
        targetHitVec = hit.hitVec;
        
        // Calculate delays with randomization
        openDelayMs = getDelayWithRandomization((long) ModuleManager.autoContainer.openDelay.getInput());
        depositDelayMs = getDelayWithRandomization((long) ModuleManager.autoContainer.depositDelay.getInput());
        closeDelayMs = getDelayWithRandomization((long) ModuleManager.autoContainer.closeDelay.getInput());
        
        // Start the state machine
        currentState = State.WAITING_TO_OPEN;
        stateStartTime = System.currentTimeMillis();
        armed = true;
        armedAt = stateStartTime;
        
        return true;
    }

    /**
     * Called from MixinNetHandlerPlayClient at the return of handleOpenWindow,
     * after the server window id has been assigned to openContainer.
     */
    public static void onContainerOpened() {
        if (currentState != State.WAITING_TO_OPEN) {
            return;
        }
        
        if (ModuleManager.autoContainer == null || !ModuleManager.autoContainer.isEnabled()) {
            reset();
            return;
        }
        if (mc == null || mc.thePlayer == null || !(mc.currentScreen instanceof GuiContainer)) {
            reset();
            return;
        }

        // Move to deposit state
        currentState = State.WAITING_TO_DEPOSIT;
        stateStartTime = System.currentTimeMillis();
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
        if (mc == null || mc.thePlayer == null || mc.theWorld == null) {
            reset();
            return;
        }
        
        long now = System.currentTimeMillis();
        long elapsed = now - stateStartTime;
        
        switch (currentState) {
            case WAITING_TO_OPEN:
                if (elapsed >= openDelayMs) {
                    // Time to open the container
                    if (targetPos != null && targetSide != null && targetHitVec != null) {
                        ItemStack held = mc.thePlayer.getHeldItem();
                        if (held != null) {
                            mc.playerController.onPlayerRightClick(
                                    mc.thePlayer, mc.theWorld, held, targetPos, targetSide, targetHitVec);
                        }
                    }
                }
                // Timeout after 1 second
                if (now - armedAt > 1000L) {
                    reset();
                }
                break;
                
            case WAITING_TO_DEPOSIT:
                if (elapsed >= depositDelayMs && mc.currentScreen instanceof GuiContainer) {
                    Container container = mc.thePlayer.openContainer;
                    if (container != null && container != mc.thePlayer.inventoryContainer) {
                        int slotId = findHotbarSlot(container, mc.thePlayer.inventory.currentItem);
                        if (slotId >= 0) {
                            // ClickType 1 is shift-click: vanilla transfers the entire hotbar stack
                            // into the container, then the server confirms the transaction.
                            mc.playerController.windowClick(container.windowId, slotId, 0, 1, mc.thePlayer);
                            currentState = State.WAITING_TO_CLOSE;
                            stateStartTime = now;
                        } else {
                            reset();
                        }
                    } else {
                        reset();
                    }
                }
                // Timeout after 2 seconds
                if (now - stateStartTime > 2000L) {
                    reset();
                }
                break;
                
            case WAITING_TO_CLOSE:
                if (elapsed >= closeDelayMs) {
                    if (autoClose.isToggled()) {
                        mc.thePlayer.closeScreen();
                    }
                    currentState = State.DONE;
                }
                // Timeout after 2 seconds
                if (now - stateStartTime > 2000L) {
                    reset();
                }
                break;
                
            case DONE:
                reset();
                break;
                
            case IDLE:
            default:
                break;
        }
    }
}
