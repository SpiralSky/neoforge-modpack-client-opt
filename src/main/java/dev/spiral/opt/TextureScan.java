package dev.spiral.opt;

import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.util.HexFormat;

/** Only the render thread accesses the index. Each region owns its own 8x8 slots. */
public final class TextureScan {
    public interface Dirty {
        void opt$bind();
        boolean opt$dirty();
        void opt$dirty(boolean value);
    }

    private static final String SHA = "6a42b6f01bd96b496e5fcc07d4541bad1a699d9ec8ad58ad40d5dcfe23a7d4c7";
    static boolean pinned(Path jar) {
        return pinned(jar, SHA);
    }
    static boolean pinned(Path jar, String expected) {
        try (var in = Files.newInputStream(jar)) {
            var digest = MessageDigest.getInstance("SHA-256");
            in.transferTo(new DigestOutputStream(OutputStream.nullOutputStream(),digest));
            return expected.equals(HexFormat.of().formatHex(digest.digest()));
        } catch (IOException | GeneralSecurityException | SecurityException unavailable) {
            return false;
        }
    }

    private final Object[] tiles = new Object[64], leaves = new Object[64];
    private static long hits, skips, bypasses;

    public Object lookup(int index, Object tile) {
        if (tiles[index]!=tile) return null;
        if (HotCaches.COUNT) hits++;
        return leaves[index];
    }
    public void remember(int index, Object tile, Object leaf) {
        tiles[index]=tile;
        leaves[index]=leaf;
    }
    public static void bypass() { if (HotCaches.COUNT) bypasses++; }
    public static void cleanRead() { if (HotCaches.COUNT) skips++; }
    static void snapshot() {
        System.out.println("OPT xaero hits="+hits+" skips="+skips+" bypasses="+bypasses);
    }
}
