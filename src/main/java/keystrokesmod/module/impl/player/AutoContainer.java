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
import net.minecraft.network.play.client.C0EPacketClickWindow;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.Vec3;

import java.util.Random;

public class AutoContainer extends Module {
    private final ButtonSetting chestsOnly = new ButtonSetting("Chests only", false);
    private final ButtonSetting autoClose = new ButtonSetting("Auto close", true);
    
    // Timing settings
    private final SliderSetting openDelay = new SliderSetting("Open delay", 100, 0, 500, 10, "ms");
    private final SliderSetting depositDelay = new SliderSetting("Deposit delay", 300, 50, 1000, 10, "ms");
    private final SliderSetting closeDelay = new SliderSetting("Close delay", 200, 0, 1000, 10, "ms");
    private final ButtonSetting randomizeDelay = new ButtonSetting("Randomize delay", true, "Add ±20% random variation to delays");
    private final SliderSetting minTicksBeforeClick = new SliderSetting("Min ticks before click", 3, 1, 10, 1, 
            "Minimum game ticks to wait after container opens before clicking. Fixes ghost items.");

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
    
    // Track ticks since container opened for reliable slot sync
    private static int ticksSinceOpen = 0;
    
    private static final Random random = new Random();

    public AutoContainer() {
        super("AutoContainer", category.player,
                "Left-click a container while holding an item to open it, deposit the held stack, and close.");
        this.registerSetting(chestsOnly, autoClose, openDelay, depositDelay, closeDelay, randomizeDelay, minTicksBeforeClick);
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
        ticksSinceOpen = 0;
    }
    
    private static long getDelayWithRandomization(long baseDelay) {
        if (ModuleManager.autoContainer != null && ModuleManager.autoContainer.randomizeDelay.isToggled()) {
            double variation = (random.nextDouble() * 0.4) - 0.2;
            return (long) (baseDelay * (1.0 + variation));
        }
        return baseDelay;
    }

    /**
     * Called from MixinMinecraft at the head of clickMouse.
     * @return true when the click was consumed.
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

        if (mc.objectMouseOver == null || mc.objectMouseOver.typeOfHit != net.minecraft.util.MovingObjectPosition.MovingObjectType.BLOCK) {
            return false;
        }

        Block block = mc.theWorld.getBlockState(mc.objectMouseOver.getBlockPos()).getBlock();
        if (!isTargetContainer(block, ModuleManager.autoContainer.chestsOnly.isToggled())) {
            return false;
        }

        targetPos = mc.objectMouseOver.getBlockPos();
        targetSide = mc.objectMouseOver.sideHit;
        targetHitVec = mc.objectMouseOver.hitVec;
        
        openDelayMs = getDelayWithRandomization((long) ModuleManager.autoContainer.openDelay.getInput());
        depositDelayMs = getDelayWithRandomization((long) ModuleManager.autoContainer.depositDelay.getInput());
        closeDelayMs = getDelayWithRandomization((long) ModuleManager.autoContainer.closeDelay.getInput());
        
        currentState = State.WAITING_TO_OPEN;
        stateStartTime = System.currentTimeMillis();
        armed = true;
        armedAt = stateStartTime;
        
        return true;
    }

    /**
     * Called from MixinNetHandlerPlayClient at the return of handleOpenWindow.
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

        currentState = State.WAITING_TO_DEPOSIT;
        stateStartTime = System.currentTimeMillis();
        ticksSinceOpen = 0;
    }

    private static boolean isTargetContainer(Block block, boolean chestsOnly) {
        if (chestsOnly) {
            return block instanceof BlockChest || block instanceof BlockEnderChest;
        }
        return BlockUtils.isInteractable(block);
    }

    /**
     * Find the slot index within the container that corresponds to the given
     * hotbar item index.
     */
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
                    if (targetPos != null && targetSide != null && targetHitVec != null) {
                        ItemStack held = mc.thePlayer.getHeldItem();
                        if (held != null) {
                            mc.playerController.onPlayerRightClick(
                                    mc.thePlayer, mc.theWorld, held, targetPos, targetSide, targetHitVec);
                        }
                    }
                }
                if (now - armedAt > 1000L) {
                    reset();
                }
                break;
                
            case WAITING_TO_DEPOSIT:
                ticksSinceOpen++;
                
                int minTicks = (int) minTicksBeforeClick.getInput();
                if (elapsed >= depositDelayMs && ticksSinceOpen >= minTicks) {
                    if (!(mc.currentScreen instanceof GuiContainer)) {
                        reset();
                        break;
                    }
                    
                    Container container = mc.thePlayer.openContainer;
                    if (container == null || container == mc.thePlayer.inventoryContainer) {
                        reset();
                        break;
                    }
                    
                    int slotId = findHotbarSlot(container, mc.thePlayer.inventory.currentItem);
                    if (slotId < 0) {
                        reset();
                        break;
                    }
                    
                    // Verify the slot actually has the item (server has synced it)
                    Slot slot = null;
                    if (slotId >= 0 && slotId < container.inventorySlots.size()) {
                        slot = container.getSlot(slotId);
                    }
                    ItemStack slotStack = (slot != null) ? slot.getStack() : null;
                    ItemStack heldItem = mc.thePlayer.inventory.getStackInSlot(mc.thePlayer.inventory.currentItem);
                    
                    // If the slot data hasn't synced yet, wait longer
                    if (heldItem != null && (slotStack == null || slotStack.stackSize != heldItem.stackSize)) {
                        // Slot not synced yet, wait (but don't reset — keep trying)
                        if (now - stateStartTime > 2000L) {
                            reset(); // timeout
                        }
                        break;
                    }
                    
                    if (heldItem == null) {
                        reset();
                        break;
                    }
                    
                    // Send C0EPacketClickWindow directly — this is what the server needs.
                    // mode=1 is shift-click (moves entire stack between containers).
                    // button=0 is left click.
                    // We pass the current stack in the slot as the clickedItem so the server
                    // can verify we're clicking with correct state.
                    short actionNumber = container.getNextTransactionID(mc.thePlayer.inventory);
                    C0EPacketClickWindow packet = new C0EPacketClickWindow(
                            container.windowId,
                            slotId,
                            0,          // button: left click
                            1,          // mode: shift-click (move stack)
                            heldItem.copy(),  // clickedItem: the item we expect to be there
                            actionNumber
                    );
                    mc.thePlayer.sendQueue.addToSendQueue(packet);
                    
                    // Do the client-side prediction so the UI updates immediately
                    try {
                        container.slotClick(slotId, 0, 1, mc.thePlayer);
                    } catch (Exception ignored) {
                        // Client-side prediction may fail, that's OK — server confirms
                    }
                    
                    currentState = State.WAITING_TO_CLOSE;
                    stateStartTime = now;
                }
                
                // Hard timeout
                if (now - stateStartTime > 3000L) {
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
