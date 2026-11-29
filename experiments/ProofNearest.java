import java.util.Random;

/** Standalone geometry experiment. Fixed, ordered, already-eligible candidate positions only. */
public final class ProofNearest {
    private static final double LIMIT=30_000_000.0, EPS=1e-5;
    private final double[] xyz;
    private final double radius, radius2;
    private double ax,ay,az,first,second;
    private int winner=-1;
    private boolean valid;
    long full, reused;
    ProofNearest(double[] xyz,double radius){
        if(xyz.length%3!=0 || !(radius>=0 && radius<=128))throw new IllegalArgumentException();
        for(double x:xyz)check(x);
        this.xyz=xyz.clone();this.radius=radius;this.radius2=radius*radius;
    }
    static void check(double x){if(!(Math.abs(x)<=LIMIT))throw new IllegalArgumentException();}
    private double d2(int i,double x,double y,double z){
        double dx=xyz[3*i]-x,dy=xyz[3*i+1]-y,dz=xyz[3*i+2]-z;
        return dx*dx+dy*dy+dz*dz;
    }
    int reference(double x,double y,double z){
        int best=-1;double d=radius2;
        for(int i=0;i<xyz.length/3;i++){double v=d2(i,x,y,z);if(v<d){d=v;best=i;}}
        return best;
    }
    int query(double x,double y,double z){
        check(x);check(y);check(z);
        if(valid){
            // L1 displacement bounds Euclidean displacement. Strict margin protects ties and rounding.
            double m=Math.abs(x-ax)+Math.abs(y-ay)+Math.abs(z-az)+EPS;
            if(winner<0 ? first-m>radius+EPS : first+m<radius-EPS && first+m<second-m-EPS){
                reused++;return winner;
            }
        }
        full++;ax=x;ay=y;az=z;valid=true;
        double a=Double.POSITIVE_INFINITY,b=Double.POSITIVE_INFINITY;int best=-1;
        for(int i=0;i<xyz.length/3;i++){
            double v=d2(i,x,y,z);
            if(v<a){b=a;a=v;best=i;}else if(v<b){b=v;}
        }
        first=Math.sqrt(a);second=Math.sqrt(b);winner=a<radius2?best:-1;
        return winner;
    }
    static long run(boolean proof,double[] p,double[][] q,int repeats){
        ProofNearest k=new ProofNearest(p,24);long checksum=0,start=System.nanoTime();
        for(int r=0;r<repeats;r++)for(double[] v:q)checksum+=proof?k.query(v[0],v[1],v[2]):k.reference(v[0],v[1],v[2]);
        long time=System.nanoTime()-start; sink=checksum; return time;
    }
    static volatile long sink;
    public static void main(String[] args){
        Random r=new Random(10824);long comparisons=0,full=0,reused=0;
        for(int scene=0;scene<2000;scene++){
            int n=scene%25==0?0:1+r.nextInt(256);double center=scene%7==0?29_999_800:0;
            double[] p=new double[n*3];for(int i=0;i<p.length;i++)p[i]=center+r.nextDouble()*100-50;
            if(n>=2&&scene%3==0)System.arraycopy(p,0,p,3,3);
            double radius=scene%13==0?0:1+r.nextDouble()*127;ProofNearest k=new ProofNearest(p,radius);
            double x=center,y=center,z=center;
            for(int j=0;j<500;j++){
                if(j%40==0){x=center+r.nextDouble()*40-20;y=center+r.nextDouble()*40-20;z=center+r.nextDouble()*40-20;}
                else{x+=r.nextDouble()*.1-.05;y+=r.nextDouble()*.1-.05;z+=r.nextDouble()*.1-.05;}
                if(k.query(x,y,z)!=k.reference(x,y,z))throw new AssertionError(scene+"/"+j);comparisons++;
            }
            full+=k.full;reused+=k.reused;
        }
        // Radius and equal-distance boundaries, including adjacent representable values.
        for(double c:new double[]{0,29_999_800,-29_999_800})for(double rad:new double[]{0,1,6,24,128}){
            ProofNearest k=new ProofNearest(new double[]{c-1,c,c,c+1,c,c,c+rad,c,c},rad);
            for(double x:new double[]{c,Math.nextUp(c),Math.nextDown(c),c+rad,Math.nextUp(c+rad),Math.nextDown(c+rad),c}){
                if(k.query(x,c,c)!=k.reference(x,c,c))throw new AssertionError("boundary");comparisons++;
            }
            full+=k.full;reused+=k.reused;
        }
        System.out.printf("PARITY comparisons=%d full=%d reused=%d%n",comparisons,full,reused);
        double[] p=new double[256*3];for(int i=0;i<p.length;i++)p[i]=r.nextDouble()*100-50;
        p[0]=0;p[1]=0;p[2]=0;double[][] q=new double[10000][3];for(int i=0;i<q.length;i++){q[i][0]=Math.sin(i*.01)*.5;q[i][1]=Math.cos(i*.01)*.5;}
        for(int i=0;i<4;i++){run(false,p,q,3);run(true,p,q,3);}
        long[] a=new long[7],b=new long[7];for(int i=0;i<7;i++){if(i%2==0){a[i]=run(false,p,q,10);b[i]=run(true,p,q,10);}else{b[i]=run(true,p,q,10);a[i]=run(false,p,q,10);}}
        java.util.Arrays.sort(a);java.util.Arrays.sort(b);System.out.printf("BENCH stationary candidates=256 queries=100000 median_ref_ms=%.3f median_proof_ms=%.3f%n",a[3]/1e6,b[3]/1e6);
    }
}
