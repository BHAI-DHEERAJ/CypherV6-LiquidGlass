package keystrokesmod.module.impl.minigames;

import keystrokesmod.event.network.ClientChatReceivedEvent;
import keystrokesmod.event.player.PreUpdateEvent;
import keystrokesmod.event.world.WorldChangeEvent;
import keystrokesmod.eventbus.annotations.EventListener;
import keystrokesmod.module.Module;
import keystrokesmod.module.setting.impl.ModeSetting;
import keystrokesmod.module.setting.impl.SliderSetting;
import keystrokesmod.utility.Utils;

import java.util.Locale;

/**
 * Automatically sends a friendly GG message after a match ends.
 */
public class AutoGG extends Module {
    private static final String[] TRIGGER_PHRASES = {
            "1st killer -",
            "1st place -",
            "winner:",
            "winning team:",
            "victory!",
            "game over",
            "match complete",
            "you won!",
            "you lost!",
            "top damage -"
    };

    private final ModeSetting message;
    private final SliderSetting delay;
    private final SliderSetting cooldown;

    private long pendingSendAt = 0L;
    private long lastSentAt = 0L;

    public AutoGG() {
        super("AutoGG", category.minigames, "Send GG automatically after a match.");
        this.registerSetting(message = new ModeSetting("Message", new String[]{"gg", "GG", "gg!", "good game"}, 0));
        this.registerSetting(delay = new SliderSetting("Delay", 350, 0, 3000, 50, "ms"));
        this.registerSetting(cooldown = new SliderSetting("Cooldown", 10, 3, 30, 1, "s"));
    }

    @Override
    public void onDisable() {
        pendingSendAt = 0L;
    }

    @EventListener
    public void onWorldChange(WorldChangeEvent event) {
        pendingSendAt = 0L;
    }

    @EventListener
    public void onChat(ClientChatReceivedEvent event) {
        if (!Utils.nullCheck() || event.getMessage() == null) return;
        String text = event.getMessage().getUnformattedText();
        if (text == null || text.isEmpty()) return;

        // Skip regular player chat lines containing ":" before the trigger unless it is a known header
        String lower = text.toLowerCase(Locale.ROOT);
        long now = System.currentTimeMillis();
        if (pendingSendAt > 0L || (now - lastSentAt) < (long) cooldown.getInput() * 1000L) {
            return;
        }

        for (String phrase : TRIGGER_PHRASES) {
            if (lower.contains(phrase)) {
                pendingSendAt = now + (long) delay.getInput();
                return;
            }
        }
    }

    @EventListener
    public void onPreUpdate(PreUpdateEvent event) {
        if (!Utils.nullCheck() || pendingSendAt == 0L) return;
        long now = System.currentTimeMillis();
        if (now >= pendingSendAt) {
            pendingSendAt = 0L;
            lastSentAt = now;
            String[] opts = message.getOptions();
            int idx = Math.max(0, Math.min(opts.length - 1, (int) message.getInput()));
            mc.thePlayer.sendChatMessage(opts[idx]);
        }
    }
}
