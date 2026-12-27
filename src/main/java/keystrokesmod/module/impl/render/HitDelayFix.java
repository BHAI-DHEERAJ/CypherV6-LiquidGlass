package keystrokesmod.module.impl.render;

import keystrokesmod.event.player.PreUpdateEvent;
import keystrokesmod.eventbus.annotations.EventListener;
import keystrokesmod.module.Module;
import keystrokesmod.utility.Utils;

public class HitDelayFix extends Module {
    public HitDelayFix() {
        super("HitDelayFix", category.render, "Removes 1.8 left-click hit delay.");
    }

    @EventListener
    public void onPreUpdate(PreUpdateEvent event) {
        if (!Utils.nullCheck()) return;
        if (mc.leftClickCounter > 0) {
            mc.leftClickCounter = 0;
        }
    }
}
