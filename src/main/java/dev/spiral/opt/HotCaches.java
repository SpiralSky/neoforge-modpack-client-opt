package dev.spiral.opt;

import java.io.IOException;
import java.nio.file.*;
import java.util.Properties;

/** Client-thread only. A chunk replacement can change both biome and block lookups. */
public final class HotCaches {
    public interface Tile { void opt$ready(boolean value); }
    public static long spriteLists, skySamples, cornerHits, skippedSets, singleLayers, waypointCopies, expiryStops;
    public static long fogSamples, quartFastLookups;
    public static long cullArgsVisits;

    public static void countCullArgs() {
        if (COUNT) cullArgsVisits++;
    }
    public static final java.util.concurrent.atomic.LongAdder sbwResolverMatches =
            new java.util.concurrent.atomic.LongAdder();
    public static long plain, unboxed;
    public static long chunks, blocks, outlineHits, fogHits, tileReads;
    public static final boolean COUNT = Boolean.getBoolean("opt.diagnostics");

    public static final class Structural {
        private static final java.util.concurrent.atomic.AtomicLongArray hits =
            new java.util.concurrent.atomic.AtomicLongArray(6);
        public static void hit(int index) { hits.incrementAndGet(index); }
    }

    public static void snapshot() {
        if (COUNT) TextureScan.snapshot();
        if (COUNT && spriteLists>0) System.out.println("OPT spriteLists "+spriteLists);
        if (COUNT) System.out.println("OPT skySamples "+skySamples);
        if (COUNT) System.out.println("OPT v19 "+Structural.hits);
        System.out.println("OPT v18 "+cornerHits+" "+skippedSets+" "+singleLayers+" "+waypointCopies+" "+expiryStops);
        System.out.println("OPT caches "+outlineHits+" "+fogHits+" "+tileReads);
    }

    static Properties flags(Path file) {
        var p = new Properties();
        try {
            if (Files.notExists(file)) {
                Path directory = file.getParent();
                if (directory != null) Files.createDirectories(directory);
                try {
                    Files.writeString(file, Settings.DEFAULTS, StandardOpenOption.CREATE_NEW);
                } catch (FileAlreadyExistsException existing) {
                    // Another launch created the config. Read it without replacing it.
                }
            }
            try (var reader = Files.newBufferedReader(file)) {
                p.load(reader);
            }
            if (Boolean.parseBoolean(p.getProperty("enabled"))) return p;
        } catch (IOException | IllegalArgumentException e) {
            System.err.println("iliekguns67_opt disabled: " + e);
        }
        return new Properties();
    }

    public static final class Misses {
        private final long[] positions = new long[64];
        private long tick, version, generation;
        private int size;

        public void clear() { size=0; }
        public boolean contains(long now, long block, long chunk, long pos) {
            if (tick!=now || version!=block || generation!=chunk) {
                size=0;
                tick=now;
                version=block;
                generation=chunk;
            }
            for (int i=0;i<size;i++) if (positions[i]==pos) return true;
            return false;
        }
        public void add(long pos) {
            if (size<positions.length) positions[size++]=pos;
        }
    }
}
