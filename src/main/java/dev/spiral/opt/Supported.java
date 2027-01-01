package dev.spiral.opt;

import net.neoforged.fml.ModList;

final class Supported {
    static final boolean OK=has("iris","1.8.14-beta.1+mc1.21.1") &&
        has("sodium","0.8.15+mc1.21.1");
    static boolean has(String id,String version) {
        return ModList.get().getModContainerById(id)
            .map(m->version.equals(m.getModInfo().getVersion().toString())).orElse(false);
    }
}
