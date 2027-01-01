import java.nio.file.*;
import java.util.*;
import java.util.regex.*;
import jdk.jfr.consumer.*;

/** Java 21 source launcher. Pass a probe console log and the corresponding JFR. */
public class WorldSamples {
    private static final Pattern LAUNCHER = Pattern.compile(
        "cpw[.].*|java[.]lang[.](invoke|reflect).*|jdk[.]internal.*|net[.]neoforged[.]fml[.]loading.*"
        + "|net[.]minecraft[.]client[.](main[.]Main[.]main|Minecraft[.]run)");
    private static long marker(String log, String key) {
        Matcher m = Pattern.compile("PROBE " + key + " (\\d+)").matcher(log);
        if (!m.find()) throw new IllegalArgumentException("Missing " + key);
        long ms = Long.parseLong(m.group(1));
        if (m.find()) throw new IllegalArgumentException("Duplicate " + key);
        return ms;
    }

    public static void main(String[] args) throws Exception {
        String log = Files.readString(Path.of(args[0]));
        long start = marker(log, "sampleStartMs"), end = marker(log, "sampleEndMs");
        if (end - start < 19000) throw new IllegalArgumentException("Short sample");
        Map<String,Map<String,Integer>> samples = new TreeMap<>();
        Map<String,Long> allocation = new TreeMap<>();
        long pauses = 0;
        try (var recording = new RecordingFile(Path.of(args[1]))) {
            while (recording.hasMoreEvents()) {
                var e = recording.readEvent();
                long ms = e.getStartTime().toEpochMilli();
                if (ms < start || ms >= end) continue;
                String type = e.getEventType().getName();
                if (type.equals("jdk.GCPhasePause")) pauses += e.getDuration().toNanos();
                boolean alloc = type.equals("jdk.ObjectAllocationSample");
                if (!alloc && !type.equals("jdk.ExecutionSample") && !type.equals("jdk.NativeMethodSample")) continue;
                RecordedThread t = alloc ? e.getThread() : e.getThread("sampledThread");
                // JFR can retain the pre-rename "main" name for Java thread 1.
                if (t == null || e.getStackTrace() == null ||
                        !("Render thread".equals(t.getJavaName()) || t.getJavaThreadId() == 1)) continue;
                var methods = new LinkedHashSet<String>();
                for (var f : e.getStackTrace().getFrames()) {
                    if (f.isJavaFrame()) methods.add(f.getMethod().getType().getName()+"."+f.getMethod().getName());
                }
                if (methods.isEmpty()) continue;
                if (alloc) {
                    long weight = e.getLong("weight");
                    allocation.merge("total", weight, Long::sum);
                    for (String prefix : List.of("nl.smartstreamlabs.sbwdroneconfig.", "stepsword.mahoutsukai.")) {
                        if (methods.stream().anyMatch(m -> m.startsWith(prefix)))
                            allocation.merge(prefix, weight, Long::sum);
                    }
                    continue;
                }
                samples.computeIfAbsent(type+" leaf", k -> new HashMap<>()).merge(methods.getFirst(),1,Integer::sum);
                var inclusive = samples.computeIfAbsent(type+" inclusive", k -> new HashMap<>());
                methods.forEach(m -> inclusive.merge(m,1,Integer::sum));
            }
        }
        if (samples.isEmpty()) throw new IllegalArgumentException("No matching render samples");
        System.out.println("Window ms " + (end-start) + ", GC pauses starting in window ms " + pauses/1e6);
        System.out.println("Estimated render allocation bytes " + allocation);
        samples.forEach((kind,counts) -> {
            System.out.println(kind + (kind.endsWith(" leaf") ? " total "+counts.values().stream().mapToInt(i->i).sum() : ""));
            counts.entrySet().stream().filter(e -> kind.endsWith(" leaf") || !LAUNCHER.matcher(e.getKey()).matches())
                .sorted(Map.Entry.<String,Integer>comparingByValue().reversed()
                .thenComparing(Map.Entry.comparingByKey())).forEach(System.out::println);
        });
    }
}
