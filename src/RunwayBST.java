import java.util.ArrayList;

//one unbalanced BST per runway, keyed by (start time, flight ID)
public class RunwayBST {

	//each node keeps its own copy of the start, plus the end and the flight
	static class Node {
		long start; //key (copy of flight.start)
		long end; //end time
		Flight flight;
		Node left;
		Node right;
		Node(Flight f) {
			this.flight=f;
			this.start=f.start;
			this.end=f.end;
		}
	}

	private Node root;
	private boolean trace;
	private String name="?";

	//nodes touched by the last operation
	public long lastVisited;

	public RunwayBST() { }

	public RunwayBST(String name) {
		this.name=name;
	}

	public void setName(String name) { this.name=name; }
	public void setTrace(boolean on) { this.trace=on; }
	public boolean isTrace() { return trace; }
	Node getRoot() { return root; }

	//compare by start time, then by flight ID
	private static int compare(long s1,String id1,long s2,String id2) {
		int c=Long.compare(s1,s2);
		if (c!=0) return c;
		return id1.compareTo(id2);
	}

	//helpers for the TRACE output
	private static String label(Node n) {
		return n.flight.flightId+"@"+TimeUtil.format(n.start).substring(11);
	}

	private static String describe(Node n) {
		if (n==null) return "none";
		return n.flight.flightId+" ["+TimeUtil.format(n.start).substring(11)
				+ "-"+TimeUtil.format(n.end).substring(11)+")";
	}

	private static String pathText(ArrayList<String> path) {
		StringBuilder sb=new StringBuilder();
		int n=path.size();
		if (n==0) return "(at the root)";
		for (int i=0;i<n;i++) {
			if (n>14 && i==6) {
				sb.append(" -> ... (").append(n-11).append(" more) ...");
				i=n-6;
			}
			if (sb.length()>0) sb.append(" -> ");
			sb.append(path.get(i));
		}
		return sb.toString();
	}

	private void say(String msg) {
		System.out.println("  [TRACE BST "+name+"] "+msg);
	}

	//walk down from the root, O(h)
	public Node search(long start,String flightId) {
		Node cur=root;
		long visited=0;
		ArrayList<String> path=trace ? new ArrayList<String>() : null;
		while (cur!=null) {
			visited++;
			if (path!=null) path.add(label(cur));
			int c=compare(start,flightId,cur.start,cur.flight.flightId);
			if (c==0) {
				lastVisited=visited;
				if (path!=null) say("search "+flightId+": path "+pathText(path)+" -> FOUND");
				return cur;
			}
			cur=(c<0) ? cur.left : cur.right;
		}
		lastVisited=visited;
		if (path!=null) say("search "+flightId+": path "+pathText(path)+" -> not found");
		return null;
	}

	public Node search(Flight f) {
		return search(f.start,f.flightId);
	}

	private static Node minNode(Node n) {
		while (n!=null && n.left!=null) n=n.left;
		return n;
	}

	private static Node maxNode(Node n) {
		while (n!=null && n.right!=null) n=n.right;
		return n;
	}

	//next flight in time order
	public Node successorNode(Node node) {
		if (node==null) return null;
		if (node.right!=null) return minNode(node.right); //leftmost node of the right subtree
		Node cur=root; //otherwise the closest ancestor with a larger key
		Node succ=null;
		while (cur!=null) {
			if (compare(cur.start,cur.flight.flightId,node.start,node.flight.flightId)>0) {
				succ=cur;
				cur=cur.left;
			} else {
				cur=cur.right;
			}
		}
		return succ;
	}

	//previous flight in time order
	public Node predecessorNode(Node node) {
		if (node==null) return null;
		if (node.left!=null) return maxNode(node.left);
		Node cur=root;
		Node pred=null;
		while (cur!=null) {
			if (compare(cur.start,cur.flight.flightId,node.start,node.flight.flightId)<0) {
				pred=cur;
				cur=cur.right;
			} else {
				cur=cur.left;
			}
		}
		return pred;
	}

	public Node successor(Flight f) { return successorNode(search(f.start,f.flightId)); }
	public Node predecessor(Flight f) { return predecessorNode(search(f.start,f.flightId)); }

	//last flight that starts at or before s
	public Node floor(long s) {
		Node cur=root;
		Node best=null;
		long visited=0;
		while (cur!=null) {
			visited++;
			if (cur.start<=s) { best=cur; cur=cur.right; }
			else cur=cur.left;
		}
		lastVisited+=visited;
		return best;
	}

	//first flight that starts after s
	public Node higher(long s) {
		Node cur=root;
		Node best=null;
		long visited=0;
		while (cur!=null) {
			visited++;
			if (cur.start>s) { best=cur; cur=cur.left; }
			else cur=cur.right;
		}
		lastVisited+=visited;
		return best;
	}

	//only the flight before s and the flight after s can overlap [s, e)
	public boolean hasConflict(long s,long e) {
		if (s>=e) throw new IllegalArgumentException("Invalid time interval");
		lastVisited=0;
		Node pred=floor(s);
		boolean predHits=pred!=null && pred.end>s;
		Node succ=higher(s);
		boolean succHits=succ!=null && succ.start<e;
		if (trace) {
			say("conflict check ["+TimeUtil.format(s).substring(11)+", "+TimeUtil.format(e).substring(11)
					+ "): predecessor = "+describe(pred)+(pred==null ? "" : (predHits ? " ends after start -> OVERLAP" : " ends by start -> ok"))
					+ " | successor = "+describe(succ)+(succ==null ? "" : (succHits ? " starts before end -> OVERLAP" : " starts at/after end -> ok"))
					+ " | nodes visited "+lastVisited);
		}
		return predHits || succHits;
	}

	//all flights that overlap [s, e)
	public ArrayList<Flight> findConflicts(long s,long e) {
		if (s>=e) throw new IllegalArgumentException("Invalid time interval");
		lastVisited=0;
		ArrayList<Flight> result=new ArrayList<Flight>();
		Node pred=floor(s);
		if (pred!=null && pred.end>s) result.add(pred.flight);
		Node cur=higher(s); //first flight after s
		while (cur!=null && cur.start<e) {
			result.add(cur.flight);
			cur=successorNode(cur);
		}
		if (trace) {
			say("conflict list ["+TimeUtil.format(s).substring(11)+", "+TimeUtil.format(e).substring(11)
					+ "): predecessor = "+describe(pred)+" | "+result.size()+" conflicting flight(s)"
					+ " | nodes visited "+lastVisited);
		}
		return result;
	}

	//true if the flight overlaps another one
	public boolean findConflicts(Flight f) {
		return hasConflict(f.start,f.end);
	}

	//check for conflicts first, then insert like a normal BST
	public void insert(Flight f) {
		if (hasConflict(f.start,f.end)) {
			throw new IllegalArgumentException("flight conflicts with another one");
		}
		Node n=new Node(f);
		if (root==null) {
			root=n;
			if (trace) say("insert "+f.flightId+": tree was empty, new root");
			return;
		}
		ArrayList<String> path=trace ? new ArrayList<String>() : null;
		Node cur=root;
		Node parent=null;
		int c=0;
		while (cur!=null) {
			parent=cur;
			if (path!=null) path.add(label(cur));
			c=compare(n.start,f.flightId,cur.start,cur.flight.flightId);
			if (c==0) throw new IllegalArgumentException("Duplicate flight key");
			cur=(c<0) ? cur.left : cur.right;
		}
		if (c<0) parent.left=n; else parent.right=n;
		if (path!=null) {
			say("insert "+f.flightId+": path "+pathText(path)+" -> attached as "
					+ (c<0 ? "LEFT" : "RIGHT")+" child of "+parent.flight.flightId);
		}
	}

	private void replaceChild(Node parent,Node old,Node replacement) {
		if (parent==null) root=replacement;
		else if (parent.left==old) parent.left=replacement;
		else parent.right=replacement;
	}

	//leaf, one child or two children
	public boolean delete(long start,String flightId) {
		Node parent=null;
		Node cur=root;
		ArrayList<String> path=trace ? new ArrayList<String>() : null;
		while (cur!=null) {
			int c=compare(start,flightId,cur.start,cur.flight.flightId);
			if (c==0) break;
			if (path!=null) path.add(label(cur));
			parent=cur;
			cur=(c<0) ? cur.left : cur.right;
		}
		if (cur==null) {
			if (trace) say("delete "+flightId+": not in the tree");
			return false;
		}
		String how;
		if (cur.left!=null && cur.right!=null) {
			//two children: copy the successor here, then remove the successor
			Node sp=cur;
			Node sc=cur.right;
			while (sc.left!=null) { sp=sc; sc=sc.left; }
			how="TWO children: replaced by successor "+sc.flight.flightId;
			cur.start=sc.start;
			cur.end=sc.end;
			cur.flight=sc.flight;
			replaceChild(sp,sc,sc.right);
		} else {
			Node child=(cur.left!=null) ? cur.left : cur.right;
			how=(child==null) ? "LEAF: removed" : "ONE child: child takes its place";
			replaceChild(parent,cur,child);
		}
		if (trace) say("delete "+flightId+": path "+pathText(path)+" -> "+how);
		return true;
	}

	public boolean delete(Flight f) {
		return delete(f.start,f.flightId);
	}

	//all flights in time order
	public ArrayList<Flight> inorder() {
		ArrayList<Flight> result=new ArrayList<Flight>();
		ArrayList<Node> stack=new ArrayList<Node>();
		Node cur=root;
		while (cur!=null || !stack.isEmpty()) {
			while (cur!=null) { stack.add(cur); cur=cur.left; }
			cur=stack.remove(stack.size()-1);
			result.add(cur.flight);
			cur=cur.right;
		}
		return result;
	}

	//flights that start in [lo, hi)
	public ArrayList<Flight> rangeSearch(long lo,long hi) {
		if (lo>hi) throw new IllegalArgumentException("Invalid time range");
		ArrayList<Flight> result=new ArrayList<Flight>();
		ArrayList<Node> stack=new ArrayList<Node>();
		Node cur=root;
		long visited=0;
		while (cur!=null || !stack.isEmpty()) {
			while (cur!=null) {
				visited++;
				stack.add(cur);
				cur=(cur.start>=lo) ? cur.left : null; //skip the left side if it is too early
			}
			cur=stack.remove(stack.size()-1);
			if (cur.start>=lo && cur.start<hi) result.add(cur.flight);
			cur=(cur.start<hi) ? cur.right : null; //skip the right side if it is too late
		}
		lastVisited=visited;
		if (trace) say("range search ["+TimeUtil.format(lo)+", "+TimeUtil.format(hi)+"): "
				+ result.size()+" flight(s), nodes visited "+visited);
		return result;
	}

	public int size() {
		int count=0;
		ArrayList<Node> stack=new ArrayList<Node>();
		if (root!=null) stack.add(root);
		while (!stack.isEmpty()) {
			Node n=stack.remove(stack.size()-1);
			count++;
			if (n.left!=null) stack.add(n.left);
			if (n.right!=null) stack.add(n.right);
		}
		return count;
	}

	public int height() {
		int best=0;
		ArrayList<Node> stack=new ArrayList<Node>();
		ArrayList<Integer> depth=new ArrayList<Integer>();
		if (root!=null) { stack.add(root); depth.add(1); }
		while (!stack.isEmpty()) {
			Node n=stack.remove(stack.size()-1);
			int d=depth.remove(depth.size()-1);
			if (d>best) best=d;
			if (n.left!=null) { stack.add(n.left); depth.add(d+1); }
			if (n.right!=null) { stack.add(n.right); depth.add(d+1); }
		}
		return best;
	}
}