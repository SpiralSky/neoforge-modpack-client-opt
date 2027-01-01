package dev.spiral.opt.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.spiral.opt.*;
import java.io.*;
import java.nio.file.Path;
import java.util.*;
import minecrafttransportsimulator.mcinterface.InterfaceManager;
import minecrafttransportsimulator.rendering.*;
import net.neoforged.fml.loading.LoadingModList;
import org.spongepowered.asm.mixin.*;

@Pseudo
@Mixin(value = ModelParserOBJ.class, remap = false)
abstract class MtsObj {
    @Unique private static final String opt$roster = LoadingModList.get().getMods().stream()
        .map(m -> m.getModId() + "=" + m.getVersion()).sorted().toList().toString();

    @WrapMethod(method = "parseModelInternal")
    private List<RenderableVertices> opt$parse(String path, Operation<List<RenderableVertices>> original) {
        if (!Settings.INSTANCE.cache()) return original.call(path);
        long start = System.nanoTime();
        MeshCache cache = null;
        try (InputStream stream = InterfaceManager.coreInterface.getPackResource(path)) {
            if (stream != null) {
                cache = new MeshCache(Path.of("cache/iliekguns67/obj"), opt$roster, path, stream);
                var meshes = cache.read();
                if (meshes != null) {
                    List<RenderableVertices> result = new ArrayList<>(meshes.size());
                    for (var mesh : meshes) result.add(new RenderableVertices(mesh.name(), mesh.data(), true));
                    Profile.span("objHit", start);
                    return result;
                }
            }
        } catch (IOException | RuntimeException e) { Profile.count("cacheReadErrors"); }
        // Preserve parser exceptions, including invalid pack resources.
        var result = original.call(path);
        if (cache != null && result != null) {
            try {
                cache.write(result.stream().map(v -> new MeshCache.Mesh(v.name, v.vertices)).toList());
            } catch (IOException | RuntimeException e) { Profile.count("cacheWriteErrors"); }
        }
        Profile.span("objMiss", start);
        return result;
    }
}
