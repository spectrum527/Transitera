package com.transitera.trera.client;

import com.transitera.trera.core.LogisticsConstants;
import com.transitera.trera.entity.CargoDroneEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;

/**
 * NeoForge 1.21.1 renderer for {@link CargoDroneEntity} supporting both STANDARD and HEAVY variants.
 */
public final class CargoDroneRenderer extends EntityRenderer<CargoDroneEntity> {

    public static final ResourceLocation STANDARD_TEXTURE = ResourceLocation.fromNamespaceAndPath(
            LogisticsConstants.MOD_ID, "textures/entity/drone/transport_drone.png"
    );
    public static final ResourceLocation HEAVY_TEXTURE = ResourceLocation.fromNamespaceAndPath(
            LogisticsConstants.MOD_ID, "textures/entity/drone/heavy_transport_drone.png"
    );

    private final CargoDroneModel model;

    public CargoDroneRenderer(EntityRendererProvider.Context context) {
        super(context);
        this.model = new CargoDroneModel(context.bakeLayer(CargoDroneModel.LAYER_LOCATION));
        this.shadowRadius = 0.45F;
    }

    @Override
    public ResourceLocation getTextureLocation(CargoDroneEntity entity) {
        return entity.isHeavy() ? HEAVY_TEXTURE : STANDARD_TEXTURE;
    }

    @Override
    public void render(
            CargoDroneEntity entity,
            float entityYaw,
            float partialTick,
            PoseStack poseStack,
            MultiBufferSource bufferSource,
            int packedLight
    ) {
        poseStack.pushPose();
        var flight = entity.flightPose(partialTick);
        float scale = flight.scale();
        poseStack.translate(0.0F, flight.lift() + 0.44F * scale, 0.0F);
        poseStack.mulPose(Axis.YP.rotationDegrees(flight.turn()));
        poseStack.mulPose(Axis.XP.rotationDegrees(flight.pitch()));
        poseStack.translate(0.0F, 1.061F * scale, 0.0F);
        poseStack.scale(-scale, -scale, scale);
        boolean heavy = entity.isHeavy();
        model.configurePose(heavy, entity.isAirborne(), flight.rotorTime());

        ResourceLocation texture = getTextureLocation(entity);
        VertexConsumer consumer = bufferSource.getBuffer(RenderType.entityCutoutNoCull(texture));
        model.renderToBuffer(poseStack, consumer, packedLight, OverlayTexture.NO_OVERLAY);
        poseStack.popPose();

        super.render(entity, entityYaw, partialTick, poseStack, bufferSource, packedLight);
    }
}
