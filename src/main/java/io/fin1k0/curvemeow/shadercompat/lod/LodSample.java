package io.fin1k0.curvemeow.shadercompat.lod;

import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.client.model.data.ModelData;

record LodSample(BlockState state, ModelData model, int blockLight, int skyLight, int cost) {}
