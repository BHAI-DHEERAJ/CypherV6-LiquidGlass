package keystrokesmod.module.impl.render;

import keystrokesmod.Client;
import keystrokesmod.module.Module;
import keystrokesmod.module.ModuleManager;
import keystrokesmod.module.setting.impl.ButtonSetting;
import keystrokesmod.module.setting.impl.ModeSetting;
import keystrokesmod.utility.Utils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.util.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

import static com.mojang.realmsclient.gui.ChatFormatting.*;

public final class CustomCape extends Module {
    public static final List<ResourceLocation> LOADED_CAPES = new ArrayList<>();
    private static final String[] BUILTIN_CAPES = new String[]{
            "CypherAnime", "CypherXD", "CypherAqua", "CypherGreen", "CypherPurple", "CypherRed", "CypherWhite", "CypherYellow",
            "Cherry", "Die", "Astolfo", "E-Sound"
    };
    public static String[] CAPES_NAME = BUILTIN_CAPES.clone();
    public static final ModeSetting cape = new ModeSetting("Cape", CAPES_NAME, 0);
    private static File directory;
    private static boolean attemptedLoad = false;

    public CustomCape() {
        super("CustomCape", category.render, "Renders built-in or custom PNG capes on your player.");
        this.registerSetting(new ButtonSetting("Load capes", () -> loadCapes(true)));
        this.registerSetting(cape);

        directory = new File(mc.mcDataDir + File.separator + "keystrokes", "customCapes");
        if (!directory.exists()) {
            boolean success = directory.mkdirs();
            if (!success) {
                System.out.println("There was an issue creating customCapes directory.");
            }
        }

        this.registerSetting(new ButtonSetting("Open folder", () -> {
            try {
                Desktop.getDesktop().open(directory);
            } catch (IOException ex) {
                if (directory != null && !directory.exists()) {
                    directory.mkdirs();
                }
                Utils.sendMessage("&cError locating folder, recreated.");
            }
        }));
    }

    @Override
    public void onEnable() {
        if (LOADED_CAPES.isEmpty()) {
            loadCapes(false);
        }
    }

    public static @Nullable ResourceLocation getActiveCape() {
        if (ModuleManager.customCape == null || !ModuleManager.customCape.isEnabled()) {
            return null;
        }
        if (LOADED_CAPES.isEmpty() && !attemptedLoad) {
            loadCapes(false);
        }
        if (LOADED_CAPES.isEmpty()) {
            return null;
        }
        int index = (int) cape.getInput();
        if (index < 0 || index >= LOADED_CAPES.size()) {
            index = 0;
        }
        return LOADED_CAPES.get(index);
    }

    public static void loadCapes() {
        loadCapes(true);
    }

    public static void loadCapes(boolean notify) {
        attemptedLoad = true;
        Minecraft minecraft = Minecraft.getMinecraft();
        if (minecraft == null || minecraft.renderEngine == null) {
            return;
        }

        if (directory == null) {
            directory = new File(minecraft.mcDataDir + File.separator + "keystrokes", "customCapes");
        }
        if (!directory.exists()) {
            directory.mkdirs();
        }

        List<String> names = new ArrayList<>();
        LOADED_CAPES.clear();

        for (String s : BUILTIN_CAPES) {
            String name = s.toLowerCase();
            InputStream stream = null;
            try {
                stream = Client.class.getResourceAsStream("/assets/keystrokesmod/textures/capes/" + name + ".png");
                if (stream == null) {
                    stream = Client.class.getResourceAsStream("/assets/keystrokesmod/textures/capes/" + s + ".png");
                }
                if (stream == null) {
                    continue;
                }
                BufferedImage bufferedImage = ImageIO.read(stream);
                if (bufferedImage == null) {
                    continue;
                }
                LOADED_CAPES.add(minecraft.renderEngine.getDynamicTextureLocation("cypher_cape_" + name, new DynamicTexture(bufferedImage)));
                names.add(s);
            } catch (Exception e) {
                if (notify) {
                    Utils.sendMessage(RED + "Failed to load cape '" + RESET + s + RED + "'");
                }
            } finally {
                if (stream != null) {
                    try {
                        stream.close();
                    } catch (IOException ignored) {
                    }
                }
            }
        }

        File[] files = directory.listFiles();
        if (files != null) {
            for (File file : files) {
                if (file == null || !file.exists() || !file.isFile()) continue;
                if (!file.getName().toLowerCase().endsWith(".png")) continue;
                String fileName = file.getName().substring(0, file.getName().length() - 4);
                try {
                    BufferedImage bufferedImage = ImageIO.read(file);
                    if (bufferedImage == null) continue;
                    LOADED_CAPES.add(minecraft.renderEngine.getDynamicTextureLocation("cypher_cape_custom_" + fileName.toLowerCase(), new DynamicTexture(bufferedImage)));
                    names.add(fileName);
                } catch (IOException e) {
                    if (notify) {
                        Utils.sendMessage(RED + "Failed to load cape '" + RESET + fileName + RED + "'");
                    }
                }
            }
        }

        if (names.isEmpty()) {
            CAPES_NAME = BUILTIN_CAPES.clone();
        } else {
            CAPES_NAME = names.toArray(new String[0]);
        }
        cape.setOptions(CAPES_NAME);
        if (cape.getInput() >= CAPES_NAME.length) {
            cape.setValue(0);
        }

        if (notify) {
            Utils.sendMessage(GREEN + "Loaded " + RESET + LOADED_CAPES.size() + GREEN + " capes.");
        }
    }
}
