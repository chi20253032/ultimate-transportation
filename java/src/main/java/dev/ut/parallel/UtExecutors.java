package dev.ut.parallel;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Shared worker pools for ULTIMATE TRANSPORTATION (session 3, Team U —
 * multi-core support).
 *
 * Minecraft's rule is absolute: world state and vehicle state are owned
 * by the main (server) thread. These pools exist for PURE COMPUTATION
 * over immutable inputs — route planning over a copied world view,
 * snapshot payload construction from captured samples, geometry and
 * timetable math. A task submitted here must never read live world /
 * manager state and never write any shared state; it computes from its
 * captured inputs and returns a result, which the caller applies on
 * the main thread. That split (compute in parallel, apply on the main
 * thread) is what keeps the pools race-free by construction.
 *
 * Two pools:
 * <ul>
 *   <li>{@link #workers()} — short tasks (snapshot building, infra
 *       math). Sized to the machine's core count.</li>
 *   <li>{@link #planner()} — long, bursty tasks (A* route planning).
 *       Kept separate so a burst of route plans can never starve the
 *       per-tick sync work, and vice versa.</li>
 * </ul>
 *
 * Threads are daemons named {@code UT-Worker-N} / {@code UT-Planner-N};
 * the pools are process-wide singletons (they hold no per-world state,
 * so they safely survive world switches) and are shut down with the
 * JVM via a shutdown hook.
 */
public final class UtExecutors {
    private static final int CORES = Runtime.getRuntime().availableProcessors();

    private static final ExecutorService WORKERS = newPool(
            "UT-Worker", Math.max(2, Math.min(16, CORES)));
    private static final ExecutorService PLANNER = newPool(
            "UT-Planner", Math.max(2, Math.min(16, CORES)));

    static {
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            WORKERS.shutdownNow();
            PLANNER.shutdownNow();
        }, "UT-Executor-Shutdown"));
    }

    private UtExecutors() {
    }

    private static ExecutorService newPool(String name, int threads) {
        AtomicInteger seq = new AtomicInteger();
        ThreadFactory factory = r -> {
            Thread t = new Thread(r, name + "-" + seq.incrementAndGet());
            t.setDaemon(true);
            return t;
        };
        ThreadPoolExecutor pool = new ThreadPoolExecutor(
                threads, threads, 0L, TimeUnit.MILLISECONDS,
                new LinkedBlockingQueue<>(2048), factory,
                // Shed load onto the caller rather than dropping work:
                // a saturated pool degrades to synchronous execution,
                // never to a lost result.
                new ThreadPoolExecutor.CallerRunsPolicy());
        pool.prestartAllCoreThreads();
        return pool;
    }

    /** Pool for short parallel computations (sync building, math). */
    public static ExecutorService workers() {
        return WORKERS;
    }

    /** Pool for long route-planning computations (A* and friends). */
    public static ExecutorService planner() {
        return PLANNER;
    }

    /** Number of worker threads available for chunking decisions. */
    public static int parallelism() {
        return Math.max(2, Math.min(16, CORES));
    }

    /** Run a pure computation on the worker pool. */
    public static <T> CompletableFuture<T> submit(Supplier<T> task) {
        return CompletableFuture.supplyAsync(task, WORKERS);
    }

    /** Run a pure computation on the planner pool. */
    public static <T> CompletableFuture<T> plan(Supplier<T> task) {
        return CompletableFuture.supplyAsync(task, PLANNER);
    }

    /**
     * Map a function over a list in parallel, preserving order. The
     * list is split into {@link #parallelism()} contiguous chunks, one
     * task per chunk; the calling thread blocks until all chunks are
     * done. Intended for worker-side composition (a task already on a
     * worker splitting its own work) and for tools/tests — main-thread
     * callers that cannot block should use {@link #mapAsync} and apply
     * the result when the future completes.
     */
    public static <T, R> List<R> mapParallel(List<T> input, Function<T, R> fn) {
        return mapAsync(input, fn).join();
    }

    /** Async variant of {@link #mapParallel}: never blocks the caller. */
    public static <T, R> CompletableFuture<List<R>> mapAsync(List<T> input, Function<T, R> fn) {
        int n = input.size();
        if (n == 0) return CompletableFuture.completedFuture(List.of());
        int chunks = Math.min(parallelism(), n);
        if (chunks <= 1) {
            return CompletableFuture.supplyAsync(() -> {
                List<R> out = new ArrayList<>(n);
                for (T t : input) out.add(fn.apply(t));
                return out;
            }, WORKERS);
        }
        @SuppressWarnings("unchecked")
        CompletableFuture<List<R>>[] parts = new CompletableFuture[chunks];
        int per = (n + chunks - 1) / chunks;
        for (int c = 0; c < chunks; c++) {
            int from = c * per;
            int to = Math.min(n, from + per);
            if (from >= to) {
                parts[c] = CompletableFuture.completedFuture(List.of());
                continue;
            }
            List<T> slice = input.subList(from, to);
            parts[c] = CompletableFuture.supplyAsync(() -> {
                List<R> out = new ArrayList<>(slice.size());
                for (T t : slice) out.add(fn.apply(t));
                return out;
            }, WORKERS);
        }
        return CompletableFuture.allOf(parts).thenApply(v -> {
            List<R> out = new ArrayList<>(n);
            for (CompletableFuture<List<R>> p : parts) out.addAll(p.join());
            return out;
        });
    }
}
