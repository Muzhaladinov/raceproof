import io.github.raceproof.Invariant;
import io.github.raceproof.Race;
import io.github.raceproof.RaceResult;
import java.sql.*;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.*;

/**
 * Real SQL integration fixture. Use the dedicated loopback database below only.
 * All data is synthetic; no credentials or customer data are embedded.
 */
public final class PostgresExample {
    private static final String URL = "jdbc:postgresql://127.0.0.1:5432/raceproof_test?connectTimeout=5&socketTimeout=15";
    private static final String USER = "raceproof_test";
    private static final String PASSWORD = System.getenv("RACEPROOF_PG_PASSWORD");
    private static final int WORKERS = 8;
    private static final Duration TIMEOUT = Duration.ofSeconds(25);
    private final String schema = "rp_" + UUID.randomUUID().toString().replace("-", "");

    public static void main(String[] args) throws Exception {
        if (PASSWORD == null || PASSWORD.isBlank())
            throw new IllegalArgumentException("Set RACEPROOF_PG_PASSWORD for the dedicated local test database");
        new PostgresExample().run();
    }
    private Connection connect() throws SQLException {
        return DriverManager.getConnection(URL, USER, PASSWORD);
    }
    private Connection fixtureConnection() throws SQLException {
        Connection c=connect();
        try {
            c.setSchema(schema);
            try (Statement s=c.createStatement()) { s.execute("SET statement_timeout = '10s'"); }
            return c;
        } catch (SQLException ex) { c.close(); throw ex; }
    }
    private void run() throws Exception {
        try (Connection c=connect(); Statement s=c.createStatement()) {
            s.execute("CREATE SCHEMA " + schema);
        }
        try {
            try (Connection c=fixtureConnection(); Statement s=c.createStatement()) {
                s.execute("CREATE TABLE unsafe_payment (operation text NOT NULL, cents integer NOT NULL)");
                s.execute("CREATE TABLE payment (operation text PRIMARY KEY, cents integer NOT NULL)");
                s.execute("CREATE TABLE booking (slot text PRIMARY KEY, student text NOT NULL)");
                s.execute("CREATE TABLE student (tenant text NOT NULL, name text NOT NULL)");
                s.execute("INSERT INTO student VALUES ('A','synthetic-a'),('B','synthetic-b')");
            }
            paymentRace(false);
            paymentRace(true);
            bookingRace();
            tenantRace();
            System.out.println("PASS PostgreSQL integration: 4 scenarios");
        } finally {
            // Unique schema is constructed from a random UUID, never external input.
            try (Connection c=connect(); Statement s=c.createStatement()) {
                s.execute("DROP SCHEMA " + schema + " CASCADE");
            }
        }
    }
    private void paymentRace(boolean fixed) throws Exception {
        CyclicBarrier b=new CyclicBarrier(WORKERS);
        RaceResult<Integer> result=Race.run(WORKERS,TIMEOUT,i->{
            try (Connection c=fixtureConnection()) {
                if (!fixed) {
                    try (PreparedStatement q=c.prepareStatement("SELECT COUNT(*) FROM unsafe_payment WHERE operation = ?")) {
                        q.setString(1,"retry-001");
                        boolean exists;
                        try(ResultSet rows=q.executeQuery()) { rows.next(); exists=rows.getLong(1)>0; }
                        b.await(10,TimeUnit.SECONDS);
                        if(!exists) insert(c,"INSERT INTO unsafe_payment VALUES (?, ?)", "retry-001", 8000);
                    }
                } else {
                    insert(c,"INSERT INTO payment VALUES (?, ?) ON CONFLICT (operation) DO NOTHING",
                            "retry-001",8000);
                }
                return 200;
            }
        });
        result.requireCount(WORKERS,v->v==200,"logical acknowledgments");
        String table=fixed?"payment":"unsafe_payment";
        long[] actual=totals(table);
        if (fixed) {
            Invariant.equal(result,"ledger count",1L,()->actual[0]);
            Invariant.equal(result,"sum in cents",8000L,()->actual[1]);
        } else {
            boolean caught=false;
            try { Invariant.equal(result,"ledger count",1L,()->actual[0]); }
            catch(AssertionError expected) { caught=true; }
            if(!caught || actual[0]!=WORKERS || actual[1]!=8000L*WORKERS)
                throw new AssertionError("controlled stale-read case was not reproduced");
        }
        System.out.printf("PASS %s: %d requests / %d ledger rows / %d cents%n",
                table,WORKERS,actual[0],actual[1]);
    }
    private long[] totals(String table) throws SQLException {
        if (!table.equals("payment") && !table.equals("unsafe_payment"))
            throw new IllegalArgumentException("unexpected fixture table");
        try(Connection c=fixtureConnection(); Statement s=c.createStatement();
            ResultSet rows=s.executeQuery("SELECT COUNT(*), COALESCE(SUM(cents),0) FROM "+table)) {
            rows.next();
            return new long[]{rows.getLong(1),rows.getLong(2)};
        }
    }
    private void bookingRace() throws Exception {
        var r=Race.run(WORKERS,TIMEOUT,i->{
            try(Connection c=fixtureConnection(); PreparedStatement s=c.prepareStatement(
                    "INSERT INTO booking VALUES (?, ?) ON CONFLICT (slot) DO NOTHING")) {
                s.setString(1,"synthetic-slot");
                s.setString(2,"student-"+i);
                return s.executeUpdate()==1?201:409;
            }
        });
        r.requireCount(1,v->v==201,"created booking")
                .requireCount(WORKERS-1,v->v==409,"conflict responses");
        long rows;
        try(Connection c=fixtureConnection(); Statement s=c.createStatement();
            ResultSet result=s.executeQuery("SELECT COUNT(*) FROM booking")) { result.next(); rows=result.getLong(1); }
        Invariant.equal(r,"durable bookings",1L,()->rows);
        System.out.println("PASS booking: 1 accepted / 7 conflicts / 1 row");
    }
    private void tenantRace() throws Exception {
        var r=Race.run(WORKERS,TIMEOUT,i->{
            try(Connection c=fixtureConnection(); PreparedStatement s=c.prepareStatement(
                    "SELECT name FROM student WHERE tenant = ?")) {
                s.setString(1,i%2==0?"A":"B");
                try(ResultSet rs=s.executeQuery()) {
                    java.util.List<String> names=new java.util.ArrayList<>();
                    while(rs.next()) names.add(rs.getString(1));
                    return java.util.List.copyOf(names);
                }
            }
        });
        r.requireCompleted();
        for(var o:r.outcomes()) {
            var expected=java.util.List.of(o.worker()%2==0?"synthetic-a":"synthetic-b");
            if(!o.value().equals(expected)) throw new AssertionError("tenant result mismatch for worker "+o.worker());
        }
        System.out.println("PASS tenant filter: 8 queries / exact per-tenant result");
    }
    private static void insert(Connection c,String sql,String operation,int cents) throws SQLException {
        try(PreparedStatement s=c.prepareStatement(sql)) {
            s.setString(1,operation); s.setInt(2,cents); s.executeUpdate();
        }
    }
}
