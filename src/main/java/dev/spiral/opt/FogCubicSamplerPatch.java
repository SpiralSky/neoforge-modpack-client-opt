package dev.spiral.opt;

import java.security.NoSuchAlgorithmException;
import net.minecraft.util.CubicSampler.Vec3Fetcher;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import static org.objectweb.asm.Opcodes.INVOKESTATIC;

public final class FogCubicSamplerPatch {
    static final String TARGET = "net.minecraft.client.renderer.FogRenderer";
    private static final String SETUP = "(Lnet/minecraft/client/Camera;FLnet/minecraft/client/multiplayer/ClientLevel;IF)V";
    private static final String SAMPLE = "(Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/util/CubicSampler$Vec3Fetcher;)Lnet/minecraft/world/phys/Vec3;";
    private static final String BODY = "b973b01785ddb29bf86ff94bcbbdd1733b8dbd9f7399935b76a45417f8764874";
    private static final double[] KERNEL = {0, 1, 4, 6, 4, 1, 0};

    private FogCubicSamplerPatch() {}

    static boolean apply(ClassNode node) {
        if (!node.name.equals(TARGET.replace('.', '/'))) return false;
        var methods = node.methods.stream().filter(m -> m.name.equals("setupColor") && m.desc.equals(SETUP)).toList();
        if (methods.size() != 1) return false;
        var method = methods.getFirst();
        try {
            if (!method.tryCatchBlocks.isEmpty() || !BODY.equals(CurioKeyPatch.fingerprint(method))) return false;
        } catch (NoSuchAlgorithmException | RuntimeException changed) {
            return false;
        }
        for (var instruction : method.instructions) {
            if (instruction instanceof MethodInsnNode call && call.getOpcode() == INVOKESTATIC
                    && call.owner.equals("net/minecraft/util/CubicSampler")
                    && call.name.equals("gaussianSampleVec3") && call.desc.equals(SAMPLE)) {
                method.instructions.set(call, new MethodInsnNode(INVOKESTATIC,
                        "dev/spiral/opt/FogCubicSamplerPatch", "sample", SAMPLE, false));
                return true;
            }
        }
        return false;
    }

    // Retain the original fetcher, including each dimension's per-sample fog color transform.
    public static Vec3 sample(Vec3 point, Vec3Fetcher fetcher) {
        if (HotCaches.COUNT) HotCaches.fogSamples++;
        int x = Mth.floor(point.x());
        int y = Mth.floor(point.y());
        int z = Mth.floor(point.z());
        double fx = point.x() - x, fy = point.y() - y, fz = point.z() - z;
        double red = 0, green = 0, blue = 0, total = 0;
        for (int i = 0; i < 6; i++) {
            double wx = Mth.lerp(fx, KERNEL[i + 1], KERNEL[i]);
            for (int j = 0; j < 6; j++) {
                double wy = Mth.lerp(fy, KERNEL[j + 1], KERNEL[j]);
                for (int k = 0; k < 6; k++) {
                    double weight = wx * wy * Mth.lerp(fz, KERNEL[k + 1], KERNEL[k]);
                    total += weight;
                    Vec3 color = fetcher.fetch(x - 2 + i, y - 2 + j, z - 2 + k);
                    if (color.getClass() == Vec3.class) {
                        red += color.x * weight;
                        green += color.y * weight;
                        blue += color.z * weight;
                    } else {
                        // A modded dimension can return a vector with its own scaling behavior.
                        Vec3 scaled = color.scale(weight);
                        red += scaled.x;
                        green += scaled.y;
                        blue += scaled.z;
                    }
                }
            }
        }
        double inverse = 1.0 / total;
        return new Vec3(red * inverse, green * inverse, blue * inverse);
    }
}
