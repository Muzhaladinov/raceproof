package io.github.raceproof.junit5;

import io.github.raceproof.Race;
import org.junit.jupiter.api.Test;
import org.opentest4j.MultipleFailuresError;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

import static io.github.raceproof.junit5.RaceAssertions.*;
import static org.junit.jupiter.api.Assertions.*;

class RaceAssertionsTest {
    private static final Duration LIMIT = Duration.ofSeconds(5);

    @Test
    void acceptsCompletedValuesAndReturnsSameResult() throws Exception {
        var result = Race.run(4, LIMIT, i -> i % 2);
        assertSame(result, assertCompleted(result));
        assertSame(result, assertCount(result, 2, i -> i == 0, "even"));
        assertSame(result, assertEach(result, (i, value) -> assertEquals(i % 2, value)));
    }

    @Test
    void reportsBothWrongIdentities() throws Exception {
        var result = Race.run(4, LIMIT, i -> i == 1 || i == 3 ? -1 : i);
        var failure = assertThrows(MultipleFailuresError.class,
                () -> assertEach(result, (i, value) -> assertEquals(i, value)));
        assertEquals(2, failure.getFailures().size());
        assertTrue(failure.getFailures().get(0).getMessage().contains("worker 1"));
        assertTrue(failure.getFailures().get(1).getMessage().contains("worker 3"));
    }

    @Test
    void workerFailurePreventsBusinessChecks() throws Exception {
        var result = Race.<Integer>run(3, LIMIT, i -> {
            if (i == 1) throw new IllegalStateException("private fixture data");
            return i;
        });
        AtomicInteger checks = new AtomicInteger();
        var failure = assertThrows(AssertionError.class,
                () -> assertEach(result, (i, value) -> checks.incrementAndGet()));
        assertEquals(0, checks.get());
        assertTrue(failure.getMessage().contains("worker 1"));
        assertFalse(failure.getMessage().contains("private fixture data"));
        assertThrows(AssertionError.class, () -> assertCount(result, 2, i -> true, "completed"));
    }

    @Test
    void timeoutPreventsBusinessChecks() throws Exception {
        var never = new CountDownLatch(1);
        var result = Race.run(2, Duration.ofMillis(200), i -> {
            never.await();
            return i;
        });
        AtomicInteger checks = new AtomicInteger();
        assertThrows(AssertionError.class,
                () -> assertEach(result, (i, value) -> checks.incrementAndGet()));
        assertEquals(0, checks.get());
    }

    @Test
    void supportsNullSuccessfulValues() throws Exception {
        var result = Race.<String>run(2, LIMIT, i -> null);
        assertCount(result, 2, value -> value == null, "null responses");
        assertEach(result, (i, value) -> assertNull(value));
    }

    @Test
    void reportsCountMismatch() throws Exception {
        var result = Race.run(3, LIMIT, i -> 200);
        var failure = assertThrows(AssertionError.class,
                () -> assertCount(result, 1, code -> code == 200, "accepted bookings"));
        assertTrue(failure.getMessage().contains("accepted bookings"));
    }
}
