import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Random;

/** Differential replay of synchronous MTR generate(byte[]) on artificial terrain.
 * Counts calls at the simulated chunk source. No elapsed-time model or live hooks. */
public final class MtrColumnReplay {
    interface Provider {
        void prepare(Tile tile);
        boolean present(int x, int z, boolean required);
        void verify(Tile tile);
    }
    static Provider provider;
    enum Key { SATELLITE, DYNAMIC, MOTION_BLOCKING, FULL, BLOCK, SKY }
    enum Scene { DRY, MIXED, OCEAN, GAPS, EMPTY, CHANGING, SPECIAL, CAVE, BORDER, VOID, CALLBACK, UNPRIMED }
    enum Arm { STOCK, COLUMN, STALE, FORCE, NOOP, LEAK, COPY }
    record Pos(int x, int y, int z) {
        public int getX() { return x; }
        public int getZ() { return z; }
        public Pos below(int n) { return new Pos(x,y-n,z); }
        public Pos above() { return new Pos(x,y+1,z); }
    }
    interface Holder { Object value(); }
    record Effects(Tile tile, int shade) implements Holder {
        public Object value() { return this; }
        public Effects getSpecialEffects() { return this; }
        public Optional<Integer> getGrassColorOverride() {
            tile.tints |= 1 << (shade&1);
            return (shade&1)==0 ? Optional.empty() : Optional.of(0x809310);
        }
        public Optional<Integer> getFoliageColorOverride() {
            tile.tints |= (shade&2)==0 ? 4 : 8;
            return (shade&2)==0 ? Optional.empty() : Optional.of(0x219583);
        }
        public int getWaterColor() { return 0x204098+shade; }
    }

    static final class Pixel {
        static final Pixel VOID_AIR = new Pixel(0), WATER = new Pixel(0x2244cc);
        static final Pixel GRASS = new Pixel(0xaacd20), LEAF = new Pixel(0x93bb31);
        static final Pixel ROCK = new Pixel(0x7d7563), SAND = new Pixel(0xe3ce89);
        final int col;
        Pixel(int color) { col=color; }
        public Pixel defaultBlockState() { return this; }
        public Pixel getBlock() { return this; }
        public Pixel defaultMapColor() { return this; }
        public Pixel getMapColor(Tile world, Pos p) {
            world.observe(4,p.x,p.y,p.z,col);
            if (world.scene==Scene.CALLBACK) world.changed = true;
            return this;
        }
    }

    record Chunk(Tile tile, boolean special) {
        public boolean hasPrimedHeightmap(Key type) {
            tile.guards++;
            return tile.scene!=Scene.UNPRIMED;
        }
        public int getHeight(Key type, int x, int z) {
            check(type==Key.MOTION_BLOCKING && x==(tile.x&15) && z==(tile.z&15), "height coordinates");
            int top = tile.surface() + (special ? 8 : 0);
            tile.heights++;
            tile.observe(2,tile.x,top,tile.z,0);
            // Hostile fixture: a predicate during priming replaces the provider's answer.
            if (tile.scene==Scene.UNPRIMED) tile.changed=true;
            return top;
        }
        public Pixel getBlockState(Pos p) {
            check(p.x==tile.x && p.z==tile.z, "different column");
            tile.states++;
            if (p.y==tile.surface()) tile.topStates++;
            int v = p.x*31+p.z*17;
            int depth = switch (tile.scene) {
                case OCEAN, CALLBACK -> 17;
                case MIXED, GAPS -> Math.floorMod(v,18);
                default -> 0;
            };
            if (p.y==tile.surface()) tile.depths |= 1 << depth;
            Pixel pixel;
            if (special) pixel = Pixel.SAND;
            else if (tile.scene==Scene.CAVE && p.y>42+(v&3)) pixel = Pixel.VOID_AIR;
            else if (tile.surface()-p.y < depth) pixel = Pixel.WATER;
            else pixel = switch (v&3) {
                case 0 -> Pixel.GRASS;
                case 1 -> Pixel.LEAF;
                case 2 -> Pixel.ROCK;
                default -> Pixel.SAND;
            };
            tile.observe(3,p.x,p.y,p.z,pixel.col);
            return pixel;
        }
    }

    /** MTR, Level and ChunkSource share this receiver only in the replay.
     * The stock terrain methods and candidate see the same routing decisions. */
    abstract static class Tile {
        static final ArrayList<Pixel> GRASS_COLOR_BLOCKS = new ArrayList<>(List.of(Pixel.GRASS));
        static final ArrayList<Pixel> FOLIAGE_COLOR_BLOCKS = new ArrayList<>(List.of(Pixel.LEAF));
        final Tile world = this;
        final Chunk normal = new Chunk(this,false), special = new Chunk(this,true);
        int chunkX, chunkZ, y;
        Key mapType;
        Scene scene;
        Arm arm;
        int x, z, probes, resolutions, heights, states, topStates, biomes, lights;
        long trace;
        boolean trustedSource, changed;
        boolean routed;
        int used, guards, tints, depths;
        private Chunk retained;
        private int cx, cz, topX, topY, topZ;

        abstract byte[] generate(byte[] previous);
        abstract boolean hasChunk(int x, int z);
        abstract boolean resident(int x, int z);
        abstract int getHeight(Key type, int x, int z);
        abstract Pixel getBlockState(Pos pos);

        public static int posToSectionCoord(double v) { return (int)Math.floor(v) >> 4; }
        public static int blockToSectionCoord(int v) { return v >> 4; }
        public int getMinBuildHeight() { return -64; }
        public int getSeaLevel() { return 63; }
        public boolean isOutsideBuildHeight(Pos p) { return p.y < -64 || p.y >= 320; }
        public boolean isEmptyBlock(Pos p) { return getBlockState(p)==Pixel.VOID_AIR; }
        public Tile getChunkSource() { return this; }

        int surface() { return scene==Scene.VOID ? -65 : 132+Math.floorMod((x>>1)+z,7); }

        void observe(int kind, int a, int b, int c, int value) {
            trace = (((((trace*31+kind)*31+a)*31+b)*31+c)*31+value);
        }

        public Holder getBiome(Pos p) {
            biomes++;
            int shade = (p.x+2*p.y+4*p.z)&63;
            observe(5,p.x,p.y,p.z,shade);
            return new Effects(this,shade);
        }

        public int getBrightness(Key layer, Pos p) {
            lights++;
            int brightness = (layer==Key.BLOCK ? p.x : p.z)&15;
            observe(6,p.x,p.y,p.z,brightness);
            return brightness;
        }

        // Independent cost counter at the resolution boundary. SPECIAL models a
        // provider that answers a required lookup differently from a presence probe.
        private Chunk resolve(boolean required) {
            resolutions++;
            boolean loaded = routed ? provider.present(x>>4,z>>4,required) : switch (scene) {
                case EMPTY -> false;
                case GAPS -> Math.floorMod((x>>4)+2*(z>>4),5)>1;
                case CHANGING -> (z&7)!=2;
                default -> true;
            };
            if (!loaded && !required) return null;
            return (scene==Scene.SPECIAL && required) || changed ? special : normal;
        }

        // Called by ChunkSource.hasChunk for every z, including the north border.
        public Chunk getChunk(int u, int v, Key status, boolean required) {
            check(status==Key.FULL && !required, "unexpected loading request");
            x = chunkX*256 + probes/257;
            z = chunkZ*256 + probes%257 - 1;
            probes++;
            check((x>>4)==u && (z>>4)==v, "probe order");
            changed = false;
            Chunk found = resolve(false);
            observe(1,x,0,z,found==null ? 0 : 1);
            return found;
        }

        public Chunk getChunk(int u, int v) {
            check((x>>4)==u && (z>>4)==v, "lookup coordinates");
            return resolve(true);
        }

        // Candidate begins here. The fixture supplies the trust decision. A
        // production source with unknown hooks cannot assert this precondition.
        byte[] replay(byte[] previous) {
            try {
                byte[] data = generate(previous);
                return arm==Arm.COPY && data!=null ? data.clone() : data;
            } finally {
                retained = null;
            }
        }

        public boolean probe(int u, int v) {
            Chunk previous = retained;
            retained = null;
            if (mapType!=Key.SATELLITE || (!trustedSource && arm!=Arm.FORCE))
                return resident(u,v);
            retained = getChunk(u,v,Key.FULL,false);
            if (arm==Arm.STALE && u==cx && v==cz && previous!=null) retained = previous;
            cx = u;
            cz = v;
            return retained!=null;
        }

        public int columnHeight(Key type, int a, int b) {
            if (retained==null || (a>>4)!=cx || (b>>4)!=cz ||
                    a < -30000000 || a >= 30000000 || b < -30000000 || b >= 30000000 ||
                    (!retained.hasPrimedHeightmap(type) && arm!=Arm.FORCE)) {
                retained = null;
                return getHeight(type,a,b);
            }
            topX = a;
            topZ = b;
            used++;
            topY = arm==Arm.NOOP ? getHeight(type,a,b)-1 : retained.getHeight(type,a&15,b&15);
            return topY+1;
        }

        public Pixel columnState(Pos p) {
            Chunk current = retained;
            if (arm!=Arm.LEAK && arm!=Arm.STALE) retained = null;
            if (current==null || p.x!=topX || p.z!=topZ ||
                    (p.y!=topY && arm!=Arm.LEAK) || isOutsideBuildHeight(p))
                return getBlockState(p);
            used++;
            return arm==Arm.NOOP ? getBlockState(p) : current.getBlockState(p);
        }
    }

    private static MtrBytecode.Receivers receivers;
    private record Result(Tile tile, byte[] data, boolean unchanged, int covered) {}

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    // Decode independently of ImageConverter, including runs crossing rows.
    private static int[] pixels(byte[] data) {
        int[] result = new int[65536];
        if (data==null) return result;
        check(data.length%5==0,"broken run");
        int n=0;
        for (int i=0; i<data.length; i+=5) {
            int length = (data[i+4]&255)+1;
            int argb = (data[i]<<24) | ((data[i+1]&255)<<16) | ((data[i+2]&255)<<8) | (data[i+3]&255);
            Arrays.fill(result,n,n+length,argb);
            n += length;
        }
        check(n==65536,"truncated tile");
        return result;
    }

    private record GapPixels(int preserved, int transparent) {}

    private static GapPixels checkGaps(Tile tile, int[] result, int[] prior) {
        int preserved=0, transparent=0;
        for (int i=0; i<result.length; i++) {
            int col=(i%256)/16+tile.chunkX*16, row=(i/256)/16+tile.chunkZ*16;
            boolean loaded = Math.floorMod(col+2*row,5)>1;
            boolean afterGap = (i/256)%16==0 && Math.floorMod(col+2*(row-1),5)<2;
            if (!loaded || (afterGap && prior[i]!=0)) {
                check(result[i]==prior[i],"lost prior pixel after gap");
                if (loaded) {
                    preserved++;
                    if ((prior[i]>>>24)==0) transparent++;
                }
            } else check((result[i]>>>24)==255,"missed loaded pixel");
        }
        return new GapPixels(preserved,transparent);
    }

    private static Result run(Scene scene, Arm arm, byte[] prior) throws Exception {
        return run(scene, arm, prior, scene==Scene.BORDER ? 117187 : -2, -1, 48);
    }

    private static Result run(Scene scene, Arm arm, byte[] prior, int x, int z, int y) throws Exception {
        var receiver = arm==Arm.STOCK ? receivers.stock() : receivers.column();
        Tile tile = receiver.getConstructor().newInstance();
        tile.scene=scene;
        tile.arm=arm;
        tile.trustedSource=scene!=Scene.SPECIAL;
        tile.mapType=scene==Scene.CAVE ? Key.DYNAMIC : Key.SATELLITE;
        tile.chunkX=x;
        tile.chunkZ=z;
        tile.y=y;
        tile.routed = provider!=null && switch (scene) {
            case CHANGING, SPECIAL, UNPRIMED, CALLBACK -> false;
            default -> true;
        };
        if (tile.routed) provider.prepare(tile);
        byte[] input = prior==null ? null : prior.clone();
        byte[] data = tile.replay(input);
        if (tile.routed) provider.verify(tile);
        check(Arrays.equals(input,prior),"input mutated");
        check(tile.probes==65792,"missed column probes");
        int[] decoded = pixels(data);
        int covered = (int)Arrays.stream(decoded).filter(argb -> (argb>>>24)!=0).count();
        return new Result(tile,data,data==input,covered);
    }

    private static void compare(Result a, Result c) {
        check(Arrays.equals(a.data,c.data),"tile bytes");
        check(a.unchanged==c.unchanged,"identity");
        Tile stock=a.tile, candidate=c.tile;
        check(stock.trace==candidate.trace && stock.heights==candidate.heights &&
              stock.states==candidate.states && stock.biomes==candidate.biomes &&
              stock.lights==candidate.lights && stock.tints==candidate.tints &&
              stock.depths==candidate.depths,"terrain calls");
        check(stock.resolutions==stock.probes+stock.heights+stock.states,"stock lookup accounting");
        int expected = switch (stock.scene) {
            case CAVE, SPECIAL, UNPRIMED -> 0;
            default -> stock.heights + stock.topStates;
        };
        int guards = stock.scene==Scene.CAVE || stock.scene==Scene.SPECIAL ? 0 : stock.heights;
        check(stock.guards==0 && candidate.guards==guards,"heightmap guard counts");
        check(candidate.used==expected,"applications");
        check(stock.resolutions-candidate.resolutions==expected,"source counts");
    }

    private static byte[] pair(String name, Scene scene, byte[] previous, int expectedCoverage,
                               boolean same) throws Exception {
        var a = run(scene,Arm.STOCK,previous);
        var c = run(scene,Arm.COLUMN,previous);
        compare(a,c);
        check(a.unchanged==same && a.covered==expectedCoverage,"unexpected output "+name);
        if (scene==Scene.GAPS) {
            var gaps = checkGaps(c.tile,pixels(c.data),pixels(previous));
            check(gaps.preserved==(previous==null ? 0 : 1632),"first pixel coverage");
        }
        Tile t=a.tile;
        if (scene==Scene.BORDER) check(c.tile.used==128*(257+256),"world edge");
        if (scene==Scene.DRY) check(t.resolutions==197120 && c.tile.resolutions==65792,"dry counts");
        if (scene==Scene.MIXED) check(t.tints==15 && t.depths==(1<<18)-1,"missing tint or depth");
        if (scene==Scene.CAVE) check(t.lights==131072 && t.states>65536,"inactive dynamic scan");
        if (scene==Scene.VOID) check(t.states==0,"resolved out-of-height state");
        if (scene==Scene.OCEAN) check(t.states==65536*16 && t.biomes==65536,"depth limit");
        if (scene==Scene.CALLBACK) check(t.states==65536*3 && t.biomes==65536*2,"recursive water");
        System.out.printf("%-14s %8d %8d %7d %7d %8d %7d %7d %7d %s%n",name,t.resolutions,
                c.tile.resolutions,c.tile.guards,t.heights,t.states,t.biomes,t.lights,a.covered,a.unchanged);
        return c.data;
    }

    private static void reject(Result a, Result c, String reason) {
        try { compare(a,c); }
        catch (AssertionError e) {
            if (reason.equals(e.getMessage())) return;
            throw e;
        }
        throw new AssertionError("accepted mutation "+reason);
    }

    private static byte[] priorImage(Random random) throws IOException {
        var bytes = new ByteArrayOutputStream();
        var output = new DataOutputStream(bytes);
        for (int left=65536; left>0;) {
            int n = Math.min(left,1+random.nextInt(256));
            output.writeInt(switch (random.nextInt(6)) {
                case 0 -> 0;
                case 1 -> 1; // Transparent but present to ImageConverter.hasPixel.
                case 2 -> 0xff000000;
                default -> random.nextInt();
            });
            output.writeByte(n-1);
            left-=n;
        }
        return bytes.toByteArray();
    }

    private static void signedEdges() throws Exception {
        int[] edge = {-117189,-117188,-117187,-2,-1,0,1,117186,117187,117188};
        var random = new Random(670202);
        int transparent=0;
        for (Scene scene : Scene.values()) for (int i=0; i<edge.length; i++) {
            int x=edge[i], z=edge[(i*3+4)%edge.length], y=i%2==0 ? -67 : 48;
            byte[] prior = priorImage(random);
            var stock = run(scene,Arm.STOCK,prior,x,z,y);
            var column = run(scene,Arm.COLUMN,prior,x,z,y);
            try { compare(stock,column); }
            catch (AssertionError e) { throw new AssertionError(scene+" at "+x+","+z,e); }
            if (scene==Scene.GAPS)
                transparent+=checkGaps(column.tile,pixels(column.data),pixels(prior)).transparent;
        }
        check(transparent>0,"missing transparent first pixels");
        System.out.println("Seeded prior images at signed tile edges: "+Scene.values().length*edge.length
                +", preserved transparent first pixels: "+transparent);
    }

    public static void main(String[] args) throws Exception {
        receivers = MtrBytecode.load(args[0],args[1],provider==null ? null : args[2]);
        System.out.println("scene             stock   column  guards heights   states  biomes  lights covered same");
        pair("empty",Scene.EMPTY,null,0,true);
        byte[] dry = pair("first",Scene.DRY,null,65536,false);
        pair("unchanged",Scene.DRY,dry,65536,true);
        byte[] mixed = pair("water+edits",Scene.MIXED,dry,65536,false);
        byte[] gone = pair("unloaded",Scene.EMPTY,mixed,65536,true);
        check(Arrays.equals(dry,pair("revisit",Scene.DRY,gone,65536,false)),"revisit");
        byte[] partial = pair("partial",Scene.GAPS,null,39168,false);
        pair("partial-repeat",Scene.GAPS,partial,39168,true);
        pair("partial-edit",Scene.GAPS,dry,65536,false);
        pair("deep",Scene.OCEAN,null,65536,false);
        pair("cave",Scene.CAVE,null,65536,false);
        pair("provider",Scene.SPECIAL,null,65536,false);
        pair("unprimed",Scene.UNPRIMED,null,65536,false);
        pair("world-edge",Scene.BORDER,null,65536,false);
        pair("void",Scene.VOID,null,65536,false);
        pair("callback",Scene.CALLBACK,null,65536,false);
        pair("changing",Scene.CHANGING,null,65536-256*32,false);
        reject(run(Scene.CHANGING,Arm.STOCK,null),run(Scene.CHANGING,Arm.STALE,null),"tile bytes");
        reject(run(Scene.SPECIAL,Arm.STOCK,null),run(Scene.SPECIAL,Arm.FORCE,null),"tile bytes");
        reject(run(Scene.UNPRIMED,Arm.STOCK,null),run(Scene.UNPRIMED,Arm.FORCE,null),"tile bytes");
        reject(run(Scene.CALLBACK,Arm.STOCK,null),run(Scene.CALLBACK,Arm.LEAK,null),"tile bytes");
        Result stable = run(Scene.DRY,Arm.STOCK,dry);
        reject(stable,run(Scene.DRY,Arm.NOOP,dry),"source counts");
        reject(stable,run(Scene.DRY,Arm.COPY,dry),"identity");
        signedEdges();
        System.out.println("PASS: archived tile parity, direct source counts and six rejected mutations");
    }
}
