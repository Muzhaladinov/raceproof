package io.github.raceproof;

import java.util.Objects;
import java.util.function.Supplier;

/** Assert durable state only after a fully completed race. */
public final class Invariant {
    private Invariant() {}
    public static <T> void equal(RaceResult<?> race, String name, T expected, Supplier<T> observe) {
        Objects.requireNonNull(race).requireCompleted();
        T actual = Objects.requireNonNull(observe).get();
        if (!Objects.equals(expected, actual))
            throw new AssertionError(name + ": expected " + expected + ", observed " + actual);
    }
}
