package keystrokesmod.mixins.impl.gui;

import keystrokesmod.module.impl.other.AltChanger;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiMultiplayer;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiTextField;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GuiMultiplayer.class)
public abstract class MixinGuiMultiplayer extends GuiScreen {

    @Unique
    private GuiButton cypher$altChangerButton;

    @Unique
    private GuiTextField cypher$altNameField;

    @Unique
    private boolean cypher$showAltPrompt;

    @Redirect(method = "drawScreen", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiMultiplayer;drawDefaultBackground()V"))
    public void onDrawDefaultBackground(GuiMultiplayer instance) {
    }

    @Inject(method = "initGui", at = @At("TAIL"))
    private void cypher$addAltChangerButton(CallbackInfo ci) {
        cypher$altChangerButton = new GuiButton(6667, this.width - 108, 6, 100, 20, "Change account");
        this.buttonList.add(cypher$altChangerButton);

        cypher$altNameField = new GuiTextField(1, this.fontRendererObj, this.width / 2 - 100, this.height - 72, 200, 20);
        cypher$altNameField.setMaxStringLength(16);
        cypher$altNameField.setFocused(false);
        cypher$altNameField.setCanLoseFocus(true);
        cypher$altNameField.setText(AltChanger.getCurrentName());
        cypher$showAltPrompt = false;
    }

    @Inject(method = "actionPerformed", at = @At("HEAD"), cancellable = true)
    private void cypher$onAltChangerAction(GuiButton button, CallbackInfo ci) {
        if (button != null && button.id == 6667) {
            cypher$showAltPrompt = !cypher$showAltPrompt;
            if (cypher$showAltPrompt && cypher$altNameField != null) {
                cypher$altNameField.setText(AltChanger.getCurrentName());
                cypher$altNameField.setFocused(true);
                cypher$altNameField.setCursorPositionEnd();
            }
            ci.cancel();
        }
    }

    @Inject(method = "drawScreen", at = @At("TAIL"))
    private void cypher$drawAltPrompt(int mouseX, int mouseY, float partialTicks, CallbackInfo ci) {
        // Always show current account in corner so the user knows who they're on.
        String current = "Account: " + AltChanger.getCurrentName();
        this.fontRendererObj.drawStringWithShadow(current, 8, 8, 0xAAAAAA);

        if (!cypher$showAltPrompt || cypher$altNameField == null) {
            if (AltChanger.status != null && !AltChanger.status.isEmpty()) {
                this.fontRendererObj.drawStringWithShadow(AltChanger.status, 8, 20, AltChanger.statusColor);
            }
            return;
        }

        drawRect(this.width / 2 - 110, this.height - 106, this.width / 2 + 110, this.height - 26, 0xCC000000);
        drawRect(this.width / 2 - 110, this.height - 106, this.width / 2 + 110, this.height - 105, 0xFF55FF55);
        this.drawCenteredString(this.fontRendererObj, "Offline account name:", this.width / 2, this.height - 98, 0xFFFFFF);
        cypher$altNameField.drawTextBox();
        this.drawCenteredString(this.fontRendererObj, "Enter = apply   Esc = close", this.width / 2, this.height - 44, 0xAAAAAA);

        if (AltChanger.status != null && !AltChanger.status.isEmpty()) {
            this.drawCenteredString(this.fontRendererObj, AltChanger.status, this.width / 2, this.height - 20, AltChanger.statusColor);
        }
    }

    @Inject(method = "updateScreen", at = @At("TAIL"))
    private void cypher$updateAltPrompt(CallbackInfo ci) {
        if (cypher$showAltPrompt && cypher$altNameField != null) {
            cypher$altNameField.updateCursorCounter();
        }
    }

    @Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true)
    private void cypher$mouseClickedAltPrompt(int mouseX, int mouseY, int mouseButton, CallbackInfo ci) {
        if (cypher$showAltPrompt && cypher$altNameField != null) {
            cypher$altNameField.mouseClicked(mouseX, mouseY, mouseButton);
            // Don't cancel - let GuiMultiplayer handle button clicks etc. too.
            // But if click is inside the prompt area, avoid selecting servers accidentally.
            boolean insidePrompt = mouseX >= this.width / 2 - 110 && mouseX <= this.width / 2 + 110
                    && mouseY >= this.height - 106 && mouseY <= this.height - 26;
            if (insidePrompt) {
                ci.cancel();
            }
        }
    }

    @Inject(method = "keyTyped", at = @At("HEAD"), cancellable = true)
    private void cypher$keyTypedAltPrompt(char typedChar, int keyCode, CallbackInfo ci) {
        if (!cypher$showAltPrompt || cypher$altNameField == null) {
            return;
        }

        if (keyCode == 1) { // Escape
            cypher$showAltPrompt = false;
            cypher$altNameField.setFocused(false);
            ci.cancel();
            return;
        }

        if (keyCode == 28) { // Enter
            AltChanger.setOfflineSession(cypher$altNameField.getText());
            cypher$showAltPrompt = false;
            cypher$altNameField.setFocused(false);
            ci.cancel();
            return;
        }

        if (cypher$altNameField.textboxKeyTyped(typedChar, keyCode)) {
            ci.cancel();
        }
    }
}
