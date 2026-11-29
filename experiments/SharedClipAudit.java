import java.util.*;
public final class SharedClipAudit {
    record Box(int x0,int y0,int z0,int x1,int y1,int z1) {}
    static final class Section {
        final BitSet bits=new BitSet(4096);
        final LinkedHashMap<Box,int[]> cache=new LinkedHashMap<>(16,.75f,true);
        void set(int p,boolean b){if(bits.get(p)!=b){bits.set(p,b);cache.clear();}}
        int[] scan(Box b){int[] a=new int[4096];int n=0;for(int z=b.z0;z<=b.z1;z++)for(int y=b.y0;y<=b.y1;y++)for(int x=b.x0;x<=b.x1;x++){int p=x|(z<<4)|(y<<8);if(bits.get(p))a[n++]=p;}return Arrays.copyOf(a,n);}
        // Immutable to callers: consume with a checksum, do not expose mutable storage.
        private int[] clip(Box b){int[] a=cache.get(b);if(a==null){a=scan(b);if(cache.size()==16)cache.remove(cache.keySet().iterator().next());cache.put(b,a);}return a;}
        long sum(Box b,boolean shared){long s=0;for(int p:shared?clip(b):scan(b))s=s*31+p;return s;}
    }
    static Box box(Random r){int x=r.nextInt(16),y=r.nextInt(16),z=r.nextInt(16);return new Box(x,y,z,x+r.nextInt(16-x),y+r.nextInt(16-y),z+r.nextInt(16-z));}
    static volatile long sink;
    static long bench(boolean shared,boolean overlap){Random r=new Random(5);Section s=new Section();for(int i=0;i<4096;i++)s.set(i,r.nextInt(8)==0);Box[] b=new Box[100];for(int i=0;i<100;i++)b[i]=box(r);long sum=0,start=System.nanoTime();for(int t=0;t<1000;t++){if(t%20==0)s.set(r.nextInt(4096),r.nextBoolean());for(int i=0;i<100;i++)sum+=s.sum(b[overlap?i%4:i],shared);}sink=sum;return System.nanoTime()-start;}
    public static void main(String[] args){Random r=new Random(7);Section s=new Section();long n=0;for(int t=0;t<2000;t++){s.set(r.nextInt(4096),r.nextBoolean());Box b=box(r);for(int i=0;i<50;i++){if(i%7==0)b=box(r);if(!Arrays.equals(s.scan(b),s.clip(b)))throw new AssertionError();n++;}}System.out.println("exact arrays: "+n);for(boolean overlap:new boolean[]{true,false}){for(int w=0;w<2;w++){bench(false,overlap);bench(true,overlap);}long[] a=new long[5],b=new long[5];for(int i=0;i<5;i++){if(i%2==0){a[i]=bench(false,overlap);b[i]=bench(true,overlap);}else{b[i]=bench(true,overlap);a[i]=bench(false,overlap);}}Arrays.sort(a);Arrays.sort(b);System.out.printf("overlap=%s direct=%.3fms shared=%.3fms ratio=%.3f%n",overlap,a[2]/1e6,b[2]/1e6,(double)a[2]/b[2]);}}
}
