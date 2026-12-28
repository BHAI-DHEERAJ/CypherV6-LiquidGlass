package keystrokesmod.module.impl.minigames;

import keystrokesmod.event.network.ClientChatReceivedEvent;
import keystrokesmod.event.player.PreUpdateEvent;
import keystrokesmod.event.world.EntityJoinWorldEvent;
import keystrokesmod.eventbus.annotations.EventListener;
import keystrokesmod.module.Module;
import keystrokesmod.module.setting.impl.ButtonSetting;
import keystrokesmod.module.setting.impl.DescriptionSetting;
import keystrokesmod.module.setting.impl.SliderSetting;
import keystrokesmod.utility.Utils;
import net.minecraft.client.gui.inventory.GuiChest;
import net.minecraft.client.gui.inventory.GuiScreenHopperInventory;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.entity.Entity;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.passive.EntityVillager;
import net.minecraft.init.Items;
import net.minecraft.inventory.ContainerChest;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.Slot;
import net.minecraft.item.Item;
import net.minecraft.item.ItemArmor;
import net.minecraft.item.ItemShears;
import net.minecraft.item.ItemSword;
import net.minecraft.item.ItemStack;
import net.minecraft.network.play.client.C09PacketHeldItemChange;
import net.minecraft.network.play.client.C02PacketUseEntity;
import net.minecraft.util.BlockPos;
import net.minecraft.util.Vec3;

import java.util.List;

/**
 * Automated BedWars bot for MineBerry server.
 * Automates resource collection and shopping:
 * - Detects game start
 * - Collects iron/gold from generators
 * - Navigates to villager shop
 * - Buys: Iron Sword (7g), Iron Armor (12g), Shears, 4 stacks of wool
 * - Returns to base
 */
public class AutoBedwarsBOT extends Module {

    private enum State {
        WAITING,           // Waiting for game to start
        COLLECTING,        // Collecting resources from generators
        NAVIGATING_SHOP,   // Going to villager
        TRADING,           // Trading with villager
        RETURNING,         // Going back to base
        IDLE               // Done shopping
    }

    private final ButtonSetting autoCollect = new ButtonSetting("Auto Collect", true, "Collect iron and gold");
    private final ButtonSetting buySword = new ButtonSetting("Buy Iron Sword", true, "7 gold");
    private final ButtonSetting buyArmor = new ButtonSetting("Buy Iron Armor", true, "12 gold");
    private final ButtonSetting buyShears = new ButtonSetting("Buy Shears", true, "1 iron");
    private final ButtonSetting buyWool = new ButtonSetting("Buy Wool (4 stacks)", true, "4 stacks");
    private final SliderSetting shopRadius = new SliderSetting("Shop Search Radius", 50, 10, 100, 5, "blocks");
    private final SliderSetting genRadius = new SliderSetting("Generator Radius", 30, 5, 60, 5, "blocks");

    private State currentState = State.WAITING;
    private boolean gameStarted = false;
    private BlockPos spawnPos;
    private BlockPos shopPos;
    private long lastActionTime = 0;
    private long stateStartTime = 0;
    private int tradingStep = 0;
    private boolean swordBought = false;
    private boolean armorBought = false;
    private boolean shearsBought = false;
    private int woolBought = 0;
    private int ironCount = 0;
    private int goldCount = 0;
    private EntityVillager currentVillager = null;

    public AutoBedwarsBOT() {
        super("AutoBedwarsBOT", category.minigames, "Automated BedWars resource collection and shopping");
        this.registerSetting(new DescriptionSetting("MineBerry BedWars automation bot"));
        this.registerSetting(autoCollect, buySword, buyArmor, buyShears, buyWool, shopRadius, genRadius);
    }

    @Override
    public void onEnable() {
        currentState = State.WAITING;
        gameStarted = false;
        spawnPos = null;
        shopPos = null;
        tradingStep = 0;
        swordBought = false;
        armorBought = false;
        shearsBought = false;
        woolBought = 0;
        ironCount = 0;
        goldCount = 0;
        currentVillager = null;
    }

    @Override
    public void onDisable() {
        stopMovement();
        currentState = State.WAITING;
    }

    @EventListener
    public void onWorldJoin(EntityJoinWorldEvent e) {
        if (e.getEntity() == mc.thePlayer) {
            currentState = State.WAITING;
            gameStarted = false;
            spawnPos = null;
        }
    }

    @EventListener
    public void onChat(ClientChatReceivedEvent e) {
        if (!Utils.nullCheck()) return;
        String msg = Utils.stripColor(e.getMessage().getUnformattedText());

        // Detect game start
        if (!gameStarted && msg.contains("BEDWARS") && msg.contains("Protect your bed")) {
            gameStarted = true;
            currentState = State.COLLECTING;
            stateStartTime = System.currentTimeMillis();
            spawnPos = new BlockPos(mc.thePlayer.posX, mc.thePlayer.posY, mc.thePlayer.posZ);
            Utils.sendMessage("&7[&bAutoBedwarsBOT&7] &aGame started! Collecting resources...");
        }
    }

    @EventListener
    public void onPreUpdate(PreUpdateEvent event) {
        if (!Utils.nullCheck() || !gameStarted) return;
        if (mc.currentScreen != null) return; // Don't interfere with GUIs

        long now = System.currentTimeMillis();
        if (now - lastActionTime < 100) return; // Throttle actions
        lastActionTime = now;

        updateResourceCounts();

        switch (currentState) {
            case COLLECTING:
                handleCollecting();
                break;
            case NAVIGATING_SHOP:
                handleNavigatingToShop();
                break;
            case TRADING:
                handleTrading();
                break;
            case RETURNING:
                handleReturning();
                break;
            case IDLE:
                // Done, just wait
                break;
        }
    }

    private void updateResourceCounts() {
        ironCount = 0;
        goldCount = 0;
        for (int i = 0; i < mc.thePlayer.inventory.getSizeInventory(); i++) {
            ItemStack stack = mc.thePlayer.inventory.getStackInSlot(i);
            if (stack == null) continue;
            Item item = stack.getItem();
            if (item == Items.iron_ingot) {
                ironCount += stack.stackSize;
            } else if (item == Items.gold_ingot) {
                goldCount += stack.stackSize;
            }
        }
    }

    private void handleCollecting() {
        // Check if we should go shopping
        boolean shouldShop = false;
        if (buySword.isToggled() && !swordBought && goldCount >= 7) shouldShop = true;
        if (buyArmor.isToggled() && !armorBought && goldCount >= 12) shouldShop = true;
        if (buyShears.isToggled() && !shearsBought && ironCount >= 1) shouldShop = true;
        if (buyWool.isToggled() && woolBought < 4 && ironCount >= 4) shouldShop = true;

        // Timeout - go shopping after 60 seconds even if not enough resources
        if (System.currentTimeMillis() - stateStartTime > 60000) {
            shouldShop = true;
        }

        if (shouldShop) {
            currentState = State.NAVIGATING_SHOP;
            stateStartTime = System.currentTimeMillis();
            Utils.sendMessage("&7[&bAutoBedwarsBOT&7] &eGoing to shop...");
            return;
        }

        // Look for resources on the ground
        if (autoCollect.isToggled()) {
            EntityItem nearestResource = findNearestResource();
            if (nearestResource != null) {
                moveTowards(nearestResource.posX, nearestResource.posY, nearestResource.posZ);
            }
        }
    }

    private void handleNavigatingToShop() {
        // Find villager
        EntityVillager villager = findNearestVillager();
        if (villager != null) {
            currentVillager = villager;
            shopPos = new BlockPos(villager.posX, villager.posY, villager.posZ);

            double distance = mc.thePlayer.getDistanceToEntity(villager);
            if (distance < 3.0) {
                // Close enough, interact
                mc.getNetHandler().addToSendQueue(new C02PacketUseEntity(villager, C02PacketUseEntity.Action.INTERACT));
                currentState = State.TRADING;
                tradingStep = 0;
                stateStartTime = System.currentTimeMillis();
                Utils.sendMessage("&7[&bAutoBedwarsBOT&7] &aOpened shop!");
            } else {
                moveTowards(villager.posX, villager.posY, villager.posZ);
            }
        } else {
            // No villager found, wait or return
            if (System.currentTimeMillis() - stateStartTime > 10000) {
                Utils.sendMessage("&7[&bAutoBedwarsBOT&7] &cNo villager found, returning...");
                currentState = State.RETURNING;
            }
        }
    }

    private void handleTrading() {
        if (mc.currentScreen instanceof GuiChest) {
            GuiChest chest = (GuiChest) mc.currentScreen;
            ContainerChest container = (ContainerChest) chest.inventorySlots;
            IInventory inv = container.getLowerChestInventory();
            String title = Utils.stripColor(inv.getDisplayName().getUnformattedText()).toLowerCase();

            // Handle main shop menu
            if (title.contains("shop") || title.contains("item")) {
                tradeFromShop(container, inv);
            }
        } else {
            // Shop closed, check if we're done
            boolean allDone = true;
            if (buySword.isToggled() && !swordBought) allDone = false;
            if (buyArmor.isToggled() && !armorBought) allDone = false;
            if (buyShears.isToggled() && !shearsBought) allDone = false;
            if (buyWool.isToggled() && woolBought < 4) allDone = false;

            if (allDone) {
                currentState = State.RETURNING;
                Utils.sendMessage("&7[&bAutoBedwarsBOT&7] &aAll items bought! Returning...");
            } else {
                // Re-open shop if we have resources
                if (currentVillager != null) {
                    mc.getNetHandler().addToSendQueue(new C02PacketUseEntity(currentVillager, C02PacketUseEntity.Action.INTERACT));
                }
            }
        }
    }

    private void tradeFromShop(ContainerChest container, IInventory inv) {
        // Try to buy items in priority order
        if (buySword.isToggled() && !swordBought && goldCount >= 7) {
            if (clickShopItem(container, inv, "iron sword")) {
                swordBought = true;
                Utils.sendMessage("&7[&bAutoBedwarsBOT&7] &aBought Iron Sword!");
                return;
            }
        }

        if (buyArmor.isToggled() && !armorBought && goldCount >= 12) {
            if (clickShopItem(container, inv, "iron armor") || clickShopItem(container, inv, "armor")) {
                armorBought = true;
                Utils.sendMessage("&7[&bAutoBedwarsBOT&7] &aBought Iron Armor!");
                return;
            }
        }

        if (buyShears.isToggled() && !shearsBought && ironCount >= 1) {
            if (clickShopItem(container, inv, "shears")) {
                shearsBought = true;
                Utils.sendMessage("&7[&bAutoBedwarsBOT&7] &aBought Shears!");
                return;
            }
        }

        if (buyWool.isToggled() && woolBought < 4 && ironCount >= 4) {
            if (clickShopItem(container, inv, "wool")) {
                woolBought++;
                Utils.sendMessage("&7[&bAutoBedwarsBOT&7] &aBought Wool (" + woolBought + "/4)");
                return;
            }
        }

        // Nothing to buy, close shop
        mc.thePlayer.closeScreen();
    }

    private boolean clickShopItem(ContainerChest container, IInventory inv, String itemName) {
        String needle = itemName.toLowerCase();
        for (int i = 0; i < inv.getSizeInventory(); i++) {
            ItemStack stack = inv.getStackInSlot(i);
            if (stack == null || stack.getDisplayName() == null) continue;
            String name = Utils.stripColor(stack.getDisplayName()).toLowerCase();
            if (name.contains(needle)) {
                mc.playerController.windowClick(container.windowId, i, 0, 0, mc.thePlayer);
                return true;
            }
        }
        return false;
    }

    private void handleReturning() {
        if (spawnPos != null) {
            double distance = mc.thePlayer.getDistance(spawnPos.getX(), spawnPos.getY(), spawnPos.getZ());
            if (distance < 5.0) {
                stopMovement();
                currentState = State.IDLE;
                Utils.sendMessage("&7[&bAutoBedwarsBOT&7] &aReturned to base!");
            } else {
                moveTowards(spawnPos.getX() + 0.5, spawnPos.getY(), spawnPos.getZ() + 0.5);
            }
        } else {
            currentState = State.IDLE;
        }
    }

    private EntityItem findNearestResource() {
        EntityItem nearest = null;
        double minDist = genRadius.getInput();

        for (Entity entity : mc.theWorld.loadedEntityList) {
            if (!(entity instanceof EntityItem)) continue;
            EntityItem item = (EntityItem) entity;
            if (item.getEntityItem() == null) continue;

            Item itemInStack = item.getEntityItem().getItem();
            if (itemInStack == Items.iron_ingot || itemInStack == Items.gold_ingot) {
                double dist = mc.thePlayer.getDistanceToEntity(item);
                if (dist < minDist) {
                    minDist = dist;
                    nearest = item;
                }
            }
        }
        return nearest;
    }

    private EntityVillager findNearestVillager() {
        EntityVillager nearest = null;
        double minDist = shopRadius.getInput();

        for (Entity entity : mc.theWorld.loadedEntityList) {
            if (!(entity instanceof EntityVillager)) continue;
            double dist = mc.thePlayer.getDistanceToEntity(entity);
            if (dist < minDist) {
                minDist = dist;
                nearest = (EntityVillager) entity;
            }
        }
        return nearest;
    }

    private void moveTowards(double x, double y, double z) {
        double dx = x - mc.thePlayer.posX;
        double dz = z - mc.thePlayer.posZ;
        double angle = Math.toDegrees(Math.atan2(dz, dx)) - 90;

        // Normalize angle
        while (angle < -180) angle += 360;
        while (angle > 180) angle -= 360;

        // Set yaw to face target
        mc.thePlayer.rotationYaw = (float) angle;

        // Move forward
        KeyBinding.setKeyBindState(mc.gameSettings.keyBindForward.getKeyCode(), true);
    }

    private void stopMovement() {
        KeyBinding.setKeyBindState(mc.gameSettings.keyBindForward.getKeyCode(), false);
        KeyBinding.setKeyBindState(mc.gameSettings.keyBindBack.getKeyCode(), false);
        KeyBinding.setKeyBindState(mc.gameSettings.keyBindLeft.getKeyCode(), false);
        KeyBinding.setKeyBindState(mc.gameSettings.keyBindRight.getKeyCode(), false);
        KeyBinding.setKeyBindState(mc.gameSettings.keyBindJump.getKeyCode(), false);
    }

    @Override
    public String getInfo() {
        return currentState.name();
    }
}
