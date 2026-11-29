import java.util.*;
import java.util.concurrent.*;

/** Standalone deterministic grid model, not Minecraft navigation. */
public final class RouteProofAudit {
    static final int W=32,N=W*W,S=16;
    record Key(int start,int goal,int budget) {}
    static int section(int p){return (p%W)/8+4*((p/W)/8);}
    static final class World {
        final boolean[] wall=new boolean[N]; final long[] version=new long[S];
        void set(int p,boolean b){if(wall[p]!=b){wall[p]=b;version[section(p)]++;}}
        World snapshot(){World w=new World();System.arraycopy(wall,0,w.wall,0,N);System.arraycopy(version,0,w.version,0,S);return w;}
    }
    record Cert(World identity,Key key,int[] path,int reads,long[] versions) {
        boolean valid(World w,Key k){if(w!=identity||!key.equals(k))return false;for(int m=reads;m!=0;m&=m-1){int i=Integer.numberOfTrailingZeros(m);if(versions[i]!=w.version[i])return false;}return true;}
    }
    static Cert solve(World view,World identity,Key k){
        int[] prev=new int[N],queue=new int[N];Arrays.fill(prev,-2);int head=0,tail=0,reads=0,visits=0;
        reads|=1<<section(k.start);reads|=1<<section(k.goal);
        if(!view.wall[k.start]&&!view.wall[k.goal]){prev[k.start]=-1;queue[tail++]=k.start;}
        int[] result=null;
        while(head<tail&&visits++<k.budget){int p=queue[head++];if(p==k.goal){int len=0;for(int v=p;v!=-1;v=prev[v])len++;result=new int[len];for(int j=len-1,v=p;j>=0;j--,v=prev[v])result[j]=v;break;}
            for(int d=0;d<4;d++){int x=p%W,y=p/W;int q=switch(d){case 0->x+1<W?p+1:-1;case 1->y+1<W?p+W:-1;case 2->x>0?p-1:-1;default->y>0?p-W:-1;};if(q<0||prev[q]!=-2)continue;reads|=1<<section(q);if(!view.wall[q]){prev[q]=p;queue[tail++]=q;}}
        }
        return new Cert(identity,k,result,reads,view.version.clone());
    }
    static final class Cache {
        final Map<Key,Cert> entries=new LinkedHashMap<>();long hit,miss;
        int[] query(World w,Key k){Cert c=entries.get(k);if(c!=null&&c.valid(w,k)){hit++;return c.path;}miss++;c=solve(w,w,k);if(entries.size()>=16&&!entries.containsKey(k))entries.remove(entries.keySet().iterator().next());entries.put(k,c);return c.path;}
    }
    // Worker only receives a detached snapshot; accepting a result never blocks.
    static Future<Cert> submit(ExecutorService ex,World w,Key k){World copy=w.snapshot();return ex.submit(()->solve(copy,w,k));}
    static int[] consume(Future<Cert> f,World w,Key k)throws Exception{if(f.isDone()){Cert c=f.get();if(c.valid(w,k))return c.path;}return solve(w,w,k).path;}
    static volatile long sink;
    static long bench(boolean cached,boolean churn){Random r=new Random(51);World w=new World();for(int i=0;i<N;i++)w.set(i,r.nextInt(5)==0);Key[] keys=new Key[8];for(int i=0;i<keys.length;i++)keys[i]=new Key(i,31*W+31-i,1024);Cache c=new Cache();long sum=0,t=System.nanoTime();for(int i=0;i<10000;i++){if(i%(churn?1:100)==0)w.set(r.nextInt(N),r.nextBoolean());Key k=keys[i%keys.length];int[] p=cached?c.query(w,k):solve(w,w,k).path;sum+=p==null?0:p.length;}sink=sum;return System.nanoTime()-t;}
    public static void main(String[] args)throws Exception{
        Random r=new Random(91);World w=new World();for(int i=0;i<N;i++)w.set(i,r.nextInt(5)==0);Key[] keys=new Key[16];for(int i=0;i<keys.length;i++)keys[i]=new Key(r.nextInt(N),r.nextInt(N),1+r.nextInt(N));Cache c=new Cache();for(int i=0;i<100000;i++){if(i%13==0)w.set(r.nextInt(N),r.nextBoolean());Key k=keys[r.nextInt(keys.length)];if(!Arrays.equals(c.query(w,k),solve(w,w,k).path))throw new AssertionError("cache");}System.out.printf("CACHE checks=100000 hits=%d misses=%d%n",c.hit,c.miss);
        ExecutorService ex=Executors.newSingleThreadExecutor();long accepted=0,rejected=0;try{for(int i=0;i<2000;i++){Key k=keys[r.nextInt(keys.length)];Future<Cert> f=submit(ex,w,k);Cert cert=f.get(); // wait only in harness to test completed results
            if(i%3==0){int p=cert.key.start;w.set(p,!w.wall[p]);}else if(i%3==1)k=new Key(k.start,k.goal,k.budget+1);
            if(cert.valid(w,k))accepted++;else rejected++;
            if(!Arrays.equals(consume(f,w,k),solve(w,w,k).path))throw new AssertionError("future");}}
        finally{ex.shutdownNow();}System.out.printf("FUTURE checks=2000 accepted=%d rejected=%d%n",accepted,rejected);
        for(boolean churn:new boolean[]{false,true}){for(int i=0;i<2;i++){bench(false,churn);bench(true,churn);}long[] a=new long[5],b=new long[5];for(int i=0;i<5;i++){if(i%2==0){a[i]=bench(false,churn);b[i]=bench(true,churn);}else{b[i]=bench(true,churn);a[i]=bench(false,churn);}}Arrays.sort(a);Arrays.sort(b);System.out.printf("BENCH churn=%s ref=%.3fms proof=%.3fms ratio=%.3f%n",churn,a[2]/1e6,b[2]/1e6,(double)a[2]/b[2]);}
    }
}
