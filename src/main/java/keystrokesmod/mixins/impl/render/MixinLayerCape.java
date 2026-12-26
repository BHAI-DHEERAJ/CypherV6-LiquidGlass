package keystrokesmod.mixins.impl.render;

import keystrokesmod.module.impl.render.CustomCape;
import keystrokesmod.utility.RotationUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.entity.RenderPlayer;
import net.minecraft.client.renderer.entity.layers.LayerCape;
import net.minecraft.entity.player.EnumPlayerModelParts;
import net.minecraft.util.MathHelper;
import net.minecraft.util.ResourceLocation;
import org.jetbrains.annotations.NotNull;
import org.spongepowered.asm.mixin.*;

@Mixin(priority = 1001, value = LayerCape.class)
public abstract class MixinLayerCape {
    @Mutable
    @Final
    @Shadow
    private final RenderPlayer playerRenderer;

    public MixinLayerCape(RenderPlayer playerRendererIn) {
        this.playerRenderer = playerRendererIn;
    }

    /**
     * @author strangerrrs
     * @reason mixin do render layer with CustomCape support
     */
    @Overwrite
    public void doRenderLayer(@NotNull AbstractClientPlayer player, float p_doRenderLayer_2_, float p_doRenderLayer_3_, float partialTicks, float p_doRenderLayer_5_, float p_doRenderLayer_6_, float p_doRenderLayer_7_, float p_doRenderLayer_8_) {
        boolean isLocalPlayer = player.equals(Minecraft.getMinecraft().thePlayer);
        ResourceLocation capeLocation = isLocalPlayer ? CustomCape.getActiveCape() : null;
        if (capeLocation == null) {
            capeLocation = player.getLocationCape();
        }

        if (player.hasPlayerInfo() && !player.isInvisible() && player.isWearing(EnumPlayerModelParts.CAPE) && capeLocation != null) {
            GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
            this.playerRenderer.bindTexture(capeLocation);
            GlStateManager.pushMatrix();
            GlStateManager.translate(0.0F, 0.0F, 0.125F);
            double dX = player.prevChasingPosX + (player.chasingPosX - player.prevChasingPosX) * (double) partialTicks - (player.prevPosX + (player.posX - player.prevPosX) * (double) partialTicks);
            double dY = player.prevChasingPosY + (player.chasingPosY - player.prevChasingPosY) * (double) partialTicks - (player.prevPosY + (player.posY - player.prevPosY) * (double) partialTicks);
            double dZ = player.prevChasingPosZ + (player.chasingPosZ - player.prevChasingPosZ) * (double) partialTicks - (player.prevPosZ + (player.posZ - player.prevPosZ) * (double) partialTicks);
            float yaw;
            if (isLocalPlayer) {
                yaw = RotationUtils.prevRenderYaw + (RotationUtils.renderYaw - RotationUtils.prevRenderYaw) * partialTicks;
            } else {
                yaw = player.prevRenderYawOffset + (player.renderYawOffset - player.prevRenderYawOffset) * partialTicks;
            }
            double sin = (double) MathHelper.sin(yaw * 3.1415927F / 180.0F);
            double cos = (double) (-MathHelper.cos(yaw * 3.1415927F / 180.0F));
            float pitchOffset = (float) dY * 10.0F;
            pitchOffset = MathHelper.clamp_float(pitchOffset, -6.0F, 32.0F);
            float forward = (float) (dX * sin + dZ * cos) * 100.0F;
            float side = (float) (dX * cos - dZ * sin) * 100.0F;
            if (forward < 0.0F) {
                forward = 0.0F;
            }

            float cameraYaw = player.prevCameraYaw + (player.cameraYaw - player.prevCameraYaw) * partialTicks;
            pitchOffset += MathHelper.sin((player.prevDistanceWalkedModified + (player.distanceWalkedModified - player.prevDistanceWalkedModified) * partialTicks) * 6.0F) * 32.0F * cameraYaw;
            if (player.isSneaking()) {
                pitchOffset += 25.0F;
            }

            GlStateManager.rotate(6.0F + forward / 2.0F + pitchOffset, 1.0F, 0.0F, 0.0F);
            GlStateManager.rotate(side / 2.0F, 0.0F, 0.0F, 1.0F);
            GlStateManager.rotate(-side / 2.0F, 0.0F, 1.0F, 0.0F);
            GlStateManager.rotate(180.0F, 0.0F, 1.0F, 0.0F);
            this.playerRenderer.getMainModel().renderCape(0.0625F);
            GlStateManager.popMatrix();
        }
    }
}
