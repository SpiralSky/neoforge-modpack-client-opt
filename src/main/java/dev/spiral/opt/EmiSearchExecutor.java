package dev.spiral.opt;

import java.util.concurrent.*;

final class EmiSearchExecutor {
    // One running job, one replaceable pending job. EmiSearch serializes submissions.
    private static final ThreadPoolExecutor POOL=new ThreadPoolExecutor(1,1,30,TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(1), task -> {
                Thread t=new Thread(task,"emi-search-worker");
                t.setDaemon(true);
                return t;
            },new ThreadPoolExecutor.DiscardOldestPolicy());
    static { POOL.allowCoreThreadTimeOut(true); }

    static void submitLatest(Runnable job) { POOL.execute(job); }
}
