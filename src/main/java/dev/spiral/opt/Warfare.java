package dev.spiral.opt;

import com.atsuishio.superbwarfare.event.ClientEventHandler;
import com.atsuishio.superbwarfare.init.ModItems;
import java.util.Optional;
import net.minecraft.world.entity.player.Player;
import top.theillusivec4.curios.api.type.capability.ICuriosItemHandler;

public final class Warfare {
    public static void tick(Player player) {
        // The caller discards the result. Preserve potentially observable world reads.
        if (player.isCrouching()) ClientEventHandler.isProne(player);
    }
    public static boolean thermal(Optional<ICuriosItemHandler> inventory) {
        return inventory.isPresent() && inventory.get().findFirstCurio(ModItems.THERMAL_IMAGING_GOGGLES.get()).isPresent();
    }
}
