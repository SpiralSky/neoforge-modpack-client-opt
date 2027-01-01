package dev.spiral.opt;

import java.lang.invoke.*;
import java.util.*;
import java.util.jar.JarFile;
import java.util.stream.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import static org.objectweb.asm.Opcodes.*;

/** Fixed traces and alternating controls. No game classes loaded or initialized. */
public final class FlightMicro {
    // Lift just the four pure arithmetic methods, preserving the installed bytecode.
    static MethodHandle vanilla() throws Exception {
        String fixture = "dev/spiral/opt/DistanceFixture";
        var writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        writer.visit(V21, ACC_PUBLIC, fixture, null, "java/lang/Object", null);
        int found = 0;
        try (var jar = new JarFile(System.getProperty("flight.vanilla"))) {
            for (String path : List.of("world/level/biome/BiomeManager","util/LinearCongruentialGenerator","util/Mth")) {
                var node = new ClassNode();
                try (var in = jar.getInputStream(jar.getEntry("net/minecraft/"+path+".class"))) {
                    new ClassReader(in).accept(node, ClassReader.SKIP_DEBUG);
                }
                for (var m : node.methods) {
                    if (!Set.of("getFiddledDistance(JIIIDDD)D","getFiddle(J)D","next(JJ)J","square(D)D")
                            .contains(m.name+m.desc)) continue;
                    for (var ins : m.instructions)
                        if (ins instanceof MethodInsnNode call && call.owner.startsWith("net/minecraft/"))
                            call.owner = fixture;
                    m.access = ACC_PUBLIC | ACC_STATIC;
                    m.accept(writer);
                    found++;
                }
            }
        }
        if (found != 4) throw new IllegalStateException("Changed arithmetic fixture");
        writer.visitEnd();
        var lookup = MethodHandles.lookup();
        return lookup.findStatic(lookup.defineClass(writer.toByteArray()), "getFiddledDistance",
                MethodType.fromMethodDescriptorString("(JIIIDDD)D", null));
    }

    static final MethodHandle REFERENCE;
    static {
        try { REFERENCE = vanilla(); }
        catch (Exception e) { throw new ExceptionInInitializerError(e); }
    }

    private static final int N = 8192;
    private static final int[] xyz = new int[N*3];
    private static final long SEED = -877344832628L;
    private static volatile double sink;
    private static final List<Object> entities = new ArrayList<>();
    private static volatile HashSet<Object> snapshot;
    private record Mob(int id) {}

    private static void trace(String name) {
        var random = new Random(1701);
        for (int i=0; i<N; i++) {
            int range = (i & 1)==0 ? 16 : 32;
            boolean tick = name.equals("animate");
            int side = name.equals("xaero") ? 16 : 64;
            xyz[3*i] = -300 + (tick ? random.nextInt(range)-random.nextInt(range) : i%side);
            xyz[3*i+1] = 68 + (tick ? random.nextInt(range)-random.nextInt(range) : random.nextInt(3));
            xyz[3*i+2] = 700 + (tick ? random.nextInt(range)-random.nextInt(range) : i/side);
        }
    }

    private static double corners(boolean candidate, QuartCache cache) throws Throwable {
        double sum = 0;
        for (int n=0; n<xyz.length; n+=3) {
            int a=xyz[n]-2, b=xyz[n+1]-2, c=xyz[n+2]-2;
            for (int i=0; i<8; i++) {
                int u=i>>2, v=(i>>1)&1, w=i&1;
                int x=(a>>2)+u, y=(b>>2)+v, z=(c>>2)+w;
                double dx=(a&3)*0.25-u, dy=(b&3)*0.25-v, dz=(c&3)*0.25-w;
                sum += candidate && cache.owned() ? cache.distance(SEED,x,y,z,dx,dy,dz)
                    : (double) REFERENCE.invokeExact(SEED,x,y,z,dx,dy,dz);
            }
        }
        return sum;
    }

    private static void listener(boolean candidate) {
        for (int i=0; i<512; i++) {
            snapshot = candidate && Presence.noMahou(entities) ? null :
                new HashSet<>(StreamSupport.stream(entities.spliterator(),false).collect(Collectors.toSet()));
        }
    }

    private static double measure(boolean event, boolean candidate, int repeats) throws Throwable {
        var cache = new QuartCache();
        long start = System.nanoTime();
        for (int i=0; i<repeats; i++) {
            if (event) listener(candidate);
            else sink = corners(candidate, cache);
        }
        return (System.nanoTime()-start)/(double)(repeats*(event ? 512 : N*8));
    }

    public static void main(String[] args) throws Throwable {
        for (int i=0; i<128; i++) entities.add(new Mob(i));
        for (String name : List.of("animate","mtr","xaero","events")) {
            trace(name);
            boolean event = name.equals("events");
            if (!event && corners(false,null) != corners(true,new QuartCache())) throw new AssertionError(name);
            for (int i=0; i<12; i++) measure(event, i%2==1, 3);
            double[][] arms = new double[4][15];
            for (int i=0; i<15; i++)
                for (int j=0; j<4; j++) arms[j][i] = measure(event,j==1 || j==2,event ? 4 : 8);
            for (var arm : arms) Arrays.sort(arm);
            System.out.printf(Locale.ROOT,"%s A1 %.3f C1 %.3f C2 %.3f A2 %.3f ns/call%n",
                name,arms[0][7],arms[1][7],arms[2][7],arms[3][7]);
        }
    }
}
