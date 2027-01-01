# RaceProof for JUnit 5

An optional assertion adapter for JUnit Jupiter. The core JAR still has no
runtime dependencies. Install both snapshots from the repository root:

```sh
mvn clean install
mvn -f integrations/junit5/pom.xml clean install
```

In a separate Maven project with JUnit Jupiter already configured, add:

```xml
<dependency>
  <groupId>io.github.muzhaladinov</groupId>
  <artifactId>raceproof-junit5</artifactId>
  <version>0.1.0-SNAPSHOT</version>
  <scope>test</scope>
</dependency>
```

These coordinates refer to a local Maven installation, not Maven Central.
Use Java 17+ and JUnit 5. The adapter is tested on JUnit 5.11.4.

```java
import io.github.raceproof.Race;
import static io.github.raceproof.junit5.RaceAssertions.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import java.time.Duration;

// Inside a JUnit test with an isolated application and fresh test identities:
var result = Race.run(8, Duration.ofSeconds(10), i -> getRecordsAsTenant(i));
assertEach(result, (i, records) -> assertEquals(i, records.ownerId()));
```

The placeholder method must be supplied by your integration test. The
adapter reports each mismatching worker separately using JUnit's aggregated
failure reporting. It fails before any business assertion on timeouts or
worker errors. Raw operation payloads and exception messages are omitted
from its completion diagnostics; explicit JUnit assertions may still print
their expected and actual values.

Use JUnit's `@RepeatedTest` with a fresh fixture for each run. See the runnable
[booking example](src/test/java/io/github/raceproof/junit5/BookingExampleTest.java).
There are no automatic retries. With Spring Boot, use a test database and
commit setup data before worker threads access it; a test-thread transaction
does not propagate to worker threads. After any incomplete run, discard the
fixture as described in the main README.
