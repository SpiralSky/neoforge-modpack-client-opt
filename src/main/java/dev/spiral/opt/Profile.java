package dev.spiral.opt;

import com.google.gson.Gson;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import static java.nio.file.StandardCopyOption.*;

public final class Profile {
    private static final Map<String, LongSummaryStatistics> timings = new HashMap<>();
    private static final Map<String, Long> marks = new ConcurrentHashMap<>();
    private static final AtomicBoolean writing = new AtomicBoolean();
    private static long next;

    private static final boolean STARTUP=Boolean.getBoolean("opt.diagnostics");
    public static void phase(String name,long start) {
        long end=System.nanoTime();
        if (STARTUP) System.out.println("OPT phase "+name+" "+start+" "+end+" "+Thread.currentThread().threadId());
        span(name,start);
    }
    public static void mark(String name) {
        if (STARTUP) System.out.println("OPT mark "+name+" "+System.nanoTime());
        if (Settings.INSTANCE.profile())
            marks.put(name, ManagementFactory.getRuntimeMXBean().getUptime());
    }
    public static void count(String name) { if (Settings.INSTANCE.profile()) record(name, 0); }
    public static void span(String name, long start) { if (Settings.INSTANCE.profile()) record(name, System.nanoTime() - start); }

    private static synchronized void record(String name, long ns) {
        if (Settings.INSTANCE.profile())
            timings.computeIfAbsent(name, k -> new LongSummaryStatistics()).accept(ns);
    }

    public static synchronized void snapshot() {
        if (!Settings.INSTANCE.profile() || System.nanoTime() < next || !writing.compareAndSet(false,true)) return;
        next = System.nanoTime() + 5_000_000_000L;
        Map<String,Object> stats = new TreeMap<>();
        timings.forEach((k,v) -> stats.put(k, Map.of("count",v.getCount(),"totalNs",v.getSum(),"maxNs",v.getMax())));
        var data = Map.of("uptimeMs", Map.copyOf(marks), "spans", stats);
        Thread.startVirtualThread(() -> {
            try {
                Path path = Path.of("logs/iliekguns67-opt-profile.json");
                Path tmp = Files.createTempFile(path.getParent(), "profile", ".tmp");
                try {
                    Files.writeString(tmp, new Gson().toJson(data));
                    Files.move(tmp, path, ATOMIC_MOVE, REPLACE_EXISTING);
                } finally { Files.deleteIfExists(tmp); }
            } catch (IOException e) {
                System.err.println("iliekguns67_opt profile unavailable: " + e);
            } finally { writing.set(false); }
        });
    }
}
