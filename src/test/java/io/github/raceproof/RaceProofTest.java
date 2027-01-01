package io.github.raceproof;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.Predicate;

/**
 * Runs with the JDK alone and exercises real loopback HTTP calls. All records are
 * synthetic and in-memory; these are demonstration fixtures, not production results.
 */
public final class RaceProofTest {
    private static final Duration BUDGET = Duration.ofSeconds(10);
    private int passed;
    public static void main(String[] args) throws Exception {
        new RaceProofTest().runAll();
    }
    private void runAll() throws Exception {
        test("same gate, one outcome per worker", this::gate);
        test("predicate counts business responses", this::counts);
        test("worker exceptions are not hidden", this::error);
        test("interruption-aware deadline", this::deadline);
        test("invalid options rejected", this::invalid);
        test("caller interruption propagates", this::interrupt);
        test("durable invariant doesn't read incomplete fixture", this::guard);
        test("durable invariant detects incorrect result", this::invariant);
        test("null is valid result", this::nullResult);
        test("outcomes are immutable", this::immutable);
        test("concurrent duplicate payment: broken fixture fails", () -> payment(false));
        test("concurrent duplicate payment: atomic fixture passes", () -> payment(true));
        test("tenant access: independent identities", this::tenant);
        System.out.println("PASS " + passed + "/" + passed + " regression cases");
    }
    private void test(String name, Work work) throws Exception {
        work.run(); passed++; System.out.println("PASS " + name);
    }
    @FunctionalInterface interface Work { void run() throws Exception; }
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
    private static <T extends Throwable> void expect(Class<T> type, Work work) throws Exception {
        try { work.run(); }
        catch (Throwable e) { if (type.isInstance(e)) return; throw new AssertionError("wrong failure", e); }
        throw new AssertionError("expected " + type.getName());
    }
    private void gate() throws Exception {
        CyclicBarrier b = new CyclicBarrier(8);
        RaceResult<Integer> r = Race.run(8, BUDGET, i -> { b.await(5, TimeUnit.SECONDS); return i; });
        r.requireCompleted();
        check(r.gateOpened() && r.outcomes().size() == 8, r.summary());
        check(r.startSpread().isPresent(), "missing observation");
        for (int i=0;i<8;i++) check(r.outcomes().get(i).value() == i, "wrong index");
    }
    private void counts() throws Exception {
        var r = Race.run(8, BUDGET, i -> i == 2 ? 201 : 409);
        r.requireCount(1, v -> v == 201, "created").requireCount(7, v -> v == 409, "conflict");
        expect(AssertionError.class, () -> r.requireCount(8, v -> v == 201, "wrong expectation"));
    }
    private void error() throws Exception {
        var r = Race.run(4, BUDGET, i -> { if (i==1) throw new IllegalStateException("sentinel"); return i; });
        check(r.count(Outcome.State.FAILURE)==1, r.summary());
        check(r.outcomes().get(1).failure().orElseThrow().getMessage().equals("sentinel"),"failure");
        expect(AssertionError.class, r::requireCompleted);
    }
    private void deadline() throws Exception {
        var r = Race.run(3, Duration.ofMillis(250), i -> { Thread.sleep(4000); return 1; });
        check(r.count(Outcome.State.TIMEOUT)==3, r.summary());
        check(r.elapsed().compareTo(Duration.ofSeconds(2))<0,"deadline not bounded");
        expect(AssertionError.class, r::requireCompleted);
    }
    private void invalid() throws Exception {
        expect(IllegalArgumentException.class, () -> Race.run(0, BUDGET, i -> i));
        expect(IllegalArgumentException.class, () -> Race.run(65, BUDGET, i -> i));
        expect(IllegalArgumentException.class, () -> Race.run(1, Duration.ZERO, i -> i));
        expect(IllegalArgumentException.class, () -> Race.run(1, Duration.ofMinutes(11), i -> i));
    }
    private void interrupt() throws Exception {
        AtomicReference<Throwable> error = new AtomicReference<>();
        CountDownLatch invoked = new CountDownLatch(1);
        Thread caller = new Thread(() -> {
            try { Race.run(2, BUDGET, i -> { invoked.countDown(); Thread.sleep(3000); return i; });
                  error.set(new AssertionError("returned normally")); }
            catch (Throwable t) { error.set(t); }
        });
        caller.start();
        check(invoked.await(3, TimeUnit.SECONDS), "operation not started");
        caller.interrupt(); caller.join(2000);
        check(!caller.isAlive() && error.get() instanceof InterruptedException, "interrupt not propagated");
    }
    private void guard() throws Exception {
        AtomicBoolean observed = new AtomicBoolean();
        var r=Race.run(1, BUDGET, i -> { throw new IllegalStateException(); });
        expect(AssertionError.class, () -> Invariant.equal(r, "state", 1, () -> { observed.set(true); return 1; }));
        check(!observed.get(), "read incomplete fixture");
    }
    private void invariant() throws Exception {
        var r=Race.run(2, BUDGET, i -> 200);
        expect(AssertionError.class, () -> Invariant.equal(r, "ledger entries", 1, () -> 2));
        Invariant.equal(r, "ledger entries", 1, () -> 1);
    }
    private void nullResult() throws Exception {
        var r=Race.run(1, BUDGET, i -> null);
        r.requireCount(1, Objects::isNull, "null result");
    }
    private void immutable() throws Exception {
        var r=Race.run(1, BUDGET, i -> 1);
        expect(UnsupportedOperationException.class, () -> r.outcomes().clear());
    }
    private void payment(boolean atomic) throws Exception {
        int workers=8;
        var ledger=new ConcurrentLinkedQueue<String>();
        var seen=new ConcurrentHashMap<String, Boolean>();
        CyclicBarrier staleRead=new CyclicBarrier(workers);
        try (Fixture f=new Fixture(workers, exchange -> {
            String key=exchange.getRequestHeaders().getFirst("Idempotency-Key");
            if (atomic) {
                if (seen.putIfAbsent(key, Boolean.TRUE)==null) ledger.add(key);
            } else {
                boolean already=seen.containsKey(key);
                staleRead.await(5,TimeUnit.SECONDS);
                if(!already) { ledger.add(key); seen.put(key,Boolean.TRUE); }
            }
            return 200;
        })) {
            HttpClient client=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
            var r=Race.run(workers,BUDGET,i->client.send(
                    HttpRequest.newBuilder(f.uri()).timeout(Duration.ofSeconds(8))
                    .header("Idempotency-Key","synthetic-order-1").POST(HttpRequest.BodyPublishers.noBody()).build(),
                    HttpResponse.BodyHandlers.discarding()).statusCode());
            r.requireCount(workers, status->status==200, "acknowledgments");
            if (atomic) Invariant.equal(r,"durable ledger entries",1,ledger::size);
            else expect(AssertionError.class,()->Invariant.equal(r,"durable ledger entries",1,ledger::size));
            check(ledger.size()==(atomic?1:workers),"fixture not reproducible");
            System.out.println("  synthetic HTTP retries="+workers+" ledger rows="+ledger.size());
        }
    }
    private void tenant() throws Exception {
        try (Fixture f=new Fixture(4,e->{
            String tenant=e.getRequestHeaders().getFirst("X-Demo-Tenant");
            return "tenant-A".equals(tenant)?200:404;
        })) {
            HttpClient client=HttpClient.newHttpClient();
            var r=Race.run(4,BUDGET,i->client.send(HttpRequest.newBuilder(f.uri()).timeout(Duration.ofSeconds(5))
                    .header("X-Demo-Tenant",i%2==0?"tenant-A":"tenant-B").GET().build(),
                    HttpResponse.BodyHandlers.discarding()).statusCode());
            r.requireCompleted();
            for(var o:r.outcomes()) check(o.value()==(o.worker()%2==0?200:404),"tenant response");
        }
    }
    @FunctionalInterface interface Handler { int handle(HttpExchange exchange) throws Exception; }
    private static final class Fixture implements AutoCloseable {
        private final HttpServer server;
        private final ExecutorService executor;
        Fixture(int workers, Handler handler) throws Exception {
            server=HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"),0),0);
            executor=Executors.newFixedThreadPool(workers);
            server.setExecutor(executor);
            server.createContext("/synthetic", e->{
                try { e.sendResponseHeaders(handler.handle(e),-1); }
                catch(Exception ex) { e.sendResponseHeaders(500,-1); }
                finally { e.close(); }
            });
            server.start();
        }
        URI uri(){ return URI.create("http://127.0.0.1:"+server.getAddress().getPort()+"/synthetic"); }
        public void close(){ server.stop(0); executor.shutdownNow(); }
    }
}
