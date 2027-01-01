package io.github.raceproof;

import java.time.Duration;
import java.util.*;
import java.util.function.Predicate;

/** Immutable observation of a race. Business correctness must be checked separately. */
public final class RaceResult<T> {
    private final boolean gateOpened;
    private final Duration elapsed;
    private final List<Outcome<T>> outcomes;
    RaceResult(boolean gateOpened, Duration elapsed, List<Outcome<T>> outcomes) {
        this.gateOpened = gateOpened;
        this.elapsed = elapsed;
        this.outcomes = List.copyOf(outcomes);
    }
    public boolean gateOpened() { return gateOpened; }
    public Duration elapsed() { return elapsed; }
    public List<Outcome<T>> outcomes() { return outcomes; }
    public long count(Outcome.State state) {
        return outcomes.stream().filter(o -> o.state() == state).count();
    }
    public long countSuccesses(Predicate<? super T> predicate) {
        Objects.requireNonNull(predicate);
        return outcomes.stream().filter(o -> o.state() == Outcome.State.SUCCESS)
                .filter(o -> predicate.test(o.value())).count();
    }
    public Optional<Duration> startSpread() {
        long[] starts = outcomes.stream().flatMap(o -> o.startOffset().stream())
                .mapToLong(Duration::toNanos).toArray();
        if (starts.length != outcomes.size()) return Optional.empty();
        return Optional.of(Duration.ofNanos(Arrays.stream(starts).max().orElseThrow()
                - Arrays.stream(starts).min().orElseThrow()));
    }

    /**
     * Fails closed on timeouts or exceptions; successful values such as HTTP 409
     * are considered completed observations and can be classified by the caller.
     */
    public RaceResult<T> requireCompleted() {
        if (!gateOpened || count(Outcome.State.TIMEOUT) > 0 || count(Outcome.State.FAILURE) > 0)
            throw new AssertionError(summary());
        return this;
    }
    public RaceResult<T> requireCount(long expected, Predicate<? super T> predicate, String label) {
        requireCompleted();
        long actual = countSuccesses(predicate);
        if (expected != actual) throw new AssertionError(label + ": expected " + expected
                + ", observed " + actual + " (" + summary() + ")");
        return this;
    }
    public String summary() {
        return "workers=" + outcomes.size() + ", gate=" + gateOpened
                + ", success=" + count(Outcome.State.SUCCESS)
                + ", failure=" + count(Outcome.State.FAILURE)
                + ", timeout=" + count(Outcome.State.TIMEOUT)
                + ", elapsedMs=" + elapsed.toMillis()
                + ", startSpreadMs=" + startSpread().map(d -> Double.toString(d.toNanos()/1_000_000.0)).orElse("n/a");
    }
}
