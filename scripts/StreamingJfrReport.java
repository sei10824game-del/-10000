import jdk.jfr.consumer.*;
import java.nio.file.Path;
import java.util.*;

class StreamingJfrReport {
    static void show(String title, Map<String,Long> counts) {
        System.out.println(title);
        counts.entrySet().stream()
            .sorted(Map.Entry.<String,Long>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()))
            .limit(40).forEach(e -> System.out.println(e.getValue()+" "+e.getKey()));
    }
    public static void main(String[] args) throws Exception {
        Map<String,Long> leaf=new HashMap<>(), inclusive=new HashMap<>(), mod=new HashMap<>(), alloc=new HashMap<>();
        long samples=0, allocationSamples=0;
        try (RecordingFile file=new RecordingFile(Path.of(args[0]))) {
            while(file.hasMoreEvents()) {
                RecordedEvent event=file.readEvent();
                String type=event.getEventType().getName();
                boolean execution=type.equals("jdk.ExecutionSample");
                if(!execution && !type.equals("jdk.ObjectAllocationSample")) continue;
                if(execution) {
                    RecordedThread thread=event.getThread("sampledThread");
                    if(thread==null || !"Server thread".equals(thread.getJavaName())) continue;
                }
                RecordedStackTrace trace=event.getStackTrace();
                if(trace==null || trace.getFrames().isEmpty()) continue;
                List<String> names=new ArrayList<>();
                String firstMod=null;
                for(RecordedFrame frame:trace.getFrames()) {
                    RecordedMethod m=frame.getMethod();
                    String name=m.getType().getName()+"."+m.getName();
                    names.add(name);
                    if(firstMod==null && name.startsWith("com.rlclones.")) firstMod=name;
                }
                if(execution) {
                    samples++;
                    leaf.merge(names.get(0),1L,Long::sum);
                    for(String name:new HashSet<>(names)) inclusive.merge(name,1L,Long::sum);
                    if(firstMod!=null) mod.merge(firstMod,1L,Long::sum);
                } else {
                    allocationSamples++;
                    if(firstMod!=null) alloc.merge(firstMod,event.getLong("weight"),Long::sum);
                }
            }
        }
        System.out.println("Server execution samples: "+samples+"; allocation samples: "+allocationSamples);
        if(samples==0) throw new IllegalStateException("No server execution samples");
        show("Server leaf samples",leaf);
        show("Server inclusive samples (overlap)",inclusive);
        show("Closest mod frame",mod);
        show("Mod allocation sampled weight (bytes)",alloc);
    }
}
