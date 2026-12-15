package com.transitera.trera.forge.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.transitera.trera.forge.entity.CargoDroneEntity;
import com.transitera.trera.forge.util.TreraCoords;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;

/**
 * Forge 1.20.1 entity renderer for {@link CargoDroneEntity} supporting both {@code STANDARD} and
 * {@code HEAVY} variants with spinning rotors and {@code 1.15F} heavy scaling per
 * {@code docs/DRONE_MODEL_UV.md}, using JOML {@link Axis}.
 */
public class CargoDroneRenderer extends EntityRenderer<CargoDroneEntity> {

    public static final ResourceLocation STANDARD_TEXTURE =
            TreraCoords.id("textures/entity/drone/transport_drone.png");
    public static final ResourceLocation HEAVY_TEXTURE =
            TreraCoords.id("textures/entity/drone/heavy_transport_drone.png");

    private final CargoDroneModel model;

    public CargoDroneRenderer(EntityRendererProvider.Context context) {
        super(context);
        this.shadowRadius = 0.45F;
        this.model = new CargoDroneModel(context.bakeLayer(CargoDroneModel.LAYER_LOCATION));
    }

    @Override
    public void render(
            CargoDroneEntity entity,
            float entityYaw,
            float partialTicks,
            PoseStack poseStack,
            MultiBufferSource buffer,
            int packedLight
    ) {
        poseStack.pushPose();
        var flight = entity.flightPose(partialTicks);
        float scale = flight.scale();
        poseStack.translate(0.0F, flight.lift() + 0.44F * scale, 0.0F);
        poseStack.mulPose(Axis.YP.rotationDegrees(flight.turn()));
        poseStack.mulPose(Axis.XP.rotationDegrees(flight.pitch()));
        poseStack.translate(0.0F, 1.061F * scale, 0.0F);
        poseStack.scale(-scale, -scale, scale);
        model.configure(entity.isHeavy(), flight.rotorTime() * 0.9F);

        ResourceLocation texture = getTextureLocation(entity);
        VertexConsumer consumer = buffer.getBuffer(RenderType.entityCutoutNoCull(texture));
        this.model.renderToBuffer(poseStack, consumer, packedLight, OverlayTexture.NO_OVERLAY, 1.0F, 1.0F, 1.0F, 1.0F);

        poseStack.popPose();
        super.render(entity, entityYaw, partialTicks, poseStack, buffer, packedLight);
    }

    @Override
    public ResourceLocation getTextureLocation(CargoDroneEntity entity) {
        return entity.isHeavy() ? HEAVY_TEXTURE : STANDARD_TEXTURE;
    }
}
