import java.util.Locale;

public class SortUtil {

	//Stability example for the report and the interview (SORT_DEMO command).
	//Eight flights in a fixed input order; counting sort on priority must keep, inside each
	//priority, the input order (S1 before S4 before S6 for priority 1, and so on).
	public static String stabilityDemo() {
		String[] ids={"S0","S1","S2","S3","S4","S5","S6","S7"};
		int[] pr={2,1,3,1,2,3,1,2};
		Flight[] in=new Flight[ids.length];
		for (int i=0;i<ids.length;i++) {
			in[i]=new Flight(ids[i],"DM","AAA","BBB","R1",i*10L,i*10L+5,pr[i]);
		}
		Flight[] out=countingSortByPriority(in,false);
		StringBuilder s=new StringBuilder();
		s.append("--- Stability example: stable counting sort on priority ---\n");
		s.append("Input  (position:id/priority): ");
		for (int i=0;i<in.length;i++) s.append(i).append(":").append(in[i].flightId).append("/P").append(in[i].priority).append("  ");
		s.append("\nOutput (id/priority)         : ");
		for (Flight f : out) s.append(f.flightId).append("/P").append(f.priority).append("  ");
		boolean stable=true;
		for (int i=1;i<out.length;i++) {
			if (out[i-1].priority==out[i].priority && out[i-1].start>out[i].start) stable=false;
		}
		s.append("\nFlights with equal priority keep their input order: ").append(stable ? "STABLE" : "NOT STABLE").append("\n");
		s.append("Why it holds: the placement loop walks the input from RIGHT to LEFT, so the last flight of a\n");
		s.append("priority is put in the last free slot of its group and earlier ones fill the slots before it.\n");
		s.append("Radix sort needs exactly this: the pass on character j must not undo the order that the\n");
		s.append("passes on positions j+1, j+2, ... already created.\n");
		//radix demo on short IDs
		String[] rid={"B2","A10","A1","B1","A"};
		Flight[] r=new Flight[rid.length];
		for (int i=0;i<rid.length;i++) r[i]=new Flight(rid[i],"DM","AAA","BBB","R1",i*10L,i*10L+5,1);
		s.append("--- LSD radix sort on IDs ").append(String.join(", ",rid)).append(" (a missing character counts as smallest) ---\n");
		int max=3;
		for (int pos=max-1;pos>=0;pos--) {
			r=countingPassById(r,pos);
			s.append(String.format(Locale.ROOT,"after pass on character position %d: ",pos));
			for (Flight f : r) s.append(f.flightId).append(" ");
			s.append("\n");
		}
		return s.toString();
	}
	
	public static Flight[] countingSortByPriority(Flight[] live, boolean trace) {
		Flight[] res=new Flight[live.length];
		int[] freq=new int[4]; //priority options are 1 2 3
		for (int i=0;i<live.length;i++){
			freq[live[i].priority]++;
		}
		if (trace) {
		    System.out.println("Counts: p1="+freq[1]+", p2="+freq[2]+", p3="+freq[3]);
		}
		int[] prefix=new int[4];
		prefix[0]=freq[0];
		for (int i=1;i<4;i++){
			prefix[i]=prefix[i-1]+freq[i];
		}
		for (int i=live.length-1;i>=0;i--){
			prefix[live[i].priority]--;
			res[prefix[live[i].priority]]=live[i];
		}
		return res;
	}
	
	//0 means "this ID is too short to have a character here"
	private static int digitAt(String id,int pos){
		if (pos>=id.length()) return 0;
		return id.charAt(pos);
	}

	public static Flight[] countingPassById(Flight[] live,int pos){
		int n=live.length;
		Flight[] res=new Flight[n];
		int[] freq=new int[128]; //buckets 0..127 -> ASCII values
		for (int i=0;i<n;i++){
			freq[digitAt(live[i].flightId,pos)]++;
		}
		int[] prefix=new int[128];
		prefix[0]=freq[0];
		for (int i=1;i<128;i++){
			prefix[i]=prefix[i-1]+freq[i];
		}
		for (int i=n-1;i>=0;i--){
			int d=digitAt(live[i].flightId,pos);
			prefix[d]--;
			res[prefix[d]]=live[i];
		}
		return res;
	}

	public static Flight[] radixSortById(Flight[] live,boolean trace){
		//number of passes=length of the longest ID
		int max=0;
		for (int i=0;i<live.length;i++){
			if (live[i].flightId.length()>max){
				max=live[i].flightId.length();
			}
		}
		for (int pos=max-1;pos>=0;pos--){
			live=countingPassById(live,pos);
			if (trace){
				System.out.println("Pass on character position "+pos+", first IDs:");
				for (int i=0;i<Math.min(5,live.length);i++){
					System.out.println("  "+live[i].flightId);
				}
			}
		}
		return live;
	}


}