package io.github.raceproof;

import java.time.Duration;
import java.util.Optional;

/** A worker's outcome, including its start offset relative to the start of the run. */
public final class Outcome<T> {
    public enum State { SUCCESS, FAILURE, TIMEOUT }
    private final int worker;
    private final State state;
    private final T value;
    private final Throwable failure;
    private final long finishedOffsetNanos, startedOffsetNanos;

    private Outcome(int worker, State state, T value, Throwable failure, long finished, long started) {
        this.worker = worker;
        this.state = state;
        this.value = value;
        this.failure = failure;
        this.finishedOffsetNanos = finished;
        this.startedOffsetNanos = started;
    }
    static <T> Outcome<T> success(int worker, T value, long finished, long started) {
        return new Outcome<>(worker, State.SUCCESS, value, null, finished, started);
    }
    static <T> Outcome<T> failure(int worker, Throwable failure, long finished, long started) {
        return new Outcome<>(worker, State.FAILURE, null, failure, finished, started);
    }
    static <T> Outcome<T> timeout(int worker) {
        return new Outcome<>(worker, State.TIMEOUT, null, null, -1, -1);
    }
    public int worker() { return worker; }
    public State state() { return state; }
    /** Returns the operation value, including null on a successful operation. */
    public T value() {
        if (state != State.SUCCESS) throw new IllegalStateException("worker " + worker + " did not succeed");
        return value;
    }
    public Optional<Throwable> failure() { return Optional.ofNullable(failure); }
    public Optional<Duration> executionTime() {
        return startedOffsetNanos < 0 ? Optional.empty()
                : Optional.of(Duration.ofNanos(finishedOffsetNanos - startedOffsetNanos));
    }
    public Optional<Duration> startOffset() {
        return startedOffsetNanos < 0 ? Optional.empty() : Optional.of(Duration.ofNanos(startedOffsetNanos));
    }
    long finishedOffsetNanos() { return finishedOffsetNanos; }
}
