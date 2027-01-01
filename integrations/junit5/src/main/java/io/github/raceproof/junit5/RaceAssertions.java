package io.github.raceproof.junit5;

import io.github.raceproof.Outcome;
import io.github.raceproof.RaceResult;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.function.Executable;

import java.util.Objects;
import java.util.function.Predicate;
import java.util.stream.Stream;

/** JUnit assertions for a completed RaceProof observation. */
public final class RaceAssertions {
    private RaceAssertions() {}

    @FunctionalInterface
    public interface WorkerCheck<T> {
        void check(int worker, T value) throws Throwable;
    }

    /**
     * A failed or timed-out worker cannot prove a business invariant.
     * Report all incomplete worker indices without exposing response payloads.
     */
    public static <T> RaceResult<T> assertCompleted(RaceResult<T> result) {
        Objects.requireNonNull(result, "result");
        Assertions.assertTrue(result.gateOpened(), result::summary);
        Assertions.assertAll(result.summary(), result.outcomes().stream()
                .filter(outcome -> outcome.state() != Outcome.State.SUCCESS)
                .map(outcome -> (Executable) () -> Assertions.fail(
                        "worker " + outcome.worker() + ": " + outcome.state())));
        return result;
    }

    /** Assert the response count only after every worker finished successfully. */
    public static <T> RaceResult<T> assertCount(RaceResult<T> result, long expected,
                                               Predicate<? super T> predicate, String label) {
        assertCompleted(result);
        Assertions.assertEquals(expected, result.countSuccesses(predicate), label);
        return result;
    }

    /**
     * Inspect each worker against its expected identity or response. All failures
     * are reported in one JUnit result rather than stopping after the first mismatch.
     * Assertions run sequentially on the calling test thread, not in the workers.
     */
    public static <T> RaceResult<T> assertEach(RaceResult<T> result, WorkerCheck<? super T> check) {
        Objects.requireNonNull(check, "check");
        assertCompleted(result);
        Stream<Executable> checks = result.outcomes().stream().map(outcome ->
            (Executable) () -> Assertions.assertAll("worker " + outcome.worker(),
                () -> check.check(outcome.worker(), outcome.value())));
        Assertions.assertAll(result.summary(), checks);
        return result;
    }
}
