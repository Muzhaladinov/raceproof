package io.github.raceproof;

import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Releases a bounded set of operations from a shared gate and records one result
 * per worker. No business operation is retried by this harness.
 */
public final class Race {
    private Race() {}
    public static final int MAX_WORKERS = 64;
    private static final Duration MAX_TIMEOUT = Duration.ofMinutes(10);

    @FunctionalInterface
    public interface Operation<T> {
        T execute(int workerIndex) throws Exception;
    }

    /**
     * The timeout covers worker readiness and execution combined.
     * The caller must use isolated fixtures. An operation that ignores interruption
     * can continue after a timeout, so never use an incomplete result to assert
     * durable state or reuse the fixture.
     */
    public static <T> RaceResult<T> run(int workers, Duration timeout, Operation<T> operation)
            throws InterruptedException {
        Objects.requireNonNull(timeout, "timeout");
        Objects.requireNonNull(operation, "operation");
        if (workers < 1 || workers > MAX_WORKERS)
            throw new IllegalArgumentException("workers must be in [1, " + MAX_WORKERS + "]");
        if (timeout.isZero() || timeout.isNegative() || timeout.compareTo(MAX_TIMEOUT) > 0)
            throw new IllegalArgumentException("timeout must be > 0 and <= 10 minutes");

        long beginning = System.nanoTime();
        long budget = timeout.toNanos();
        CountDownLatch ready = new CountDownLatch(workers);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger number = new AtomicInteger();
        ExecutorService pool = Executors.newFixedThreadPool(workers, task -> {
            Thread thread = new Thread(task, "raceproof-" + number.getAndIncrement());
            thread.setDaemon(true);
            return thread;
        });
        List<Future<Outcome<T>>> futures = new ArrayList<>(workers);
        List<Outcome<T>> outcomes = new ArrayList<>(workers);
        boolean gateOpened = false;
        try {
            for (int i = 0; i < workers; i++) {
                final int index = i;
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await();
                    long launched = System.nanoTime();
                    try {
                        T value = operation.execute(index);
                        return Outcome.success(index, value, System.nanoTime() - beginning,
                                launched - beginning);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        return Outcome.failure(index, e, System.nanoTime() - beginning,
                                launched - beginning);
                    } catch (Exception e) {
                        return Outcome.failure(index, e, System.nanoTime() - beginning,
                                launched - beginning);
                    }
                }));
            }
            gateOpened = ready.await(remaining(beginning, budget), TimeUnit.NANOSECONDS);
            if (gateOpened) start.countDown();
            for (int i = 0; i < workers; i++) {
                Future<Outcome<T>> future = futures.get(i);
                if (!gateOpened) {
                    outcomes.add(Outcome.timeout(i));
                    continue;
                }
                try {
                    Outcome<T> outcome = future.get(remaining(beginning, budget), TimeUnit.NANOSECONDS);
                    // A task finishing after the common deadline is not a success.
                    outcomes.add(outcome.finishedOffsetNanos() <= budget ? outcome : Outcome.timeout(i));
                } catch (TimeoutException | CancellationException e) {
                    outcomes.add(Outcome.timeout(i));
                } catch (ExecutionException e) {
                    // Deliberately propagate fatal JVM errors instead of hiding them as a failed business request.
                    if (e.getCause() instanceof Error err) throw err;
                    outcomes.add(Outcome.failure(i, e.getCause(), System.nanoTime() - beginning, -1));
                }
            }
            return new RaceResult<>(gateOpened, Duration.ofNanos(System.nanoTime() - beginning), outcomes);
        } finally {
            for (Future<?> f : futures) if (!f.isDone()) f.cancel(true);
            pool.shutdownNow();
        }
    }

    private static long remaining(long start, long budget) {
        return Math.max(0, budget - (System.nanoTime() - start));
    }
}
