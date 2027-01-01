import java.lang.invoke.MethodHandles;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;
import java.util.jar.JarFile;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.commons.MethodRemapper;
import org.objectweb.asm.commons.SimpleRemapper;
import org.objectweb.asm.tree.ClassNode;

import static org.objectweb.asm.Opcodes.*;

/** Lift a closed set of archived methods into a synthetic receiver. Never initialize a mod. */
final class MtrBytecode {
    private static final String TILE = "org/mtr/map/MapTileResource";
    private static final String IMAGE = TILE+"$ImageConverter";
    private static final String CACHE = "org/mtr/cache/CachedFileResource";
    private static final String LEVEL = "net/minecraft/world/level/Level";
    private static final String SOURCE = "net/minecraft/world/level/chunk/ChunkSource";
    private static final String CLIENT = "net/minecraft/client/multiplayer/ClientLevel";
    private static final String FAST = "org/mtr/libraries/it/unimi/dsi/fastutil/";
    private static final String FIXTURE = "MtrColumnReplay$Tile";

    static ClassNode read(JarFile jar, String name, String digest) throws Exception {
        var node = new ClassNode();
        try (var input = jar.getInputStream(jar.getJarEntry(name+".class"))) {
            byte[] bytes = input.readAllBytes();
            if (!digest.equals(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))))
                throw new IllegalStateException("Changed replay input "+name);
            new ClassReader(bytes).accept(node, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        }
        return node;
    }

    private final ClassWriter out = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
    private final SimpleRemapper types;

    MtrBytecode(String name, String parent, Map<String,String> names) {
        out.visit(V21, ACC_PUBLIC, name, null, parent, null);
        types = new SimpleRemapper(names);
        if (!parent.equals("java/lang/Object")) {
            var ctor = out.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
            ctor.visitCode();
            ctor.visitVarInsn(ALOAD,0);
            ctor.visitMethodInsn(INVOKESPECIAL,parent,"<init>","()V",false);
            ctor.visitInsn(RETURN);
            ctor.visitMaxs(0,0);
            ctor.visitEnd();
        }
    }

    void copy(ClassNode owner, String signature) {
        var m = owner.methods.stream().filter(x -> (x.name+x.desc).equals(signature)).findFirst().orElseThrow();
        // Source and world share the fixture receiver. Their hasChunk implementations
        // differ, so preserve both by renaming just the source declaration and call.
        String name = owner.name.equals(SOURCE) ? "resident" : m.name;
        var target = out.visitMethod(ACC_PUBLIC | (m.access & ACC_STATIC), name,
                types.mapMethodDesc(m.desc), null, null);
        m.accept(new MethodRemapper(target, types));
    }

    Class<?> define() throws Exception {
        out.visitEnd();
        return MethodHandles.lookup().defineClass(out.toByteArray());
    }

    record Receivers(Class<? extends MtrColumnReplay.Tile> stock,
                     Class<? extends MtrColumnReplay.Tile> column) {}

    static Receivers load(String mtr, String client, String neo) throws Exception {
        try (var mod = new JarFile(mtr); var mc = new JarFile(client);
             var nf = neo==null ? null : new JarFile(neo)) {
            var tile = read(mod, TILE, "db85906b93ed8c9c506dd9e754a123df759590606cfc9dd41c50fc9c6020dbbf");
            var image = read(mod, IMAGE, "08c01887f459213aa7d17082df7402dd3f0f5246bcfcf03811092ad054508fab");
            var cache = read(mod, CACHE, "39b3c01f57769e84751dbf46ff2a8ccf823944e3aa057fb58214dadd7ac1e47f");
            var level = nf==null ? read(mc, LEVEL, "6fd1548246f4681d2ba0d4df5c4d365cd9c17e2a01ee98a2e62bbae3b923e781")
                    : read(nf, LEVEL, "b1537f7158047988447618650612f84596030e86952cb888dd91e70ba4214518");
            var source = read(mc, SOURCE, "b96d73bcb059b36fcd40018c74a5fabdaac3298e6ad4426008f7ab85d9942cbb");
            var local = nf==null ? read(mc, CLIENT, "dbb3aeb22752b95527719a5e20ee35a0c8f530498a5bca9fd2de2714e1d0f3f4")
                    : read(nf, CLIENT, "75ba059841ae6e711a83a686665ffd7980f028887af2b965f5a86380603973cd");

            var codec = new MtrBytecode("ReplayImage", "java/lang/Object", Map.of(
                    IMAGE,"ReplayImage", CACHE,"ReplayImage", TILE,"ReplayImage",
                    FAST+"bytes/ByteArrayList","it/unimi/dsi/fastutil/bytes/ByteArrayList"));
            for (var field : image.fields)
                codec.out.visitField(ACC_PUBLIC, field.name, field.desc, null, null).visitEnd();
            for (var m : image.methods) codec.copy(image, m.name+m.desc);
            for (var m : tile.methods) if (m.name.startsWith("access$")) codec.copy(tile, m.name+m.desc);
            for (var m : cache.methods)
                if (m.name.equals("getInt") || m.name.equals("writeImage") || m.name.equals("writeInt"))
                    codec.copy(cache, m.name+m.desc);
            codec.define();

            var names = new java.util.HashMap<String,String>();
            names.put(IMAGE, "ReplayImage");
            names.put(FAST+"objects/ObjectArrayList", "java/util/ArrayList");
            names.put("org/mtr/map/MapTileProvider$MapType", "MtrColumnReplay$Key");
            for (String s : new String[]{"world/level/Level","world/level/BlockGetter",
                    "world/level/chunk/ChunkSource","core/SectionPos"})
                names.put("net/minecraft/"+s, FIXTURE);
            for (String s : new String[]{"block/Block","block/Blocks","block/state/BlockState","material/MapColor"})
                names.put("net/minecraft/world/level/"+s, "MtrColumnReplay$Pixel");
            for (String s : new String[]{"levelgen/Heightmap$Types","LightLayer","chunk/status/ChunkStatus"})
                names.put("net/minecraft/world/level/"+s, "MtrColumnReplay$Key");
            names.put("net/minecraft/core/BlockPos", "MtrColumnReplay$Pos");
            names.put("net/minecraft/core/Holder", "MtrColumnReplay$Holder");
            for (String s : new String[]{"Biome","BiomeSpecialEffects"})
                names.put("net/minecraft/world/level/biome/"+s, "MtrColumnReplay$Effects");
            for (String s : new String[]{"ChunkAccess","LevelChunk"})
                names.put("net/minecraft/world/level/chunk/"+s, "MtrColumnReplay$Chunk");
            // Two separate classes. Only the candidate changes the three MTR
            // calls. Nothing in Level or ChunkSource goes through the shortcut.
            names.put(SOURCE+".hasChunk(II)Z", "resident");
            var receivers = new java.util.ArrayList<Class<? extends MtrColumnReplay.Tile>>();
            for (boolean column : new boolean[]{false,true}) {
                String name = column ? "ReplayColumn" : "ReplayStock";
                names.put(TILE, name);
                if (column) {
                    names.put(SOURCE+".hasChunk(II)Z", "probe");
                    names.put(LEVEL+".getHeight(Lnet/minecraft/world/level/levelgen/Heightmap$Types;II)I",
                            "columnHeight");
                    names.put(LEVEL+".getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;",
                            "columnState");
                }
                var replay = new MtrBytecode(name, FIXTURE, names);
                replay.copy(source,"hasChunk(II)Z");
                replay.copy(local,"hasChunk(II)Z");
                replay.copy(level,"getHeight(Lnet/minecraft/world/level/levelgen/Heightmap$Types;II)I");
                replay.copy(level,"getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;");
                replay.copy(tile,"generate([B)[B");
                replay.copy(tile,"getBlockColor(Lnet/minecraft/core/BlockPos;)Ljava/awt/Color;");
                replay.copy(tile,"blendColors(Ljava/awt/Color;ILjava/awt/Color;I)Ljava/awt/Color;");
                receivers.add(replay.define().asSubclass(MtrColumnReplay.Tile.class));
            }
            return new Receivers(receivers.get(0), receivers.get(1));
        }
    }
}
