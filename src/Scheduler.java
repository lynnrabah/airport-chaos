import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

//keeps the registry and the runway BSTs in sync
public class Scheduler {
	public static final String[] DEFAULT_RUNWAYS={"R1","R2","R3","R4","R5"};
	public static final long STEP_MINUTES=5; //slot search step
	private static final int INITIAL_CAPACITY=64; //small so a resize happens while loading
	private FlightRegistry registry;
	private ArrayList<String> runwayNames;
	private ArrayList<RunwayBST> runways;
	private boolean trace=false;

	public Scheduler() {
		reset();
	}

	//start again with empty structures
	private void reset() {
		registry=new FlightRegistry(INITIAL_CAPACITY);
		registry.trace=trace;
		runwayNames=new ArrayList<String>();
		runways=new ArrayList<RunwayBST>();
		for (String r : DEFAULT_RUNWAYS) {
			ensureRunway(r);
		}
	}

	//"R12" gives 12, anything else gives -1
	public static int runwayNumber(String name) {
		if (name==null || name.length()<2 || name.length()>6 || name.charAt(0)!='R') return -1;
		int v=0;
		for (int i=1;i<name.length();i++) {
			char c=name.charAt(i);
			if (c<'0' || c>'9') return -1;
			v=v*10+(c-'0');
		}
		return v;
	}

	//add a tree for a new runway, keeping the numeric order
	private void ensureRunway(String name) {
		for (String r : runwayNames) {
			if (r.equals(name)) return;
		}
		int num=runwayNumber(name);
		int pos=runwayNames.size();
		for (int i=0;i<runwayNames.size();i++) {
			if (runwayNumber(runwayNames.get(i))>num) { pos=i; break; }
		}
		RunwayBST bst=new RunwayBST(name);
		bst.setTrace(trace);
		runwayNames.add(pos,name);
		runways.add(pos,bst);
	}

	public int runwayCount() {
		return runwayNames.size();
	}

	public String runwayName(int index) {
		return runwayNames.get(index);
	}

	public String runwayList() {
		return String.join(", ",runwayNames);
	}

	//"R1" gives 0, error for an unknown runway
	public int runwayIndex(String runway) {
		if (runway!=null) {
			String r=runway.trim().toUpperCase();
			for (int i=0;i<runwayNames.size();i++) {
				if (runwayNames.get(i).equals(r)) {
					return i;
				}
			}
		}
		throw new IllegalArgumentException("Unknown runway '"+runway+"' (available: "+runwayList()+")");
	}

	//build new structures from the CSV, so LOAD resets everything
	public int load(String csvPath,List<String> errors) throws IOException {
		//read the file first, so a missing file keeps the current data
		List<Flight> rows=CsvLoader.load(csvPath,errors);
		reset();
		boolean savedTrace=trace;
		setTrace(false); //no trace lines while loading
		int loaded=0;
		for (Flight f : rows) {
			ensureRunway(f.runway); //runways come from the file
			StringBuilder msg=new StringBuilder();
			if (addFlight(f,msg)) {
				loaded++;
			} else {
				errors.add("Flight "+f.flightId+" rejected: "+msg);
			}
		}
		setTrace(savedTrace);
		return loaded;
	}

	//"ID1, ID2, ID3"
	public static String idList(List<Flight> flights) {
		StringBuilder sb=new StringBuilder();
		for (int i=0;i<flights.size();i++) {
			if (i>0) sb.append(", ");
			sb.append(flights.get(i).flightId);
		}
		return sb.toString();
	}

	//check, then insert into the registry and the BST
	public boolean addFlight(Flight f,StringBuilder message) {
		int idx;
		try {
			idx=runwayIndex(f.runway);
		} catch (IllegalArgumentException e) {
			message.append(e.getMessage());
			return false;
		}
		if (f.start>=f.end) {
			message.append("start time must be before end time");
			return false;
		}
		//check duplicates first, otherwise it would conflict with itself
		if (registry.find(f.flightId)!=null) {
			if (trace) System.out.println("  [TRACE HASH] "+registry.lastPath);
			message.append("duplicate flight ID ").append(f.flightId);
			return false;
		}
		RunwayBST bst=runways.get(idx);
		if (bst.hasConflict(f.start,f.end)) {
			List<Flight> conflicts=bst.findConflicts(f.start,f.end);
			message.append("interval overlaps on ").append(f.runway)
				   .append(" with ").append(idList(conflicts));
			return false;
		}
		registry.insert(f);
		if (trace) System.out.println("  [TRACE HASH] insert "+f.flightId+": "+registry.lastPath
				+ " | probes "+registry.lastProbes+" | load factor "+String.format("%.3f",registry.loadFactor()));
		bst.insert(f);
		return true;
	}

	//remove from the BST, mark CANCELLED, keep it in the registry
	public boolean cancelFlight(String id) {
		return cancelFlight(id,new StringBuilder());
	}

	//same, but says why it failed
	public boolean cancelFlight(String id,StringBuilder message) {
		Flight f=registry.find(id);
		if (trace) System.out.println("  [TRACE HASH] find "+id+": "+registry.lastPath);
		if (f==null) {
			message.append("flight ").append(id).append(" not found");
			return false;
		}
		if (!f.isActive()) {
			message.append("flight ").append(id).append(" is already CANCELLED");
			return false;
		}
		//delete first, because the BST key is (start, id)
		runways.get(runwayIndex(f.runway)).delete(f.start,f.flightId);
		f.status="CANCELLED";
		return true;
	}

	//move a flight and keep its duration, put it back if the new time conflicts
	public boolean rescheduleFlight(String id,long newStart,StringBuilder message) {
		Flight f=registry.find(id);
		if (trace) System.out.println("  [TRACE HASH] find "+id+": "+registry.lastPath);
		if (f==null) {
			message.append("flight ").append(id).append(" not found");
			return false;
		}
		if (!f.isActive()) {
			message.append("flight ").append(id).append(" is CANCELLED and cannot be rescheduled");
			return false;
		}
		RunwayBST bst=runways.get(runwayIndex(f.runway));
		long newEnd=newStart+f.duration();
		bst.delete(f.start,f.flightId); //remove with the old key
		if (bst.hasConflict(newStart,newEnd)) { //conflict: put it back
			List<Flight> conflicts=bst.findConflicts(newStart,newEnd);
			bst.insert(f);
			message.append("new interval overlaps with ").append(idList(conflicts));
			return false;
		}
		long oldStart=f.start;
		f.start=newStart; //change the times while it is outside the tree
		f.end=newEnd;
		f.status=(newStart>f.originalStart) ? "DELAYED" : "SCHEDULED";
		bst.insert(f); //insert with the new key
		message.append(id).append(" moved from ").append(TimeUtil.format(oldStart))
			   .append(" to ").append(TimeUtil.format(newStart))
			   .append(" (status ").append(f.status).append(")");
		return true;
	}

	//conflicts on a runway, for the command layer
	public List<Flight> checkConflict(String runway,long s,long e) {
		RunwayBST bst=runways.get(runwayIndex(runway));
		bst.hasConflict(s,e); //prints the trace when TRACE is on
		boolean t=bst.isTrace();
		bst.setTrace(false);
		List<Flight> result=bst.findConflicts(s,e);
		bst.setTrace(t);
		return result;
	}

	//try every 5 minutes until the interval is free
	public long earliestFreeSlot(String runway,long from,long duration) {
		RunwayBST bst=runways.get(runwayIndex(runway));
		boolean t=bst.isTrace();
		bst.setTrace(false); //one trace line instead of one per slot
		long slot=from;
		long tries=1;
		while (bst.hasConflict(slot,slot+duration)) {
			slot+=STEP_MINUTES;
			tries++;
		}
		bst.setTrace(t);
		if (t) {
			System.out.println("  [TRACE SLOT "+runway.trim().toUpperCase()+"] searched from "
					+ TimeUtil.format(from)+": "+tries+" slot(s) tried, first free start "
					+ TimeUtil.format(slot));
		}
		return slot;
	}

	public RunwayBST getRunway(String runway) {
		return runways.get(runwayIndex(runway));
	}

	public RunwayBST getRunway(int index) {
		return runways.get(index);
	}

	public FlightRegistry getRegistry() {
		return registry;
	}

	//pass the TRACE setting to the registry and the trees
	public void setTrace(boolean on) {
		this.trace=on;
		registry.trace=on;
		for (RunwayBST bst : runways) {
			bst.setTrace(on);
		}
	}

	//counts per runway, load factors and probes
	public String stats() {
		int n=runways.size();
		int[] scheduled=new int[n];
		int[] delayed=new int[n];
		int[] cancelled=new int[n];
		for (Flight f : registry.allFlights()) {
			int i=runwayIndex(f.runway);
			if ("CANCELLED".equals(f.status)) cancelled[i]++;
			else if ("DELAYED".equals(f.status)) delayed[i]++;
			else scheduled[i]++;
		}
		int totalS=0,totalD=0,totalC=0;
		StringBuilder sb=new StringBuilder();
		sb.append("--- Per runway (active = flights currently in the BST) ---\n");
		for (int i=0;i<n;i++) {
			sb.append(String.format("%s: active=%d scheduled=%d delayed=%d cancelled=%d bstSize=%d bstHeight=%d%n",
					runwayNames.get(i),scheduled[i]+delayed[i],scheduled[i],delayed[i],cancelled[i],
					runways.get(i).size(),runways.get(i).height()));
			totalS+=scheduled[i];
			totalD+=delayed[i];
			totalC+=cancelled[i];
		}
		sb.append(String.format("--- Totals: flights=%d SCHEDULED=%d DELAYED=%d CANCELLED=%d%n",
				registry.size,totalS,totalD,totalC));
		sb.append(String.format(
				"--- Registry: m=%d loadFactor=%.3f (with tombstones %.3f) tombstones=%d totalProbes=%d collisions=%d lastProbes=%d",
				registry.m,registry.loadFactor(),registry.usedFactor(),registry.deleted,
				registry.totalProbes,registry.collisions,registry.lastProbes));
		return sb.toString();
	}
}