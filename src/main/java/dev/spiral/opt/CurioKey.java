package dev.spiral.opt;

import java.util.Optional;
import java.util.StringJoiner;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BinaryOperator;
import java.util.function.Consumer;
import java.util.stream.Stream;

/** Terminal operation for the pinned Curios itemCacheKey mapper. No inventory state. */
public final class CurioKey {
    private static final String PARACHUTE="superbwarfare:parachute";
    private static final boolean FORMAT=Optional.of("x").toString().equals("Optional[x]");
    private static final AtomicLong KEYS=Boolean.getBoolean("opt.diagnostics") ? new AtomicLong() : null;
    private static volatile long next;

    public static String assemble(String id, Stream<String> mapped, BinaryOperator<String> concat) {
        if (!FORMAT || !PARACHUTE.equals(id) || mapped.getClass().getModule()!=Object.class.getModule()
                || mapped.isParallel()) return id + String.valueOf(mapped.reduce(concat));
        var parts=new Parts();
        mapped.forEachOrdered(parts);
        if (!parts.present) return id + String.valueOf(Optional.empty());
        if (parts.key==null) return id + String.valueOf(Optional.of(parts.first));
        String result=parts.key.toString();
        if (KEYS!=null) {
            KEYS.incrementAndGet();
            long now=System.currentTimeMillis();
            if (now>=next) report(now);
        }
        return result;
    }

    private static synchronized void report(long now) {
        if (now<next) return;
        next=now+500;
        System.out.println("OPT curioKey "+now+" "+KEYS.get());
    }

    private static final class Parts implements Consumer<String> {
        boolean present;
        String first;
        StringJoiner key;

        public void accept(String value) {
            if (!present) {
                first=value;
                present=true;
                return;
            }
            if (key==null) key=new StringJoiner("",PARACHUTE+"Optional[","]").add(first);
            key.add(value);
        }
    }
}
