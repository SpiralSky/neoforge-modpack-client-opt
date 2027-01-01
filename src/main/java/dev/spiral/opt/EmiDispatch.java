package dev.spiral.opt;

import dev.emi.emi.search.EmiSearch;

public final class EmiDispatch {
    public static void submit(Runnable worker) {
        EmiSearchExecutor.submitLatest(() -> {
            // ItemStackMixin suppresses tooltip decoration on this exact thread.
            EmiSearch.searchThread=Thread.currentThread();
            worker.run();
        });
    }
}
