import java.nio.file.Path;
import java.time.Instant;
import java.util.*;
import jdk.jfr.consumer.*;

/** Emit only the fields needed for offline frame correlation. Time is epoch ns. */
public class FrameEvents {
    static long nanos(Instant t) {
        return t.getEpochSecond()*1_000_000_000L+t.getNano();
    }

    private static boolean client(RecordedThread t) {
        return t.getJavaThreadId()==1 || "Render thread".equals(t.getJavaName());
    }

    public static void main(String[] args) throws Exception {
        long from = Long.parseLong(args[1]), until = Long.parseLong(args[2]);
        boolean ledger = args.length > 3 && args[3].equals("ledger");
        boolean fresh = args.length > 3 && args[3].equals("fresh");
        Map<String,Long> allocation = new TreeMap<>();
        try (var recording = new RecordingFile(Path.of(args[0]))) {
            while (recording.hasMoreEvents()) {
                var e = recording.readEvent();
                long start = nanos(e.getStartTime()), end = nanos(e.getEndTime());
                if (ledger && start < from) launchEvents(e);
                if (e.getEventType().getName().equals("jdk.JVMInformation")) {
                    String argsLine = e.getString("jvmArguments");
                    for (String flag : argsLine.split(" "))
                        if (flag.startsWith("-Xmx") || flag.startsWith("-Xms") || flag.startsWith("-Dopt.") ||
                            flag.startsWith("-Dsun.tools.attach.") || flag.startsWith("-XX:ActiveProcessorCount") ||
                            flag.contains("UseG1GC") || flag.contains("MaxGCPauseMillis") || flag.contains("UseStringDeduplication"))
                            System.out.println("setting\t"+flag+"\ttrue");
                }
                if (e.getEventType().getName().equals("jdk.InitialEnvironmentVariable")) {
                    String key = e.getString("key");
                    if (key.equals("MALLOC_ARENA_MAX") || key.equals("MALLOC_TRIM_THRESHOLD_"))
                        System.out.println("setting\t"+key+"\t"+e.getString("value"));
                }
                // Observe settling from the existing recording, separately from
                // the measured frame window. Never include its allocation weights.
                if (start < from && end >= from-30_000_000_000L) {
                    String name=e.getEventType().getName();
                    if (name.equals("jdk.GCPhasePause"))
                        System.out.println("settleGC\t"+start+"\t"+end);
                    if (name.equals("jdk.ExecutionSample") || name.equals("jdk.NativeMethodSample")) {
                        var thread=e.getThread("sampledThread");
                        if (thread!=null && client(thread) && e.getStackTrace()!=null) {
                            boolean model=e.getStackTrace().getFrames().stream().anyMatch(f -> f.isJavaFrame() &&
                                f.getMethod().getType().getName().startsWith("net.minecraft.client.resources.model."));
                            System.out.println("settleSample\t"+start+"\t"+model);
                        }
                    }
                }
                if (end < from || start >= until) continue;
                String type = e.getEventType().getName().substring(4);
                if (type.equals("GCPhasePause")) {
                    System.out.println("pause\t"+start+"\t"+end);
                    continue;
                }
                if (type.equals("GCHeapSummary") && "After GC".equals(e.getString("when"))) {
                    System.out.println("heap\t"+start+"\t"+e.getLong("heapUsed")+"\t"+e.getLong("heapSpace.committedSize"));
                    continue;
                }
                boolean sampled = type.equals("ExecutionSample") || type.equals("NativeMethodSample");
                boolean alloc = type.equals("ObjectAllocationSample");
                if (!sampled && !alloc && !(end-start >= 5_000_000 &&
                        Set.of("JavaMonitorEnter","JavaMonitorWait","ThreadPark","ThreadSleep",
                               "FileRead","FileWrite").contains(type))) continue;
                var t = sampled ? e.getThread("sampledThread") : e.getThread();
                if (t == null || e.getStackTrace() == null) continue;
                boolean render = client(t);
                boolean prep=t.getJavaName()!=null && t.getJavaName().startsWith("quad-pack-");
                if (!render && !prep && !"Server thread".equals(t.getJavaName())) continue;
                var methods = new ArrayList<String>();
                for (var f : e.getStackTrace().getFrames())
                    if (f.isJavaFrame()) methods.add(f.getMethod().getType().getName()+"."+f.getMethod().getName());
                if (methods.isEmpty()) continue;
                if (alloc) {
                    if (!render) continue;
                    long weight = e.getLong("weight");
                    if (fresh) {
                        System.out.println("renderAlloc\t"+start+"\t"+weight+"\t"+
                            e.getClass("objectClass").getName()+"\t"+
                            String.join(" > ",methods.subList(0,Math.min(32,methods.size()))));
                    }
                    allocation.merge("total",weight,Long::sum);
                    for (String prefix : List.of("nl.smartstreamlabs.sbwdroneconfig.","stepsword.mahoutsukai.",
                                                  "net.neoforged.neoforge.client.extensions.IVertexConsumerExtension.putBulkData",
                                                  "dev.spiral.opt.Pipeline.submit","dev.spiral.opt."))
                        if (methods.stream().anyMatch(m -> m.startsWith(prefix)))
                            allocation.merge(prefix,weight,Long::sum);
                    continue;
                }
                String stage = methods.contains("net.minecraft.client.Minecraft.tick") ? "tick" :
                    methods.contains("net.minecraft.client.renderer.GameRenderer.render") ? "render" : "other";
                System.out.println("stack\t"+start+"\t"+end+"\t"+(render?"client":prep?t.getJavaName():"server")+"\t"+
                    type+"\t"+stage+"\t"+String.join(" > ",methods.subList(0,Math.min(args.length > 3 || render && !sampled ? 32 : 5,methods.size()))));
            }
        }
        allocation.forEach((name,weight) -> System.out.println("allocation\t"+name+"\t"+weight));
    }

    // Startup work runs on resource workers too. Emit observations, not timers.
    private static void launchEvents(RecordedEvent e) {
        String type = e.getEventType().getName();
        if (type.equals("jdk.JVMInformation"))
            System.out.println("jvmMs\t" + e.getLong("jvmStartTime"));
        if (type.equals("minecraft.LoadWorld"))
            System.out.println("loadNs\t" + e.getDuration().toNanos());
        if (!(type.equals("jdk.ExecutionSample") || type.equals("jdk.NativeMethodSample"))
                || e.getStackTrace() == null) return;
        for (var f : e.getStackTrace().getFrames()) {
            if (!f.isJavaFrame()) continue;
            var m = f.getMethod();
            String method = m.getType().getName() + "." + m.getName();
            if (method.equals("net.minecraft.client.resources.model.ModelBakery.bakeModels")
                    || method.equals("net.minecraft.client.renderer.texture.Stitcher.stitch")) {
                System.out.println(m.getName() + "\t" + e.getStartTime().toEpochMilli());
                break;
            }
        }
    }
}
