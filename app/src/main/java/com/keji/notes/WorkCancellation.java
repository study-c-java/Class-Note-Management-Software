package com.keji.notes;

import android.os.Handler;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.CancellationException;

/** Cancellation shared by all stages of one user-initiated operation. */
final class WorkCancellation {
    private static final ThreadLocal<WorkCancellation> CURRENT = new ThreadLocal<>();
    private final Set<Thread> workers = new HashSet<>();
    private final Set<Runnable> network = new HashSet<>();
    private volatile boolean cancelled;

    boolean isCancelled() { return cancelled; }

    void cancel() {
        Set<Runnable> requests;
        synchronized (this) {
            if (cancelled) return;
            cancelled = true;
            for (Thread worker : workers) worker.interrupt();
            requests = new HashSet<>(network);
        }
        if (!requests.isEmpty()) {
            new Thread(() -> requests.forEach(Runnable::run), "keshi-cancel-request").start();
        }
    }

    void run(Runnable work) {
        Thread worker = Thread.currentThread();
        synchronized (this) {
            if (cancelled) return;
            workers.add(worker);
        }
        CURRENT.set(this);
        try {
            work.run();
        } catch (CancellationException ignored) {
            // A local processing checkpoint ended the worker.
        } finally {
            CURRENT.remove();
            synchronized (this) {
                workers.remove(worker);
            }
        }
    }

    void post(Handler handler, Runnable action) {
        handler.post(() -> {
            if (!cancelled) action.run();
        });
    }

    static void checkpoint() {
        WorkCancellation current = CURRENT.get();
        if (current != null && current.cancelled) throw new CancellationException();
    }

    interface Registration extends AutoCloseable {
        @Override void close();
    }

    static Registration trackNetwork(Runnable abort) {
        WorkCancellation current = CURRENT.get();
        if (current == null) return () -> {};
        synchronized (current) {
            if (current.cancelled) {
                abort.run();
                throw new CancellationException();
            }
            current.network.add(abort);
        }
        return () -> {
            synchronized (current) {
                current.network.remove(abort);
            }
        };
    }
}
