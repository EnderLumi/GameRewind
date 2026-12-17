package dev.gamerewind.record;

import dev.gamerewind.core.Log;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** One low-priority background thread for all file writes, so neither the game nor the recorder waits on disk. */
public final class IoWorker implements AutoCloseable {
    private final ExecutorService executor;

    public IoWorker(String name) {
        this.executor = new ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS, new LinkedBlockingQueue<>(), r -> {
            Thread t = new Thread(r, name);
            t.setDaemon(true);
            t.setPriority(Thread.NORM_PRIORITY - 1);
            return t;
        });
    }

    public void execute(Runnable task) {
        executor.execute(() -> {
            try {
                task.run();
            } catch (Throwable t) {
                Log.error("Background file task failed", t);
            }
        });
    }

    /** Waits until all queued tasks are done (used on shutdown and in tests). */
    public boolean drain(long timeoutMillis) throws InterruptedException {
        Object lock = new Object();
        boolean[] done = {false};
        executor.execute(() -> {
            synchronized (lock) {
                done[0] = true;
                lock.notifyAll();
            }
        });
        long deadline = System.currentTimeMillis() + timeoutMillis;
        synchronized (lock) {
            while (!done[0]) {
                long left = deadline - System.currentTimeMillis();
                if (left <= 0) return false;
                lock.wait(left);
            }
        }
        return true;
    }

    /** Finishes queued tasks (at most 15 s), then stops the thread. */
    @Override
    public void close() {
        executor.shutdown();
        try {
            executor.awaitTermination(15, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
