package dev.spiral.opt;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.function.Predicate;
import java.util.jar.JarFile;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.CubicSampler;
import net.minecraft.world.phys.Vec3;
import org.junit.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.BasicVerifier;
import static org.junit.Assert.*;

public class TailSpikePatchTest {
    private static final String SAMPLER = "net/minecraft/util/CubicSampler.gaussianSampleVec3";

    @Test public void fogChangesOnlyOnePinnedCall() throws Exception {
        var owner = read("kit.client", FogCubicSamplerPatch.TARGET);
        var method = method(owner, "setupColor");
        var expected = new ArrayList<>(calls(method));
        expected.set(expected.indexOf(SAMPLER), "dev/spiral/opt/FogCubicSamplerPatch.sample");
        verifyBinding(owner, method, FogCubicSamplerPatch::apply);
        assertEquals(expected, calls(method));
        assertTrue(calls(method(owner, "lambda$setupColor$0")).contains(
                "net/minecraft/client/renderer/DimensionSpecialEffects.getBrightnessDependentFogColor"));
    }

    @Test public void fogRetainsFetchOrderExactBitsAndNestedCalls() {
        var rng = new Random(45);
        for (int i = 0; i < 64; i++) {
            var point = new Vec3(i - 32 + rng.nextDouble(), i % 8 - 4, 16.0 - i + rng.nextDouble());
            var vanillaOrder = new ArrayList<String>();
            var fastOrder = new ArrayList<String>();
            var ordinary = CubicSampler.gaussianSampleVec3(point, (x, y, z) -> {
                vanillaOrder.add(x + "/" + y + "/" + z);
                return color(x, y, z);
            });
            var fast = FogCubicSamplerPatch.sample(point, (x, y, z) -> {
                if (fastOrder.isEmpty()) {
                    assertBits(CubicSampler.gaussianSampleVec3(Vec3.ZERO, TailSpikePatchTest::color),
                            FogCubicSamplerPatch.sample(Vec3.ZERO, TailSpikePatchTest::color));
                }
                fastOrder.add(x + "/" + y + "/" + z);
                return color(x, y, z);
            });
            assertEquals(vanillaOrder, fastOrder);
            assertEquals(216, fastOrder.size());
            assertBits(ordinary, fast);
        }
    }

    @Test public void fogUsesVirtualScalingForModdedVectors() {
        var point = new Vec3(1.5, -3.25, 4.5);
        var custom = new Vec3(2, 3, 4) {
            @Override public Vec3 scale(double weight) {
                return new Vec3(x * weight, y * weight * 2, z * weight);
            }
        };
        assertBits(CubicSampler.gaussianSampleVec3(point, (x, y, z) -> custom),
                FogCubicSamplerPatch.sample(point, (x, y, z) -> custom));
    }

    @Test public void sbwChangesOnlyTheTwoPinnedComparisons() throws Exception {
        assertTrue(TextureScan.pinned(Path.of(System.getProperty("flight.sbwResolver")), SbwResolverNoToStringPatch.JAR));
        for (String target : List.of(SbwResolverNoToStringPatch.ENTITY, SbwResolverNoToStringPatch.ITEM)) {
            var owner = read("flight.sbwResolver", target);
            var method = method(owner, target.equals(SbwResolverNoToStringPatch.ENTITY) ? "entityTypeMatches" : "stackMatches");
            var expected = new ArrayList<>(calls(method));
            expected.remove("net/minecraft/resources/ResourceLocation.toString");
            expected.set(expected.indexOf("java/lang/String.equals"), "dev/spiral/opt/SbwResolverNoToStringPatch.matchesId");
            verifyBinding(owner, method, SbwResolverNoToStringPatch::apply);
            assertEquals(expected, calls(method));
        }
    }

    @Test public void sbwMatchesTheOriginalLiteralStringSemantics() {
        for (String name : List.of("minecraft:air", "minecraft:", "superbwarfare:monitor", "x:path/to_name")) {
            var id = ResourceLocation.parse(name);
            for (String input : Arrays.asList(name, null, "", "air", ":air", "*", "minecraft:*",
                    "Minecraft:air", "minecraft:air:", "minecraft;air", "x:path/TO_NAME", name + " ")) {
                assertEquals(id.toString().equals(input), SbwResolverNoToStringPatch.matchesId(id, input));
            }
        }
    }

    private static Vec3 color(int x, int y, int z) {
        return new Vec3((x & 15) / 15.0, (y & 31) / 31.0, (z & 255) / 255.0).scale(0.37);
    }

    private static void assertBits(Vec3 a, Vec3 b) {
        assertEquals(Double.doubleToRawLongBits(a.x), Double.doubleToRawLongBits(b.x));
        assertEquals(Double.doubleToRawLongBits(a.y), Double.doubleToRawLongBits(b.y));
        assertEquals(Double.doubleToRawLongBits(a.z), Double.doubleToRawLongBits(b.z));
    }

    private static List<String> calls(MethodNode method) {
        return Arrays.stream(method.instructions.toArray()).filter(MethodInsnNode.class::isInstance)
                .map(n -> (MethodInsnNode) n).map(c -> c.owner + "." + c.name).toList();
    }

    private static ClassNode read(String property, String target) throws Exception {
        try (var jar = new JarFile(System.getProperty(property))) {
            var owner = new ClassNode();
            var entry = jar.getJarEntry(target.replace('.', '/') + ".class");
            new ClassReader(jar.getInputStream(entry)).accept(owner, ClassReader.EXPAND_FRAMES);
            return owner;
        }
    }

    private static MethodNode method(ClassNode node, String name) {
        return node.methods.stream().filter(m -> m.name.equals(name)).findFirst().orElseThrow();
    }

    private static void verifyBinding(ClassNode owner, MethodNode method, Predicate<ClassNode> patch) throws Exception {
        var change = new InsnNode(Opcodes.NOP);
        method.instructions.insert(change);
        String altered = CurioKeyPatch.fingerprint(method);
        assertFalse(patch.test(owner));
        assertEquals(altered, CurioKeyPatch.fingerprint(method));
        method.instructions.remove(change);
        assertTrue(patch.test(owner));
        new Analyzer<>(new BasicVerifier()).analyze(owner.name, method);
        assertFalse(patch.test(owner));
    }
}
