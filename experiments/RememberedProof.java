import java.util.*;

/** Private, ordered, already-eligible remembered positions. No live world reads. */
public final class RememberedProof {
    private final double[] p;
    private final double r, r2;
    private long version, checked=-1;
    private double ax,ay,az,first,second;
    private int winner=-1;
    long scans,hits;
    RememberedProof(int n,double r){
        if(n<0 || !(r>=0&&r<=128))throw new IllegalArgumentException();
        p=new double[3*n];this.r=r;r2=r*r;
    }
    private static void check(double v){if(!(Math.abs(v)<=30_000_000))throw new IllegalArgumentException();}
    void set(int i,double x,double y,double z){
        check(x);check(y);check(z);int j=3*i;
        if(p[j]!=x||p[j+1]!=y||p[j+2]!=z){p[j]=x;p[j+1]=y;p[j+2]=z;invalidate();}
    }
    // Mandatory on eligibility, identity, order, expiration, or rule changes. Rebuild externally if list size changes.
    void invalidate(){version++;checked=-1;}
    private double d2(int j,double x,double y,double z){double a=p[j]-x,b=p[j+1]-y,c=p[j+2]-z;return a*a+b*b+c*c;}
    int reference(double x,double y,double z){double best=r2;int id=-1;for(int j=0;j<p.length;j+=3){double d=d2(j,x,y,z);if(d<best){best=d;id=j/3;}}return id;}
    int query(double x,double y,double z){
        check(x);check(y);check(z);
        if(checked==version){
            double m=Math.abs(x-ax)+Math.abs(y-ay)+Math.abs(z-az)+1e-5;
            if(winner<0?first-m>r+1e-5:first+m<r-1e-5&&first+m<second-m-1e-5){hits++;return winner;}
        }
        scans++;checked=version;ax=x;ay=y;az=z;
        double a=Double.POSITIVE_INFINITY,b=Double.POSITIVE_INFINITY;int id=-1;
        for(int j=0;j<p.length;j+=3){double d=d2(j,x,y,z);if(d<a){b=a;a=d;id=j/3;}else if(d<b)b=d;}
        first=Math.sqrt(a);second=Math.sqrt(b);winner=a<r2?id:-1;return winner;
    }
    static volatile long sink;
    static long run(int mode,int n,int ticks,boolean proof,boolean verify){
        Random rand=new Random(1031+mode);RememberedProof[] a=new RememberedProof[100];
        double center=verify?29_999_000:0;
        for(int i=0;i<a.length;i++){a[i]=new RememberedProof(n,24);for(int j=0;j<n;j++)a[i].set(j,center+rand.nextDouble()*80-40,center+rand.nextDouble()*80-40,center+rand.nextDouble()*80-40);}
        long sum=0,begin=System.nanoTime();
        for(int t=0;t<ticks;t++)for(int i=0;i<a.length;i++){
            RememberedProof k=a[i];
            // Simulates private sightings, not live positions. Identical seeded events in both paths.
            if(n>0&&(mode==2||(t+i)% (mode==1?5:100)==0)){
                int j=rand.nextInt(n);k.set(j,center+rand.nextDouble()*80-40,center+rand.nextDouble()*80-40,center+rand.nextDouble()*80-40);
            }
            if((t+i)%79==0)k.invalidate();
            double x=center+Math.sin(t*.01+i)*.5,y=center+Math.cos(t*.01+i)*.5;
            int id=proof?k.query(x,y,center):k.reference(x,y,center);
            if(verify&&id!=k.reference(x,y,center))throw new AssertionError(mode+"/"+t+"/"+i);
            sum+=id;
        }
        long elapsed=System.nanoTime()-begin;sink=sum;
        if(verify){long h=0,s=0;for(RememberedProof k:a){h+=k.hits;s+=k.scans;}System.out.printf("parity mode=%d n=%d checks=%d hits=%d scans=%d%n",mode,n,100L*ticks,h,s);}
        return elapsed;
    }
    public static void main(String[] args){
        for(int mode=0;mode<3;mode++)for(int n:new int[]{16,64,256})run(mode,n,1000,true,true);
        for(int mode=0;mode<3;mode++)for(int n:new int[]{16,64,256}){
            for(int i=0;i<3;i++){run(mode,n,1000,false,false);run(mode,n,1000,true,false);}
            long[] a=new long[7],b=new long[7];
            for(int i=0;i<7;i++){if(i%2==0){a[i]=run(mode,n,1000,false,false);b[i]=run(mode,n,1000,true,false);}else{b[i]=run(mode,n,1000,true,false);a[i]=run(mode,n,1000,false,false);}}
            Arrays.sort(a);Arrays.sort(b);System.out.printf("bench mode=%d n=%d ref=%.3f proof=%.3f ratio=%.3f%n",mode,n,a[3]/1e6,b[3]/1e6,(double)a[3]/b[3]);
        }
    }
}
