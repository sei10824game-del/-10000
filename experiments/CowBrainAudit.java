import java.util.*;
public final class CowBrainAudit {
    static final int ACTIONS=32, ROWS=256, CLONES=300;
    // Private row data. All writes replace a row; snapshots may safely share row references.
    static final class Row {final float[] q;final int[] n,d;final int visits;Row(){q=new float[ACTIONS];n=new int[ACTIONS];d=new int[ACTIONS];visits=0;}Row(Row old,int a,float v){q=old.q.clone();n=old.n.clone();d=old.d.clone();q[a]=v;n[a]++;d[a]+=a&1;visits=old.visits+1;}}
    static final class Cow {final Row[] rows;Cow(Row[] r){rows=r.clone();}void update(int i,int a,float v){rows[i]=new Row(rows[i],a,v);}}
    static final class Ref {final float[][] q=new float[ROWS][ACTIONS];final int[][] n=new int[ROWS][ACTIONS],d=new int[ROWS][ACTIONS];final int[] visits=new int[ROWS];void update(int i,int a,float v){q[i][a]=v;n[i][a]++;d[i][a]+=a&1;visits[i]++;}}
    static void same(Cow c,Ref b,int i){Row r=c.rows[i];if(!Arrays.equals(r.q,b.q[i])||!Arrays.equals(r.n,b.n[i])||!Arrays.equals(r.d,b.d[i])||r.visits!=b.visits[i])throw new AssertionError();}
    static int unique(Cow[] c){Set<Row> s=Collections.newSetFromMap(new IdentityHashMap<>());for(Cow x:c)Collections.addAll(s,x.rows);return s.size();}
    public static void main(String[] args){Row[] seed=new Row[ROWS];Arrays.setAll(seed,i->new Row());Cow[] c=new Cow[CLONES];Ref[] b=new Ref[CLONES];for(int i=0;i<CLONES;i++){c[i]=new Cow(seed);b[i]=new Ref();}System.out.println("initial unique rows="+unique(c)+" eager rows="+CLONES*ROWS);Random r=new Random(10824);long checks=0;for(int t=0;t<100000;t++){int k=r.nextInt(CLONES),i=r.nextInt(ROWS),a=r.nextInt(ACTIONS);float v=r.nextFloat()*20-10;c[k].update(i,a,v);b[k].update(i,a,v);same(c[k],b[k],i);same(c[(k+1)%CLONES],b[(k+1)%CLONES],i);checks+=2;if(t==2999||t==29999)System.out.println("updates="+(t+1)+" unique="+unique(c));}for(int k=0;k<CLONES;k++)for(int i=0;i<ROWS;i++){same(c[k],b[k],i);checks++;}System.out.println("checks="+checks+" final unique rows="+unique(c));}
}
