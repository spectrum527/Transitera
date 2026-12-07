package com.transitera.trera.forge.client;

import com.mojang.datafixers.util.Pair;
import com.transitera.trera.forge.util.TreraCoords;
import net.minecraft.client.model.ChestBoatModel;
import net.minecraft.client.model.ListModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.entity.BoatRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.vehicle.Boat;

/**
 * Forge 1.20.1 renderer for {@link com.transitera.trera.forge.entity.ElectricCargoBoatEntity}
 * binding vanilla's 128x128 {@link ChestBoatModel} to
 * {@code trera:textures/entity/boat/electric_cargo_boat.png} per {@code docs/DRONE_MODEL_UV.md}.
 */
public class ElectricCargoBoatRenderer extends BoatRenderer {

    private static final ResourceLocation TEXTURE =
            TreraCoords.id("textures/entity/boat/electric_cargo_boat.png");

    private final ListModel<Boat> chestBoatModel;

    public ElectricCargoBoatRenderer(EntityRendererProvider.Context context) {
        super(context, true);
        this.chestBoatModel = new ChestBoatModel(
                context.bakeLayer(ModelLayers.createChestBoatModelName(Boat.Type.OAK))
        );
    }

    @Override
    public Pair<ResourceLocation, ListModel<Boat>> getModelWithLocation(Boat boat) {
        return Pair.of(TEXTURE, this.chestBoatModel);
    }
}
