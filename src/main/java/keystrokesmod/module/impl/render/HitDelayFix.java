package keystrokesmod.module.impl.render;

import keystrokesmod.event.player.PreUpdateEvent;
import keystrokesmod.eventbus.annotations.EventListener;
import keystrokesmod.module.Module;
import keystrokesmod.utility.Utils;
import net.minecraftforge.fml.relauncher.ReflectionHelper;

import java.lang.reflect.Field;

public class HitDelayFix extends Module {
    private static final Field LEFT_CLICK_COUNTER = ReflectionHelper.findField(
            net.minecraft.client.Minecraft.class, "leftClickCounter", "field_71429_W");

    public HitDelayFix() {
        super("HitDelayFix", category.render, "Removes 1.8 left-click hit delay.");
        LEFT_CLICK_COUNTER.setAccessible(true);
    }

    @EventListener
    public void onPreUpdate(PreUpdateEvent event) {
        if (!Utils.nullCheck()) return;
        try {
            if (LEFT_CLICK_COUNTER.getInt(mc) > 0) {
                LEFT_CLICK_COUNTER.setInt(mc, 0);
            }
        } catch (IllegalAccessException ignored) {
        }
    }
}
