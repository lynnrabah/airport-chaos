import java.util.ArrayList;
import java.util.List;

public class CrisisEngine {

    // a flight may be delayed at most this long, otherwise it is cancelled
    public static final long MAX_DELAY_MINUTES = 120;

    private final Scheduler sched;
    private boolean trace = false;

    public CrisisEngine(Scheduler s) {
        this.sched = s;
    }

    public void setTrace(boolean on) {
        this.trace = on;
    }

    // Scenario A: delay the affected flights by priority, cancel if the delay is over 120 minutes
    public CrisisReport runwayClosure(String runway, long from, long to) {
        if (from >= to) {
            throw new IllegalArgumentException("Closure start must be before closure end.");
        }
        RunwayBST bst=sched.getRunway(runway); // error if the runway does not exist
        String rw = runway.trim().toUpperCase();
        CrisisReport report = new CrisisReport("RUNWAY_CLOSURE " + rw
                + " [" + TimeUtil.format(from) + ", " + TimeUtil.format(to) + ")");

        // collect affected flights (overlap test: start < to and end > from)
        List<Flight> affected = new ArrayList<>();
        for (Flight f : bst.inorder()) {
            if (f.isActive() && f.start < to && f.end > from) {
                affected.add(f);
            }
        }

        // remove them all from the tree first
        for (Flight f : affected) {
            if (!bst.delete(f)) {
                report.notes.add("WARNING: " + f.flightId + " was not found in the " + rw + " tree.");
            }
        }

        // order by priority, then original start, then ID
        // first sort by (originalStart, id), then stable counting sort on priority
        sortByOriginalStart(affected);
        Flight[] ordered = SortUtil.countingSortByPriority(affected.toArray(new Flight[0]), trace);

        // place each flight in that order
        for (Flight f : ordered) {
            long oldStart = f.start;
            long oldEnd = f.end;
            long duration = f.duration();
            long slot = sched.earliestFreeSlot(rw, to, duration);
            long delay=slot-f.originalStart; // delay is measured from the original start
            String oldText = f.flightId + " [" + rw + ", P" + f.priority + "] "
                    + TimeUtil.format(oldStart) + " - " + TimeUtil.format(oldEnd);

            if (delay > MAX_DELAY_MINUTES) {
                f.status = "CANCELLED";                         // stays out of the BST, kept in the registry
                report.cancelled++;
                report.lines.add(oldText+"  ->  status=CANCELLED (would need +"+delay+" min > "
                        + MAX_DELAY_MINUTES + ")");
            } else {
                f.start=slot; // safe, the flight is outside the tree
                f.end = slot + duration;
                f.status = "DELAYED";
                bst.insert(f);
                report.delayed++;
                report.totalDelayMinutes += delay;
                report.lines.add(oldText + "  ->  " + TimeUtil.format(f.start) + " - "
                        + TimeUtil.format(f.end)+"  status=DELAYED (+"+delay+" min)");
            }
        }
        report.affected = affected.size();
        report.notes.add("Total delay counts delayed flights only, measured from each original start.");
        return report;
    }

    // insertion sort by (originalStart, flightId)
    private static void sortByOriginalStart(List<Flight> list) {
        for (int i = 1; i < list.size(); i++) {
            Flight key = list.get(i);
            int j = i - 1;
            while (j >= 0 && startsAfter(list.get(j), key)) {
                list.set(j + 1, list.get(j));
                j--;
            }
            list.set(j + 1, key);
        }
    }

    private static boolean startsAfter(Flight x, Flight y) {
        if (x.originalStart != y.originalStart) {
            return x.originalStart > y.originalStart;
        }
        return x.flightId.compareTo(y.flightId) > 0;
    }

    // Scenario B: report conflicts, then use the earliest later free slot
    public CrisisReport emergencyInsert(Flight f) {
        sched.runwayIndex(f.runway); // error if the runway does not exist
        if (f.start >= f.end) {
            throw new IllegalArgumentException("Start time must be before end time.");
        }
        CrisisReport report = new CrisisReport("EMERGENCY_INSERT " + f.flightId + " on " + f.runway
                + " [" + TimeUtil.format(f.start) + ", " + TimeUtil.format(f.end) + ")");

        if (sched.getRegistry().find(f.flightId) != null) {
            report.notes.add("ERROR: flight ID " + f.flightId + " already exists. Nothing inserted.");
            return report;
        }

        List<Flight> conflicts = sched.checkConflict(f.runway, f.start, f.end);
        StringBuilder msg = new StringBuilder();

        if (conflicts.isEmpty()) {
            report.notes.add("Requested interval is conflict-free.");
            if (sched.addFlight(f, msg)) {
                report.notes.add("Inserted " + f.flightId + " at the requested time.");
                report.lines.add(f.flightId+" ["+f.runway+", P"+f.priority+"] inserted "
                        + TimeUtil.format(f.start)+" - "+TimeUtil.format(f.end)+"  status="+f.status);
            } else {
                report.notes.add("ERROR: insertion failed: " + msg);
            }
            return report;
        }

        // conflict: report it, then use the earliest later slot
        report.notes.add("Requested interval CONFLICTS with " + conflicts.size() + " flight(s).");
        for (Flight c : conflicts) {
            report.conflicts.add(c.flightId);
            report.lines.add("conflict: "+c.flightId+" ["+f.runway+", P"+c.priority+"] "
                    + TimeUtil.format(c.start)+" - "+TimeUtil.format(c.end)+"  status="+c.status);
        }
        long duration = f.duration();
        long slot = sched.earliestFreeSlot(f.runway, f.start + Scheduler.STEP_MINUTES, duration);
        report.notes.add("Earliest feasible later slot: " + TimeUtil.format(slot)
                + " - " + TimeUtil.format(slot + duration)
                + " (+" + (slot - f.start) + " min). No existing flight was moved.");

        // the emergency flight is new, so it is created at the chosen slot
        Flight placed = new Flight(f.flightId, f.airline, f.origin, f.destination, f.runway,
                slot, slot + duration, f.priority);
        if (sched.addFlight(placed, msg)) {
            report.notes.add("Inserted " + placed.flightId + " at the offered slot.");
            report.lines.add(placed.flightId+" ["+placed.runway+", P"+placed.priority+"] requested "
                    + TimeUtil.format(f.start)+" - "+TimeUtil.format(f.end)+"  ->  inserted "
                    + TimeUtil.format(placed.start)+" - "+TimeUtil.format(placed.end)
                    + "  status="+placed.status);
        } else {
            report.notes.add("ERROR: insertion at the offered slot failed: " + msg);
        }
        return report;
    }

    // Scenario C: cancel every active flight that starts in [from, to)
    public CrisisReport massCancel(long from, long to) {
        if (from >= to) {
            throw new IllegalArgumentException("Window start must be before window end.");
        }
        CrisisReport report = new CrisisReport("MASS_CANCEL [" + TimeUtil.format(from)
                + ", " + TimeUtil.format(to) + ")");

        for (int i=0;i<sched.runwayCount();i++) {
            // rangeSearch returns a copy, so cancelling is safe
            List<Flight> inWindow = sched.getRunway(i).rangeSearch(from, to);
            for (Flight f : inWindow) {
                String oldText=f.flightId+" ["+sched.runwayName(i)+", P"+f.priority+"] "
                        + TimeUtil.format(f.start) + " - " + TimeUtil.format(f.end);
                if (sched.cancelFlight(f.flightId)) {
                    report.cancelled++;
                    report.lines.add(oldText+"  ->  status=CANCELLED");
                }
            }
        }
        report.affected = report.cancelled;
        return report;
    }
}
