import java.nio.file.Path;
import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;
import jdk.jfr.consumer.*;

/** java tools/RestDrill.java FILE [inclusive-start exclusive-end] */
class RestDrill {
    static final Map<String,Long> stacks=new HashMap<>(), sites=new HashMap<>(), calls=new HashMap<>();
    static void print(String title, Map<String,Long> data, int limit) {
        System.out.println(title);
        data.entrySet().stream().sorted(Map.Entry.<String,Long>comparingByValue().reversed()
            .thenComparing(Map.Entry::getKey)).limit(limit)
            .forEach(e -> System.out.println(e.getValue()+" "+e.getKey()));
    }
    public static void main(String[] args) throws Exception {
        Instant start=args.length==1?Instant.MIN:Instant.parse(args[1]);
        Instant end=args.length==1?Instant.MAX:Instant.parse(args[2]);
        long render=0, callbacks=0, processor=0, pre=0, bytes=0, largest=0;
        String outlier="";
        try(var file=new RecordingFile(Path.of(args[0]))) {
            while(file.hasMoreEvents()) {
                var e=file.readEvent();
                if(e.getStartTime().isBefore(start)||!e.getStartTime().isBefore(end)) continue;
                String type=e.getEventType().getName();
                if(type.equals("jdk.GCPhasePause") || (type.startsWith("jdk.GCPhasePauseLevel")
                        && e.getDuration().toMillis()>=10))
                    System.out.println(e.getStartTime()+" "+e.getString("name")+" "+e.getDuration());
                boolean alloc=type.equals("jdk.ObjectAllocationSample");
                if(!alloc && !((type.equals("jdk.ExecutionSample")||type.equals("jdk.NativeMethodSample"))
                    && "Render thread".equals(e.getThread("sampledThread").getJavaName()))) continue;
                String stack=e.getStackTrace()==null?"unknown":e.getStackTrace().getFrames().stream()
                    .limit(32).map(f->f.getMethod().getType().getName()+"."+f.getMethod().getName()+":"+f.getLineNumber())
                    .collect(Collectors.joining(" <- "));
                if(alloc) {
                    long w=e.getLong("weight");
                    bytes+=w;
                    String site=e.getClass("objectClass").getName()+" "+stack.split(" <- ",2)[0];
                    sites.merge(site,w,Long::sum);
                    calls.merge(stack,w,Long::sum);
                    if(w>largest) {largest=w;outlier=e.getStartTime()+" "+site;}
                } else {
                    render++;
                    boolean callback=stack.contains("xaero.map.events.ClientEvents.handleRenderTick:");
                    boolean map=stack.contains("xaero.map.MapProcessor.onRenderProcess:");
                    boolean leaf=stack.contains("LeafRegionTexture.preUpload:");
                    if(callback) callbacks++;
                    if(map) processor++;
                    if(leaf) pre++;
                    if(callback||map||leaf) stacks.merge(stack,1L,Long::sum);
                }
            }
        }
        System.out.printf("render %d callback %d processor %d preUpload %d weight %d largest %d %s%n",
            render,callbacks,processor,pre,bytes,largest,outlier);
        print("Weighted allocation sites (bytes)",sites,15);
        print("Weighted allocation stacks (bytes)",calls,10);
        print("Render stacks (leaf first, up to 32 frames)",stacks,Integer.MAX_VALUE);
    }
}
