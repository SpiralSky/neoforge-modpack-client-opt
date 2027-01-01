import jdk.jfr.consumer.*;
import java.nio.file.*;
import java.util.*;

// Count each owner at most once per sample. Nested owners can overlap.
class Census {
    static final Map<String,String> owners = Map.of(
        "MTS OBJ","minecrafttransportsimulator.rendering.ModelParserOBJ",
        "Create","com.simibubi.create.", "MTR","org.mtr.", "EMI","dev.emi.emi.",
        "TACZ","com.tacz.", "Mixin","org.spongepowered.asm.mixin.",
        "model","net.minecraft.client.resources.model.", "atlas","net.minecraft.client.renderer.texture.",
        "classload","java.lang.ClassLoader", "shaders","net.minecraft.client.renderer.ShaderInstance");

    public static void main(String[] args) throws Exception {
        for (String tag : args) {
            var counts = new TreeMap<String,Integer>();
            int samples = 0, collections = 0;
            DoubleSummaryStatistics machine = new DoubleSummaryStatistics();
            DoubleSummaryStatistics client = new DoubleSummaryStatistics();
            long pauses = 0;
            long end = Long.MAX_VALUE;
            String log = Files.readString(Path.of(tag + ".log"));
            double seconds = Double.parseDouble(log.split("Game took ")[1].split(" seconds")[0]);
            try (var recording = new RecordingFile(Path.of(tag + ".jfr"))) {
                while (recording.hasMoreEvents()) {
                    var e = recording.readEvent();
                    String type = e.getEventType().getName();
                    if (type.equals("jdk.JVMInformation")) end = e.getLong("jvmStartTime") + Math.round(seconds * 1000);
                    if (e.getStartTime().toEpochMilli() > end) continue;
                    if (type.equals("jdk.CPULoad")) {
                        machine.accept(e.getFloat("machineTotal"));
                        client.accept(e.getFloat("jvmUser") + e.getFloat("jvmSystem"));
                    }
                    if (type.equals("jdk.GarbageCollection")) {
                        collections++;
                        pauses += e.getDuration("sumOfPauses").toNanos();
                    }
                    if (!type.equals("jdk.ExecutionSample") || e.getStackTrace() == null) continue;
                    samples++;
                    var seen = new HashSet<String>();
                    for (var frame : e.getStackTrace().getFrames()) {
                        String cl = frame.getMethod().getType().getName();
                        owners.forEach((owner,prefix) -> {
                            if (cl.startsWith(prefix) && seen.add(owner)) counts.merge(owner,1,Integer::sum);
                        });
                    }
                }
            }
            if (end == Long.MAX_VALUE) throw new IllegalStateException("No JVM start");
            System.out.printf("%s machine=%.1f%% JVM=%.1f%% %n",tag,100*machine.getAverage(),100*client.getAverage());
            System.out.println(tag + " samples=" + samples + " GC=" + collections + " pausesMs=" + pauses/1e6 + " " + counts);
        }
    }
}
