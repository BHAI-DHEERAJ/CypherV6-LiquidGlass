package keystrokesmod.module.impl.other;

import keystrokesmod.module.Module;
import keystrokesmod.module.ModuleManager;
import keystrokesmod.module.impl.client.Notifications;
import keystrokesmod.module.setting.impl.DescriptionSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Session;

import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

public class AltChanger extends Module {
    public static String status = "";
    public static int statusColor = 0x55FF55;

    public AltChanger() {
        super("AltChanger", category.other);
        this.registerSetting(new DescriptionSetting("Use the Change account button on the server list."));
    }

    public static String getCurrentName() {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.getSession() == null) return "";
        String name = mc.getSession().getUsername();
        return name == null ? "" : name;
    }

    public static boolean setOfflineSession(String name) {
        if (name == null) {
            status = "Name is empty.";
            statusColor = 0xFF5555;
            return false;
        }
        String cleaned = name.trim();
        if (cleaned.length() < 3 || cleaned.length() > 16 || !cleaned.matches("[a-zA-Z0-9_]+")) {
            status = "Invalid name (3-16: A-Z 0-9 _)";
            statusColor = 0xFF5555;
            if (ModuleManager.notifications != null) {
                Notifications.sendNotification(Notifications.NotificationTypes.WARN, "AltChanger: invalid name (3-16, A-Z 0-9 _)");
            }
            return false;
        }

        try {
            Session session = new Session(cleaned,
                    UUID.nameUUIDFromBytes(("OfflinePlayer:" + cleaned).getBytes(StandardCharsets.UTF_8)).toString(),
                    "",
                    Session.Type.LEGACY);

            Minecraft mc = Minecraft.getMinecraft();
            Field sessionField = findSessionField();
            sessionField.setAccessible(true);
            sessionField.set(mc, session);

            status = "Logged in as " + cleaned;
            statusColor = 0x55FF55;
            if (ModuleManager.notifications != null) {
                Notifications.sendNotification(Notifications.NotificationTypes.INFO, "AltChanger: logged in as " + cleaned);
            }
            return true;
        } catch (Throwable t) {
            status = "Failed to set session.";
            statusColor = 0xFF5555;
            if (ModuleManager.notifications != null) {
                Notifications.sendNotification(Notifications.NotificationTypes.ERROR, "AltChanger: failed to set session");
            }
            t.printStackTrace();
            return false;
        }
    }

    private static Field findSessionField() throws NoSuchFieldException {
        try {
            return Minecraft.class.getDeclaredField("session");
        } catch (NoSuchFieldException ignored) {
        }
        try {
            return Minecraft.class.getDeclaredField("field_71449_j");
        } catch (NoSuchFieldException ignored) {
        }
        for (Field f : Minecraft.class.getDeclaredFields()) {
            if (Session.class.isAssignableFrom(f.getType())) {
                return f;
            }
        }
        throw new NoSuchFieldException("Minecraft.session");
    }
}
