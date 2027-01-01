package dev.spiral.opt.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.*;
import com.mojang.blaze3d.vertex.*;
import dev.spiral.opt.Retained;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(MeshData.SortState.class)
abstract class SortedQuads {
    @WrapOperation(method="buildSortedIndexBuffer",at=@At(value="INVOKE",
        target="Lcom/mojang/blaze3d/vertex/VertexSorting;sort([Lorg/joml/Vector3f;)[I"))
    private int[] opt$order(VertexSorting sorter,Vector3f[] centers,Operation<int[]> original) {
        return Retained.order(sorter,centers,original);
    }
}
