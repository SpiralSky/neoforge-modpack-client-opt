package dev.spiral.opt;

import java.awt.Color;
import java.lang.invoke.MethodHandles;
import java.util.*;
import java.util.jar.JarFile;
import org.junit.Test;
import org.objectweb.asm.*;
import org.objectweb.asm.commons.*;
import org.objectweb.asm.tree.*;
import static org.junit.Assert.*;
import static org.objectweb.asm.Opcodes.*;

/** Run both sides of MTR's own color and blending code with deterministic inputs. */
public class FlightPatchTest {
    public interface Holder { Object value(); }
    public record Pos(int depth) {
        public Pos below(int delta) { return new Pos(depth+delta); }
    }
    public static class Pixel {
        public static final Pixel WATER=new Pixel(0x253652);
        public final int col;
        Pixel(int color) { col=color; }
        public Pixel getBlock() { return this; }
        public Pixel defaultMapColor() { return this; }
        public Pixel getMapColor(World level,Pos p) { return this; }
    }
    public static class World {
        int reads, depth;
        Pixel ground;
        boolean override;
        public Pixel getBlockState(Pos p) { return p.depth<depth ? Pixel.WATER : ground; }
        public Holder getBiome(Pos p) { reads++; return () -> this; }
        public World getSpecialEffects() { return this; }
        public Optional<Integer> getGrassColorOverride() { return override ? Optional.of(0x154732) : Optional.empty(); }
        public Optional<Integer> getFoliageColorOverride() { return override ? Optional.of(0x314721) : Optional.empty(); }
        public int getWaterColor() { return 0x4060ff; }
    }
    public static abstract class Tile {
        static final Pixel grass=new Pixel(0x222222), leaf=new Pixel(0x555555);
        public static final ArrayList<Pixel> GRASS_COLOR_BLOCKS=new ArrayList<>(List.of(grass));
        public static final ArrayList<Pixel> FOLIAGE_COLOR_BLOCKS=new ArrayList<>(List.of(leaf));
        public World world=new World();
        public abstract Color getBlockColor(Pos pos);
    }
    private static ClassNode archived() throws Exception {
        var node=new ClassNode();
        try (var jar=new JarFile(System.getProperty("flight.mtr"))) {
            new ClassReader(jar.getInputStream(jar.getEntry("org/mtr/map/MapTileResource.class")))
                .accept(node,ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        }
        return node;
    }

    private static Tile tile(boolean patch) throws Exception {
        var node=archived();
        if (patch) assertTrue(FlightPatch.colors(node));
        var name="dev/spiral/opt/ColorFixture"+patch;
        var writer=new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        var parent=Type.getInternalName(Tile.class);
        writer.visit(V21,ACC_PUBLIC,name,null,parent,null);
        var ctor=writer.visitMethod(ACC_PUBLIC,"<init>","()V",null,null);
        ctor.visitCode();
        ctor.visitVarInsn(ALOAD,0);
        ctor.visitMethodInsn(INVOKESPECIAL,parent,"<init>","()V",false);
        ctor.visitInsn(RETURN);
        ctor.visitMaxs(0,0);
        ctor.visitEnd();
        var remap=new Remapper() {
            public String map(String t) {
                if (t.equals(node.name)) return name;
                return switch(t.substring(t.lastIndexOf('/')+1)) {
                    case "ObjectArrayList" -> "java/util/ArrayList";
                    case "Level","BlockGetter","Biome","BiomeSpecialEffects" -> Type.getInternalName(World.class);
                    case "Block","BlockState","MapColor" -> Type.getInternalName(Pixel.class);
                    case "BlockPos" -> Type.getInternalName(Pos.class);
                    case "Holder" -> Type.getInternalName(Holder.class);
                    default -> t;
                };
            }
        };
        for (var m:node.methods) {
            if (!Set.of("getBlockColor","blendColors").contains(m.name)) continue;
            var method=writer.visitMethod(ACC_PUBLIC | (m.access & ACC_STATIC),m.name,remap.mapMethodDesc(m.desc),null,null);
            m.accept(new MethodRemapper(method,remap));
        }
        writer.visitEnd();
        return (Tile)MethodHandles.lookup().defineClass(writer.toByteArray()).getConstructor().newInstance();
    }

    @Test public void colorsAndWaterDepth() throws Exception {
        var original=tile(false);
        var fast=tile(true);
        var plain=new Pixel(0xabcd12);
        for (var block:List.of(plain,Tile.grass,Tile.leaf)) {
            for (int depth=0;depth<=17;depth++) {
                for (boolean tint:List.of(false,true)) {
                    var w=fast.world=original.world=new World();
                    w.depth=depth;
                    w.ground=block;
                    w.override=tint;
                    var reference=original.getBlockColor(new Pos(0));
                    int expected=w.reads-(block==plain && depth<16 ? 1 : 0);
                    w.reads=0;
                    assertEquals(reference,fast.getBlockColor(new Pos(0)));
                    assertEquals(expected,w.reads);
                }
            }
        }
    }

    @Test public void changedLookupIsLeftAlone() throws Exception {
        var node=archived();
        var m=node.methods.stream().filter(x->x.name.equals("getBlockColor")).findFirst().orElseThrow();
        for (var n:m.instructions) if (n instanceof MethodInsnNode call && call.name.equals("getBiome"))
            call.name="different";
        var before=m.instructions.toArray();
        assertFalse(FlightPatch.colors(node));
        assertArrayEquals(before,m.instructions.toArray());
    }
}
