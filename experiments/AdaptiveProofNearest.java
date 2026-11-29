import java.util.Arrays;
import java.util.Random;

/** Experimental shared geometry only. Caller reports all membership/order/eligibility changes. */
public final class AdaptiveProofNearest {
    private static final double EPS=1e-5;
    private double[] xyz=new double[0];
    private long epoch;
    private double travel;
    private boolean enabled;
    private int cooldown,frames,queries,hits;
    long reused,scans,direct,proofFrames;

    void update(double[] p,boolean changed,int expectedQueries){
        if(p.length%3!=0)throw new IllegalArgumentException();
        for(double v:p)ProofNearest.check(v);
        if(changed||p.length!=xyz.length){xyz=p.clone();invalidate();cooldown=0;}
        boolean tryProof=expectedQueries>=16 && p.length>=96 && cooldown==0;
        if(cooldown>0)cooldown--;
        if(tryProof && frames>=4){
            if(queries>0 && hits*5L<queries){tryProof=false;cooldown=16;}
            frames=queries=hits=0;
        }
        if(tryProof){
            double step=0;
            for(int i=0;i<p.length;i+=3){
                double d=Math.abs(p[i]-xyz[i])+Math.abs(p[i+1]-xyz[i+1])+Math.abs(p[i+2]-xyz[i+2]);
                step=Math.max(step,d);
            }
            if(step>.25){tryProof=false;cooldown=16;}
            else if(step!=0)travel=Math.nextUp(travel+step+EPS);
        }
        System.arraycopy(p,0,xyz,0,p.length);
        if(!tryProof||travel>1_000_000)invalidate();
        enabled=tryProof;
        if(enabled){frames++;proofFrames++;}
    }
    private void invalidate(){epoch++;travel=0;frames=queries=hits=0;}
    private double d2(int i,double x,double y,double z){
        double dx=xyz[i*3]-x,dy=xyz[i*3+1]-y,dz=xyz[i*3+2]-z;
        return dx*dx+dy*dy+dz*dz;
    }
    int reference(double x,double y,double z,double radius){
        double best=radius*radius;int index=-1;
        for(int i=0;i<xyz.length/3;i++){double d=d2(i,x,y,z);if(d<best){best=d;index=i;}}
        return index;
    }
    final class Cursor {
        final double radius;
        long seen=-1;
        double at,ax,ay,az,first,second;
        int winner=-1;
        Cursor(double r){if(!(r>=0&&r<=128))throw new IllegalArgumentException();radius=r;}
        int query(double x,double y,double z){
            ProofNearest.check(x);ProofNearest.check(y);ProofNearest.check(z);
            if(!enabled){direct++;return reference(x,y,z,radius);}
            queries++;
            if(seen==epoch){
                double m=Math.abs(x-ax)+Math.abs(y-ay)+Math.abs(z-az)+(travel-at)+EPS;
                if(winner<0?first-m>radius+EPS:first+m<radius-EPS&&first+m<second-m-EPS){hits++;reused++;return winner;}
            }
            scans++;seen=epoch;at=travel;ax=x;ay=y;az=z;
            double a=Double.POSITIVE_INFINITY,b=Double.POSITIVE_INFINITY;int best=-1;
            for(int i=0;i<xyz.length/3;i++){
                double d=d2(i,x,y,z);if(d<a){b=a;a=d;best=i;}else if(d<b)b=d;
            }
            first=Math.sqrt(a);second=Math.sqrt(b);winner=a<radius*radius?best:-1;return winner;
        }
    }
    static final String[] MODES={"slow","dense","ties","fast","churn","mixed"};
    static volatile long sink;
    static long exercise(int mode,int observers,int ticks,boolean verify,boolean adaptive){
        Random r=new Random(175+mode);double center=verify&&mode%2==0?29_999_000:0;
        double[] p=new double[768];double span=mode==1?2:40;
        for(int i=0;i<p.length;i++)p[i]=center+(r.nextDouble()-.5)*span*2;
        AdaptiveProofNearest k=new AdaptiveProofNearest();Cursor[] c=new Cursor[observers];
        for(int i=0;i<observers;i++)c[i]=k.new Cursor(i%7==0?0:24);
        long checksum=0,start=System.nanoTime();
        for(int t=0;t<ticks;t++){
            boolean change=mode==4&&t%11==0;
            if(change){p=Arrays.copyOf(p,(t%22==0?128:256)*3);for(int i=0;i<p.length;i++)p[i]=center+(r.nextDouble()-.5)*span*2;}
            double move=mode==3||mode==5&&t%200>=100?2:.008;
            for(int i=0;i<p.length;i++)p[i]+=(r.nextDouble()-.5)*move;
            if(mode==2)System.arraycopy(p,0,p,3,3);
            if(adaptive)k.update(p,change,observers);else {if(p.length!=k.xyz.length)k.xyz=p.clone();else System.arraycopy(p,0,k.xyz,0,p.length);}
            for(int i=0;i<observers;i++){
                double x=center+Math.sin(t*.01+i)*.5,y=center+Math.cos(t*.01+i)*.5;
                int got=adaptive?c[i].query(x,y,center):k.reference(x,y,center,c[i].radius);
                if(verify&&got!=k.reference(x,y,center,c[i].radius))throw new AssertionError(mode+"/"+t+"/"+i);
                checksum+=got;
            }
        }
        long time=System.nanoTime()-start;sink=checksum;
        if(verify)System.out.printf("%s parity=%d reused=%d scans=%d direct=%d proofFrames=%d%n",MODES[mode],(long)ticks*observers,k.reused,k.scans,k.direct,k.proofFrames);
        return time;
    }
    public static void main(String[] args){
        for(int m=0;m<MODES.length;m++)exercise(m,100,2000,true,true);
        for(int m:new int[]{0,3,5})for(int n:new int[]{1,10,100}){
            for(int i=0;i<2;i++){exercise(m,n,1000,false,false);exercise(m,n,1000,false,true);}
            long[] a=new long[5],b=new long[5];
            for(int i=0;i<5;i++)if(i%2==0){a[i]=exercise(m,n,2000,false,false);b[i]=exercise(m,n,2000,false,true);}else{b[i]=exercise(m,n,2000,false,true);a[i]=exercise(m,n,2000,false,false);}
            Arrays.sort(a);Arrays.sort(b);System.out.printf("BENCH %s observers=%d ref_ms=%.3f adaptive_ms=%.3f ratio=%.3f%n",MODES[m],n,a[2]/1e6,b[2]/1e6,(double)a[2]/b[2]);
        }
    }
}
