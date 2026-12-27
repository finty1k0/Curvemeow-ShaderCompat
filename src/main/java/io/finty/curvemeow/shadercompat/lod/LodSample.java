package io.finty.curvemeow.shadercompat.lod;

import io.finty.curvemeow.render.SectionGeometry;

import net.minecraft.world.level.block.state.BlockState;

record LodSample(BlockState state, SectionGeometry.Input input, int blockLight, int skyLight) {
    int cost() {
        return input.design().shape().mesh().triangles().size()
                + input.design().decals().size() * 8;
    }
}
