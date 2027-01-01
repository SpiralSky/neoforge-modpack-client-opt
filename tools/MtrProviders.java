import java.nio.file.Path;
import java.util.HashMap;
import java.util.EnumMap;
import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.lang.management.ManagementFactory;
import java.util.concurrent.atomic.AtomicReferenceArray;
import java.util.jar.JarFile;

import net.minecraft.launchwrapper.Launch;
import net.minecraft.launchwrapper.LaunchClassLoader;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.launch.MixinTweaker;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.mixin.Mixins;
import org.spongepowered.asm.mixin.transformer.Proxy;

/** Offline only. Transform bytes, then lift just the provider path onto controlled storage.
 * Neither the game nor a mod entry point is launched or defined as a class. */
public final class MtrProviders implements MtrColumnReplay.Provider {
    private static final String CACHE = "net/minecraft/client/multiplayer/ClientChunkCache";
    private static final String STORAGE = CACHE+"$Storage";
    private static final String CHUNK = "net/minecraft/world/level/chunk/LevelChunk";
    private static final String PLOTS = "dev/ryanhcode/sable/api/sublevel/SubLevelContainer";
    private static final String RAIL = "com/railwayteam/railways/content/conductor/";
    private static final String FULL = "Lnet/minecraft/world/level/chunk/status/ChunkStatus;";

    static final class Coord {
        public final int x,z;
        Coord(int x,int z) { this.x=x; this.z=z; }
    }
    static final class Cell {
        final Coord pos;
        final Map<MtrColumnReplay.Key,Object> heights = new EnumMap<>(MtrColumnReplay.Key.class);
        Cell(Coord p) {
            pos=p;
            heights.put(MtrColumnReplay.Key.MOTION_BLOCKING,this);
        }
        public Coord getPos() { return pos; }
    }

    abstract static class Grid {
        final int chunkRadius=17, viewRange=35;
        volatile int viewCenterX, viewCenterZ;
        final AtomicReferenceArray<Cell> chunks = new AtomicReferenceArray<>(viewRange*viewRange);
        abstract boolean inRange(int x, int z);
        abstract int getIndex(int x, int z);
        abstract Cell getChunk(int slot);
        void put(int x, int z, Cell cell) { chunks.set(getIndex(x,z),cell); }
    }

    abstract static class Plots {
        int logPlotSize, logSideLength, originX, originZ;
        Cell plot;
        static Plots getContainer(Plots p) { entries++; return p; }
        abstract boolean inBounds(int x, int z);
        Cell getChunk(Coord pos) { return plot; }
    }

    abstract static class Cache {
        volatile Grid storage;
        Plots level;
        final Cell emptyChunk = new Cell(new Coord(0,0));
        abstract Cell getChunk(int x, int z, MtrColumnReplay.Key status, boolean load);
        Cell at(int x, int z, boolean load) { return getChunk(x,z,MtrColumnReplay.Key.FULL,load); }
    }

    private static int entries, misses;
    private int absent;
    private static boolean mounted;
    private static Grid camera;
    static boolean isPlayerMountedOnCamera() { misses++; return mounted; }
    static Grid getCameraStorage() { return camera; }
    private final Cache cache;

    private static void require(boolean ok, String reason) {
        if (!ok) throw new AssertionError(reason);
    }

    private MtrProviders(String[] args) throws Exception {
        // No game classpath. LaunchWrapper supplies only the offline Mixin bytecode service.
        Launch.blackboard = new HashMap<>();
        Launch.classLoader = new LaunchClassLoader(new java.net.URL[0]);
        Launch.classLoader.addURL(Path.of(".").toUri().toURL());
        for (int i : new int[]{2,1,3,4,5,6,7})
            Launch.classLoader.addURL(Path.of(args[i]).toUri().toURL());
        try (var neo = new JarFile(args[2]); var sable = new JarFile(args[3])) {
            MtrBytecode.read(neo,CACHE,"6a7dfbf2a9a1c928a1638545858e5d807bd61ed52c612a39eab4737d585c51c6");
            var storage = MtrBytecode.read(neo,STORAGE,"095a112e145fb4d837cb49d3931fcb0ae4ea45cc794a0438aefe37fed551729b");
            var plots = MtrBytecode.read(sable,PLOTS,"b80934d4a48fe234dfc59d5fec78d511628e6c0ab9152e8359440cf454684ad5");
            new MixinTweaker();
            MixinEnvironment.getCurrentEnvironment().setSide(MixinEnvironment.Side.CLIENT);
            Mixins.addConfigurations("probe-sable.mixins.json","probe-railways-common.mixins.json");
            String name = CACHE.replace('/','.');
            byte[] input = Launch.classLoader.getClassBytes(name);
            byte[] bytes = new Proxy().transform(name,name,input);
            var merged = new ClassNode();
            new ClassReader(bytes).accept(merged,ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);

            var names = Map.ofEntries(
                    Map.entry(CACHE,"ReplayCache"), Map.entry(STORAGE,"MtrProviders$Grid"),
                    Map.entry(CHUNK,"MtrProviders$Cell"),
                    Map.entry("net/minecraft/world/level/ChunkPos","MtrProviders$Coord"),
                    Map.entry("net/minecraft/world/level/chunk/status/ChunkStatus","MtrColumnReplay$Key"),
                    Map.entry("net/minecraft/client/multiplayer/ClientLevel","MtrProviders$Plots"),
                    Map.entry(PLOTS,"MtrProviders$Plots"),
                    Map.entry("dev/ryanhcode/sable/api/sublevel/ClientSubLevelContainer","MtrProviders$Plots"),
                    Map.entry(RAIL+"ClientHandler","MtrProviders"),
                    Map.entry(RAIL+"ConductorPossessionController","MtrProviders"));
            var grid = new MtrBytecode("ReplayGrid","MtrProviders$Grid",names);
            grid.copy(storage,"inRange(II)Z");
            grid.copy(storage,"getIndex(II)I");
            grid.copy(storage,"getChunk(I)L"+CHUNK+";");
            var construct = grid.define().asSubclass(Grid.class).getConstructor();
            var container = new MtrBytecode("ReplayPlots","MtrProviders$Plots",names);
            container.copy(plots,"inBounds(II)Z");
            var lookup = new MtrBytecode("ReplayCache","MtrProviders$Cache",names);
            lookup.copy(merged,"getChunk(II"+FULL+"Z)L"+CHUNK+";");
            lookup.copy(merged,"isValidChunk(L"+CHUNK+";II)Z");
            int copied=0;
            for (var method : merged.methods) {
                if (method.name.endsWith("$getChunk") || method.name.endsWith("$onGetChunk")
                        || method.name.endsWith("$getPlotContainer")) {
                    lookup.copy(merged,method.name+method.desc);
                    copied++;
                }
            }
            require(copied==3,"missing or ambiguous transformed handlers");
            cache = lookup.define().asSubclass(Cache.class).getConstructor().newInstance();
            cache.storage = construct.newInstance();
            camera = construct.newInstance();
            cache.level = container.define().asSubclass(Plots.class).getConstructor().newInstance();
        }
    }

    private void both(Cell result, int fallback) {
        entries=misses=0;
        require(cache.at(-3,2,false)==result && cache.at(-3,2,true)==result,"provider identity");
        require(entries==2 && misses==fallback,"provider callback order");
    }

    private void routes() {
        Cell main = new Cell(new Coord(-3,2)), other = new Cell(main.pos);
        var plots = cache.level;
        cache.level=null;
        try {
            cache.at(-3,2,false);
            throw new AssertionError("missing Sable container accepted");
        } catch (IllegalStateException expected) {
            require("Plot container not found in level".equals(expected.getMessage()),"wrong exception");
        }
        cache.level=plots;
        mounted=true;
        camera.put(-3,2,other);
        cache.storage.put(-3,2,main);
        both(main,0); // Ordinary hit returns before camera storage.
        plots.originX=-3;
        plots.originZ=2;
        plots.plot=other;
        both(other,0);
        plots.plot=null;
        both(cache.emptyChunk,0); // Positive Sable placeholder, even with load=false.
        plots.originX=Integer.MAX_VALUE;
        cache.storage.put(-3,2,new Cell(new Coord(32,2))); // Same ring slot, wrong coordinates.
        both(other,2);
        Cell probe=cache.at(-3,2,false);
        camera.put(-3,2,main);
        require(probe!=cache.at(-3,2,true),"missed replacement between lookups");
        camera.put(-3,2,new Cell(new Coord(-3,37)));
        require(cache.at(-3,2,false)==null && cache.at(-3,2,true)==cache.emptyChunk,"miss contract");
        mounted=false;
        System.out.println("PASS: transformed Sable, ordinary, camera, stale slot, missing and replacement routes");
    }

    private void fill(int x, int z, MtrColumnReplay.Scene scene) {
        absent=0;
        cache.storage.viewCenterX=x+8;
        cache.storage.viewCenterZ=z+8;
        for (int a=x;a<x+16;a++) for (int b=z-1;b<z+16;b++) {
            boolean loaded = switch (scene) {
                case EMPTY -> false;
                case GAPS -> Math.floorMod(a+2*b,5)>1;
                default -> true;
            };
            cache.storage.put(a,b,loaded ? new Cell(new Coord(a,b)) : null);
        }
        entries=misses=0;
    }

    public void prepare(MtrColumnReplay.Tile tile) {
        fill(tile.chunkX*16,tile.chunkZ*16,tile.scene);
    }

    public boolean present(int x, int z, boolean required) {
        Cell value=cache.at(x,z,required);
        require(value!=cache.emptyChunk,"unexpected required fallback");
        if (value==null) absent++;
        return value!=null;
    }

    public void verify(MtrColumnReplay.Tile tile) {
        require(entries==tile.resolutions,"transformed entry count");
        require(misses==absent,"unexpected camera path");
    }

    // Isolate only lookup and the added priming check. No terrain, palette,
    // drawing, patch dispatch or assumptions about live eligibility costs.
    private long lookupPass(boolean column) {
        long sum=0;
        for (int x=-512;x<-256;x++) for (int z=-257;z<0;z++) {
            int u=x>>4, v=z>>4;
            Cell present=cache.at(u,v,false);
            boolean reuse=column && present.heights.get(MtrColumnReplay.Key.MOTION_BLOCKING)!=null;
            Cell height=reuse ? present : cache.at(u,v,true);
            sum+=height.pos.x;
            if (z>=-256) sum+=(reuse ? present : cache.at(u,v,true)).pos.z;
        }
        return sum;
    }

    private void measure() {
        fill(-512>>4,-256>>4,MtrColumnReplay.Scene.DRY);
        var thread=ManagementFactory.getThreadMXBean();
        require(thread.isCurrentThreadCpuTimeSupported() && thread.isThreadCpuTimeEnabled(),"CPU clock");
        long expected=lookupPass(false);
        long[][] times=new long[4][15];
        for (int i=-8;i<15;i++) for (int arm=0;arm<4;arm++) {
            boolean column=arm==1 || arm==2;
            entries=misses=0;
            long start=thread.getCurrentThreadCpuTime();
            long sum=lookupPass(column);
            long elapsed=thread.getCurrentThreadCpuTime()-start;
            require(sum==expected && misses==0 && entries==(column ? 65792 : 197120),
                    "lookup work entries="+entries+" misses="+misses+" sum="+sum);
            if (i>=0) times[arm][i]=elapsed;
        }
        for (long[] arm:times) Arrays.sort(arm);
        double drift=Math.abs(times[3][7]/(double)times[0][7]-1);
        System.out.printf(Locale.ROOT,
                "Isolated dry lookup CPU ms (median of 15) A1 %.3f C1 %.3f C2 %.3f A2 %.3f drift %.2f%% %s%n",
                times[0][7]/1e6,times[1][7]/1e6,times[2][7]/1e6,times[3][7]/1e6,
                100*drift,drift>=.10 ? "VETO" : "diagnosis only");
    }

    public static void main(String[] args) throws Exception {
        var provider=new MtrProviders(args);
        provider.routes();
        MtrColumnReplay.provider=provider;
        MtrColumnReplay.main(args);
        provider.measure();
    }
}
