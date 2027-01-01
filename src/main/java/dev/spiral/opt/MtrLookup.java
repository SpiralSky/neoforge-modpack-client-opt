package dev.spiral.opt;

import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import org.mtr.MTR;
import org.mtr.client.MinecraftClientData;
import org.mtr.core.data.Platform;
import org.mtr.core.data.Station;

public final class MtrLookup {
    public static Station findStation(BlockPos block) {
        return MtrFastPath.findStation(MinecraftClientData.getInstance().stations,
                block,MTR::blockPosToPosition,Station::inArea);
    }
    public static void findClosePlatform(BlockPos block,int radius,Consumer<Platform> consumer) {
        var position=MTR.blockPosToPosition(block);
        MtrFastPath.findClosePlatform(MinecraftClientData.getInstance().platforms,
                position,radius,p -> p,Platform::closeTo,Platform::getApproximateClosestDistance,consumer);
    }
}
