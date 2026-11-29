import java.util.*;
/** Standalone direct-mapped second-hit cache, compared with existing SectionBits cursor. */
public final class AdaptiveClipAudit {
    record Box(int lx,int hx,int lz,int hz,int ly,int hy) {
        boolean contains(int p){int x=p&15,z=(p>>4)&15,y=p>>8;return x>=lx&&x<=hx&&z>=lz&&z<=hz&&y>=ly&&y<=hy;}
    }
    // Same algorithm as the existing SectionBits.nextClipped.
    static int next(BitSet bits,int from,Box b){
        int start=(b.ly<<8)|(b.lz<<4)|b.lx,end=(b.hy<<8)|(b.hz<<4)|b.hx;
        int p=bits.nextSetBit(Math.max(start,from));
        while(p>=0&&p<=end){int x=p&15,z=(p>>4)&15,n;
            if(z<b.lz)n=(p&~255)+(b.lz<<4)+b.lx;
            else if(z>b.hz)n=(p&~255)+256+(b.lz<<4)+b.lx;
            else if(x<b.lx)n=(p&~15)+b.lx;
            else if(x>b.hx)n=(p&~15)+16+b.lx;
            else return p;p=bits.nextSetBit(n);
        }return -1;
    }
    static final class Section {
        final BitSet bits=new BitSet(4096);
        final Box[] keys=new Box[16];final int[][] values=new int[16][];
        long hits,admissions;
        void set(int p,boolean b){if(bits.get(p)==b)return;bits.set(p,b);for(int i=0;i<keys.length;i++)if(keys[i]!=null&&keys[i].contains(p)){keys[i]=null;values[i]=null;}}
        int[] collect(Box b){int[] a=new int[8];int n=0;for(int p=next(bits,0,b);p>=0;p=next(bits,p+1,b)){if(n==a.length)a=Arrays.copyOf(a,n*2);a[n++]=p;}return Arrays.copyOf(a,n);}
        // A first visit records only a key. Second visit admits the result; collisions bypass safely.
        int[] lookup(Box b){int slot=(b.hashCode()^(b.hashCode()>>>16))&15;if(!b.equals(keys[slot])){keys[slot]=b;values[slot]=null;return null;}if(values[slot]==null){int[] a=collect(b);if(a.length>256)return null;values[slot]=a;admissions++;}else hits++;return values[slot];}
        long sum(Box b,boolean cache){long s=0;int[] a=cache?lookup(b):null;if(a!=null){for(int p:a)s=s*31+p;}else for(int p=next(bits,0,b);p>=0;p=next(bits,p+1,b))s=s*31+p;return s;}
    }
    static Box box(Random r){int x=r.nextInt(16),y=r.nextInt(16),z=r.nextInt(16);return new Box(x,x+r.nextInt(16-x),z,z+r.nextInt(16-z),y,y+r.nextInt(16-y));}
    static int[] brute(BitSet bits,Box b){return bits.stream().filter(b::contains).toArray();}
    static volatile long sink;
    static long bench(boolean cache,int distinct){Random r=new Random(42);Section s=new Section();for(int i=0;i<4096;i++)if(r.nextInt(8)==0)s.bits.set(i);Box[] boxes=new Box[distinct];Arrays.setAll(boxes,i->box(r));long sum=0,t=System.nanoTime();for(int tick=0;tick<1000;tick++){if(tick%20==0)s.set(r.nextInt(4096),r.nextBoolean());for(int i=0;i<100;i++)sum+=s.sum(boxes[i%distinct],cache);}sink=sum;return System.nanoTime()-t;}
    public static void main(String[] args){Random r=new Random(89);Section s=new Section();long n=0;for(int i=0;i<4096;i++)s.bits.set(i,r.nextBoolean());Box[] boxes=new Box[64];Arrays.setAll(boxes,i->box(r));for(int t=0;t<1000;t++){s.set(r.nextInt(4096),r.nextBoolean());for(int i=0;i<100;i++){Box b=boxes[r.nextInt(boxes.length)];int[] a=s.lookup(b);if(a==null)a=s.collect(b);if(!Arrays.equals(a,brute(s.bits,b)))throw new AssertionError("mismatch");n++;}}System.out.printf("parity=%d hits=%d admissions=%d%n",n,s.hits,s.admissions);for(int d:new int[]{1,4,16,100}){for(int w=0;w<3;w++){bench(false,d);bench(true,d);}long[] a=new long[7],b=new long[7];for(int i=0;i<7;i++){if(i%2==0){a[i]=bench(false,d);b[i]=bench(true,d);}else{b[i]=bench(true,d);a[i]=bench(false,d);}}Arrays.sort(a);Arrays.sort(b);System.out.printf("distinct=%d direct=%.3fms cache=%.3fms ratio=%.3f%n",d,a[3]/1e6,b[3]/1e6,(double)a[3]/b[3]);}}
}
