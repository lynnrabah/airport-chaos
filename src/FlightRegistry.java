import java.util.ArrayList;
import java.util.Random;

/**
 * Module A: our own resizable hash table keyed by flight_id (no built-in map).
 *
 * Hash function (universal family):  h(k) = ((a*k + b) mod P) mod m
 *   P = 2^31 - 1 = 2147483647 (prime, larger than every encoded key and every table size)
 *   a drawn from [1, P-1], b drawn from [0, P-1]  (seeded Random -> deterministic runs)
 *   m = current table size
 * encode(ID): polynomial character encoding in base 131, reduced mod P at every step.
 * Collision policy: linear probing. Deletion: tombstones. Growth: rehash.
 * Lookups compare the FULL ID strings, so encoding collisions can never give a false match.
 *
 * Resize rule: the table is rehashed when (live + tombstones) / m exceeds 0.5. If most of the
 * used slots are tombstones the rehash keeps the same size (it only cleans), otherwise it doubles.
 */
public class FlightRegistry {

    public Flight[] table;
    public byte[] state; // 3 possible values

    public static final byte EMPTY = 0;
    public static final byte OCCUPIED = 1;
    public static final byte DELETED = 2;

    public int m; // hash table size
    public int size;
    public int deleted;

    // hashing parameters
    public static final long P = 2147483647L;
    public static final long BASE = 131;
    public static final long DEFAULT_SEED = 12345L;
    public final long a;   // in [1, P-1]
    public final long b;   // in [0, P-1]

    public long totalProbes;
    public long collisions;
    public long lastProbes;

    /** Slots visited by the most recent find/insert (only filled while trace is on). */
    public boolean trace;
    public String lastPath = "";

    public FlightRegistry(int initialCapacity) {
        this(initialCapacity, DEFAULT_SEED);
    }

    public FlightRegistry(int initialCapacity, long seed) {
        this.m = initialCapacity;
        this.table = new Flight[this.m];
        this.state = new byte[this.m];
        this.size = 0;
        this.deleted = 0;
        Random rnd = new Random(seed);
        this.a = 1 + Math.floorMod(rnd.nextLong(), P - 1);   // [1, P-1]
        this.b = Math.floorMod(rnd.nextLong(), P);           // [0, P-1]
    }

    public long encode(String ID) {
        long k = 0;
        for (int i = 0; i < ID.length(); i++) {
            k *= BASE;
            k += ID.charAt(i);
            k %= P;
        }
        return k;
    }

    public int hash(String ID) {
        long k = encode(ID);
        return (int) (((a * k + b) % P) % this.m);
    }

    /** Live flights / table size (the alpha shown in STATS). */
    public double loadFactor() {
        return (double) this.size / this.m;
    }

    /** (live flights + tombstones) / table size: this is what triggers a rehash. */
    public double usedFactor() {
        return (double) (this.size + this.deleted) / this.m;
    }

    // Return all occupied flights as an array
    public Flight[] liveFlights() {
        Flight[] live = new Flight[this.size];
        int j = 0;
        for (int i = 0; i < this.m; i++) {
            if (state[i] == OCCUPIED) {
                live[j] = this.table[i];
                j++;
            }
        }
        return live;
    }

    // Return all flights in an ArrayList
    public ArrayList<Flight> allFlights() {
        ArrayList<Flight> result = new ArrayList<>();
        for (int i = 0; i < this.m; i++) {
            if (state[i] == OCCUPIED)
                result.add(table[i]);
        }
        return result;
    }

    private static String stateName(byte s) {
        return s == EMPTY ? "empty" : (s == DELETED ? "tombstone" : "other ID");
    }

    public int findIndex(String ID) {
        lastProbes = 0;
        int HASH = hash(ID);
        StringBuilder path = trace ? new StringBuilder("home slot " + HASH + ": ") : null;

        for (int i = 0; i < m; i++) {
            int idx = (HASH + i) % m;
            lastProbes++;

            if (state[idx] == EMPTY) {
                if (path != null) { path.append(idx).append(" (empty) -> NOT FOUND"); lastPath = path.toString(); }
                totalProbes += lastProbes;
                return -1;
            }
            if (state[idx] == OCCUPIED && table[idx].flightId.equals(ID)) {
                if (path != null) { path.append(idx).append(" (match) -> FOUND"); lastPath = path.toString(); }
                totalProbes += lastProbes;
                return idx;
            }
            if (path != null) path.append(idx).append(" (").append(stateName(state[idx])).append(") -> ");
        }
        if (path != null) { path.append("table scanned, NOT FOUND"); lastPath = path.toString(); }
        totalProbes += lastProbes;
        return -1;
    }

    public Flight find(String ID) {
        int idx = findIndex(ID);
        return (idx == -1) ? null : table[idx];
    }

    // true if deletion was successful, false otherwise
    public boolean delete(String ID) {
        // Deletion probes do not count in totalProbes
        long savedTotalProbes = this.totalProbes;
        int idx = findIndex(ID);
        this.totalProbes = savedTotalProbes;

        if (idx == -1)
            return false;

        table[idx] = null;
        state[idx] = DELETED;   // never EMPTY: that would cut the probe chain

        size--;
        this.deleted++;
        return true;
    }

    public void rehash(int newCapacity) {
        Flight[] oldtable = this.table;
        byte[] oldstate = this.state;
        int oldm = this.m;

        this.m = newCapacity;
        this.table = new Flight[newCapacity];
        this.state = new byte[newCapacity];

        this.size = 0;
        this.deleted = 0;

        // Save statistics so reinsertions don't count
        long savedTotalProbes = this.totalProbes;
        long savedCollisions = this.collisions;
        long savedLastProbes = this.lastProbes;
        boolean savedTrace = this.trace;
        String savedPath = this.lastPath;
        this.trace = false;

        for (int i = 0; i < oldm; i++) {
            if (oldstate[i] == OCCUPIED) {
                insert(oldtable[i]);
            }
        }

        // Restore statistics
        this.totalProbes = savedTotalProbes;
        this.collisions = savedCollisions;
        this.lastProbes = savedLastProbes;
        this.trace = savedTrace;
        this.lastPath = savedPath;
    }

    // Insert a flight
    public boolean insert(Flight flight) {
        lastProbes = 0;

        int HASH = hash(flight.flightId);
        boolean collided = (state[HASH] != EMPTY);
        StringBuilder path = trace ? new StringBuilder("home slot " + HASH + ": ") : null;

        int firstdeleted = -1;
        int nextoption = -1;

        for (int i = 0; i < m; i++) {
            int idx = (HASH + i) % m;
            lastProbes++;

            if (state[idx] == EMPTY) {
                nextoption = (firstdeleted != -1) ? firstdeleted : idx;
                if (path != null) path.append(idx).append(" (empty) -> ");
                break;
            }
            else if (state[idx] == DELETED) {
                if (path != null) path.append(idx).append(" (tombstone) -> ");
                if (firstdeleted == -1)
                    firstdeleted = idx;
            }
            else if (table[idx].flightId.equals(flight.flightId)) {
                if (path != null) { path.append(idx).append(" (same ID) -> DUPLICATE, rejected"); lastPath = path.toString(); }
                totalProbes += lastProbes;
                return false;
            }
            else if (path != null) {
                path.append(idx).append(" (other ID) -> ");
            }
        }

        // Table has no empty slot but has a deleted slot
        if (nextoption == -1 && firstdeleted != -1)
            nextoption = firstdeleted;

        // Expand if there is no available slot
        if (nextoption == -1) {
            totalProbes += lastProbes;
            rehash(m * 2);
            return insert(flight);
        }

        // Reusing a deleted slot
        if (state[nextoption] == DELETED)
            this.deleted--;

        // Actual insertion
        table[nextoption] = flight;
        state[nextoption] = OCCUPIED;
        size++;

        totalProbes += lastProbes;
        if (collided)
            collisions++;
        if (path != null) {
            path.append("stored in slot ").append(nextoption);
            lastPath = path.toString();
        }

        // Rehash when live + tombstones exceed half the table.
        // Mostly tombstones -> clean at the same size, otherwise double.
        if (usedFactor() > 0.5)
            rehash(loadFactor() > 0.25 ? m * 2 : m);

        return true;
    }
}
