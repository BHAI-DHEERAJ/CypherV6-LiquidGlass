package keystrokesmod.module.impl.minigames;

import keystrokesmod.event.network.ClientChatReceivedEvent;
import keystrokesmod.event.player.PreUpdateEvent;
import keystrokesmod.event.world.WorldChangeEvent;
import keystrokesmod.eventbus.annotations.EventListener;
import keystrokesmod.module.Module;
import keystrokesmod.module.setting.impl.ButtonSetting;
import keystrokesmod.module.setting.impl.ModeSetting;
import keystrokesmod.module.setting.impl.SliderSetting;
import keystrokesmod.utility.Utils;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Automatically sends a GG message after a match ends.
 * Tracks player kills and can send custom messages with kill count.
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
            "top damage -",
            "team won!"
    };

    // "X was killed by PLAYER" or "X was knocked into the void by PLAYER"
    private static final String KILL_REGEX_TEMPLATE =
            "(?i)(\\S+) was (?:killed|knocked into the void) by %s";

    private final ButtonSetting useCustomMessage = new ButtonSetting("Custom Message", true, "Use custom message with kill count");
    private final ModeSetting message;
    private final SliderSetting delay;
    private final SliderSetting cooldown;

    private long pendingSendAt = 0L;
    private long lastSentAt = 0L;
    private int killCount = 0;
    private boolean inGame = false;

    public AutoGG() {
        super("AutoGG", category.minigames, "Send GG automatically after a match.");
        this.registerSetting(useCustomMessage);
        this.registerSetting(message = new ModeSetting("Message", new String[]{
                "gg", "GG", "gg!", "good game",
                "Yo Ezz, i beat %kills% in this match.",
                "gg ez, %kills% kills",
                "ez clap, %kills% down"
        }, 0));
        this.registerSetting(delay = new SliderSetting("Delay", 350, 0, 3000, 50, "ms"));
        this.registerSetting(cooldown = new SliderSetting("Cooldown", 10, 3, 30, 1, "s"));
    }

    @Override
    public void onEnable() {
        killCount = 0;
        pendingSendAt = 0L;
        inGame = false;
    }

    @Override
    public void onDisable() {
        pendingSendAt = 0L;
        killCount = 0;
        inGame = false;
    }

    @EventListener
    public void onWorldChange(WorldChangeEvent event) {
        pendingSendAt = 0L;
        killCount = 0;
        inGame = false;
    }

    @EventListener
    public void onChat(ClientChatReceivedEvent event) {
        if (!Utils.nullCheck() || event.getMessage() == null) return;
        String text = event.getMessage().getUnformattedText();
        if (text == null || text.isEmpty()) return;

        String lower = text.toLowerCase(Locale.ROOT);
        long now = System.currentTimeMillis();

        // Detect game start
        if (lower.contains("bedwars") && lower.contains("protect your bed")) {
            inGame = true;
            killCount = 0;
            return;
        }

        // Track kills by the player
        if (inGame && mc.thePlayer != null) {
            String playerName = mc.thePlayer.getName();
            if (playerName != null && !playerName.isEmpty()) {
                // Pattern: "X was killed/knocked into the void by PLAYER_NAME"
                String regex = String.format(KILL_REGEX_TEMPLATE, Pattern.quote(playerName));
                if (text.matches(".*" + regex + ".*")) {
                    killCount++;
                }
            }
        }

        // Check for game end triggers
        if (pendingSendAt > 0L || (now - lastSentAt) < (long) cooldown.getInput() * 1000L) {
            return;
        }

        for (String phrase : TRIGGER_PHRASES) {
            if (lower.contains(phrase)) {
                pendingSendAt = now + (long) delay.getInput();
                inGame = false;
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
            String msg = opts[idx];
            
            // Replace %kills% placeholder with actual kill count
            if (useCustomMessage.isToggled() && msg.contains("%kills%")) {
                msg = msg.replace("%kills%", String.valueOf(killCount));
            }
            
            mc.thePlayer.sendChatMessage(msg);
            killCount = 0;
        }
    }
}
