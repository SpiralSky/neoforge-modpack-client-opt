package dev.spiral.opt;

import java.util.function.*;

final class MtrFastPath {
    static <S,B,P> S findStation(Iterable<S> stations,B block,Function<B,P> convert,BiPredicate<S,P> inside) {
        var iterator=stations.iterator();
        if (!iterator.hasNext()) return null;
        P pos=convert.apply(block);
        do {
            S station=iterator.next();
            if (inside.test(station,pos)) return station;
        } while (iterator.hasNext());
        return null;
    }

    interface Close<S,P> { boolean test(S station,P pos,double radius); }

    static <S,B,P> void findClosePlatform(Iterable<S> platforms,B block,int radius,Function<B,P> convert,
            Close<S,P> close,ToDoubleBiFunction<S,P> distance,Consumer<S> consumer) {
        P pos=convert.apply(block);
        S best=null;
        double min=0;
        for (S platform:platforms) {
            if (!close.test(platform,pos,radius)) continue;
            double d=distance.applyAsDouble(platform,pos);
            if (best==null || Double.compare(d,min)<0) {
                best=platform;
                min=d;
            }
        }
        if (best!=null) consumer.accept(best);
    }
}
