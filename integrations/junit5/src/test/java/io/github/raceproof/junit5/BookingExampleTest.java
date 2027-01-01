package io.github.raceproof.junit5;

import io.github.raceproof.Invariant;
import io.github.raceproof.Race;
import org.junit.jupiter.api.RepeatedTest;

import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;

import static io.github.raceproof.junit5.RaceAssertions.assertCount;

/** Each repetition gets fresh synthetic state; no retries of failed operations. */
class BookingExampleTest {
    @RepeatedTest(5)
    void exactlyOneBookingForTheSameSlot() throws Exception {
        var bookings = new ConcurrentHashMap<String, Integer>();
        var result = Race.run(8, Duration.ofSeconds(5),
                worker -> bookings.putIfAbsent("slot-42", worker) == null ? 201 : 409);
        assertCount(result, 1, status -> status == 201, "accepted");
        assertCount(result, 7, status -> status == 409, "conflicts");
        Invariant.equal(result, "bookings", 1, bookings::size);
    }
}
