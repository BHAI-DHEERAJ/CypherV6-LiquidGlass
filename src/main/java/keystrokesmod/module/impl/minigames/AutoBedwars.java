package keystrokesmod.module.impl.minigames;

import keystrokesmod.event.network.ClientChatReceivedEvent;
import keystrokesmod.event.player.PreUpdateEvent;
import keystrokesmod.event.world.EntityJoinWorldEvent;
import keystrokesmod.eventbus.annotations.EventListener;
import keystrokesmod.module.Module;
import keystrokesmod.module.setting.impl.ButtonSetting;
import keystrokesmod.module.setting.impl.DescriptionSetting;
import keystrokesmod.module.setting.impl.SliderSetting;
import keystrokesmod.module.setting.impl.StringSetting;
import keystrokesmod.utility.Utils;
import net.minecraft.client.gui.inventory.GuiChest;
import net.minecraft.inventory.ContainerChest;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.network.play.client.C09PacketHeldItemChange;

public class AutoBedwars extends Module {
    private final StringSetting password = new StringSetting("Password", "dheeraj");
    private final ButtonSetting autoLogin = new ButtonSetting("Auto Login", true);
    private final ButtonSetting autoJoin = new ButtonSetting("Auto Join BedWars", true);
    private final ButtonSetting autoRejoin = new ButtonSetting("Auto Rejoin", true);
    private final SliderSetting clickDelay = new SliderSetting("Click Delay", 500, 100, 2000, 50, "ms");

    private boolean loginSent;
    private boolean registerSent;
    private long lastActionMs;
    private long joinedWorldMs;
    private boolean compassUsed;
    private boolean playItemUsed;

    public AutoBedwars() {
        super("AutoBedwars", category.minigames, "Auto login + auto join MineBerry BedWars.");
        this.registerSetting(new DescriptionSetting("MineBerry auto queue."));
        this.registerSetting(password, autoLogin, autoJoin, autoRejoin, clickDelay);
    }

    @Override
    public void onEnable() {
        loginSent = false;
        registerSent = false;
        compassUsed = false;
        playItemUsed = false;
        lastActionMs = 0;
        joinedWorldMs = System.currentTimeMillis();
    }

    @Override
    public void onDisable() {
        loginSent = false;
        registerSent = false;
        compassUsed = false;
        playItemUsed = false;
    }

    @EventListener
    public void onWorldJoin(EntityJoinWorldEvent e) {
        if (e.getEntity() == mc.thePlayer) {
            loginSent = false;
            registerSent = false;
            compassUsed = false;
            playItemUsed = false;
            joinedWorldMs = System.currentTimeMillis();
        }
    }

    @EventListener
    public void onChat(ClientChatReceivedEvent e) {
        if (!Utils.nullCheck()) return;
        String msg = Utils.stripColor(e.getMessage().getUnformattedText()).toLowerCase();

        if (autoLogin.isToggled()) {
            if (!loginSent && (msg.contains("/login") || msg.contains("please login") || msg.contains("you must login"))) {
                sendCommand("/login " + password.getValue());
                loginSent = true;
            }
            if (!registerSent && (msg.contains("/register") || msg.contains("/reg"))) {
                sendCommand("/reg " + password.getValue() + " " + password.getValue());
                registerSent = true;
            }
        }

        if (autoRejoin.isToggled() && (msg.contains("/rejoin") || msg.contains("disconnected mid-game"))) {
            sendCommand("/rejoin");
        }
    }

    @EventListener
    public void onPreUpdate(PreUpdateEvent event) {
        if (!Utils.nullCheck()) return;
        long now = System.currentTimeMillis();
        if (now - joinedWorldMs < 1500) return; // let world settle
        if (now - lastActionMs < (long) clickDelay.getInput()) return;

        // Fallback: try login once shortly after join if chat prompt was missed.
        if (autoLogin.isToggled() && !loginSent && now - joinedWorldMs > 3000 && now - joinedWorldMs < 4000) {
            sendCommand("/login " + password.getValue());
            loginSent = true;
            lastActionMs = now;
            return;
        }

        // Handle chest GUI menus first.
        if (mc.currentScreen instanceof GuiChest) {
            GuiChest chest = (GuiChest) mc.currentScreen;
            ContainerChest container = (ContainerChest) chest.inventorySlots;
            IInventory inv = container.getLowerChestInventory();
            String title = Utils.stripColor(inv.getDisplayName().getUnformattedText()).toLowerCase();

            if (autoJoin.isToggled() && (title.contains("server selector") || title.contains("selector"))) {
                if (clickItemByName(container, inv, "bedwars")) {
                    lastActionMs = now;
                    compassUsed = true;
                    return;
                }
            }

            if (autoJoin.isToggled() && (title.contains("play bedwars") || title.contains("bedwars"))) {
                // Prefer direct "Play BedWars" button, avoid category selector.
                if (clickItemByName(container, inv, "play bedwars")) {
                    lastActionMs = now;
                    playItemUsed = true;
                    closeScreen();
                    return;
                }
                // fallback: any bedwars/arena item
                if (clickItemByNameContains(container, inv, "bedwars")) {
                    lastActionMs = now;
                    closeScreen();
                    return;
                }
            }
            return;
        }

        if (!autoJoin.isToggled()) return;
        if (mc.currentScreen != null) return;

        // In lobby: right-click compass to open server selector.
        if (!compassUsed) {
            int compassSlot = findHotbarItem("compass", "server selector");
            if (compassSlot != -1) {
                useHotbarItem(compassSlot);
                compassUsed = true;
                lastActionMs = now;
                return;
            }
        }

        // In BedWars lobby: right-click blaze powder "Play BedWars".
        if (!playItemUsed) {
            int playSlot = findHotbarItem("blaze_powder", "play bedwars");
            if (playSlot == -1) playSlot = findHotbarItem("blaze powder", "play bedwars");
            if (playSlot != -1) {
                useHotbarItem(playSlot);
                playItemUsed = true;
                lastActionMs = now;
            }
        }
    }

    private void sendCommand(String cmd) {
        if (mc.thePlayer == null) return;
        mc.thePlayer.sendChatMessage(cmd);
        Utils.sendMessage("&7[AutoBedwars] &fSent &e" + cmd);
    }

    private boolean clickItemByName(ContainerChest container, IInventory inv, String needle) {
        String n = needle.toLowerCase();
        for (int i = 0; i < inv.getSizeInventory(); i++) {
            ItemStack stack = inv.getStackInSlot(i);
            if (stack == null || stack.getDisplayName() == null) continue;
            String name = Utils.stripColor(stack.getDisplayName()).toLowerCase();
            if (name.equals(n) || name.contains(n)) {
                clickSlot(container.windowId, i);
                return true;
            }
        }
        return false;
    }

    private boolean clickItemByNameContains(ContainerChest container, IInventory inv, String needle) {
        return clickItemByName(container, inv, needle);
    }

    private void clickSlot(int windowId, int slot) {
        mc.playerController.windowClick(windowId, slot, 0, 0, mc.thePlayer);
    }

    private void closeScreen() {
        mc.thePlayer.closeScreen();
    }

    private int findHotbarItem(String itemNameNeedle, String displayNeedle) {
        for (int i = 0; i < 9; i++) {
            ItemStack stack = mc.thePlayer.inventory.getStackInSlot(i);
            if (stack == null || stack.getItem() == null) continue;
            String unlocalized = String.valueOf(stack.getItem().getUnlocalizedName()).toLowerCase();
            String display = stack.getDisplayName() == null ? "" : Utils.stripColor(stack.getDisplayName()).toLowerCase();
            boolean itemMatch = unlocalized.contains(itemNameNeedle.toLowerCase());
            boolean nameMatch = display.contains(displayNeedle.toLowerCase());
            if (itemMatch || nameMatch) return i;
        }
        return -1;
    }

    private void useHotbarItem(int slot) {
        int prev = mc.thePlayer.inventory.currentItem;
        mc.thePlayer.inventory.currentItem = slot;
        mc.getNetHandler().addToSendQueue(new C09PacketHeldItemChange(slot));
        // Right click the held item
        mc.playerController.sendUseItem(mc.thePlayer, mc.theWorld, mc.thePlayer.inventory.getStackInSlot(slot));
        // restore slot
        mc.thePlayer.inventory.currentItem = prev;
        mc.getNetHandler().addToSendQueue(new C09PacketHeldItemChange(prev));
    }
}
