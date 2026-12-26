package keystrokesmod.utility;

import net.minecraft.client.Minecraft;

/**
 * Environment guard ensuring local experimentation modules run strictly
 * inside integrated single-player worlds and never on remote multiplayer servers.
 */
public final class WorldEnv {
    private static final Minecraft mc = Minecraft.getMinecraft();

    private WorldEnv() {
    }

    /**
     * Returns true only when the player is in a loaded integrated single-player world
     * with no remote server connection.
     */
    public static boolean isSinglePlayerWorld() {
        if (mc == null || mc.thePlayer == null || mc.theWorld == null) {
            return false;
        }
        return mc.isSingleplayer()
                && mc.getIntegratedServer() != null
                && mc.isIntegratedServerRunning()
                && mc.getCurrentServerData() == null;
    }

    /**
     * Returns true when connected to a remote multiplayer server.
     */
    public static boolean isRemoteMultiplayer() {
        if (mc == null || mc.theWorld == null) {
            return false;
        }
        return !isSinglePlayerWorld();
    }
}
