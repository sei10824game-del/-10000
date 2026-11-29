import java.util.Random;
import java.util.Arrays;

/** Shared motion certificate for an ordered eligible candidate set. Single-threaded prototype. */
public final class MovingProofNearest {
    private static final double EPS=1e-5;
    private double[] xyz;
    private long epoch;
    private double travel;
    MovingProofNearest(double[] initial){replace(initial);}
    private static void validate(double[] p){
        if(p.length%3!=0)throw new IllegalArgumentException();
        for(double v:p)ProofNearest.check(v);
    }
    // Caller must replace on identity/order/eligibility changes, even at identical coordinates.
    void replace(double[] p){validate(p);xyz=p.clone();epoch++;travel=0;}
    // Same ordered candidate identities and eligibility only; no mutable array escapes.
    void move(double[] p){
        if(p.length!=xyz.length)throw new IllegalArgumentException();
        validate(p);double step=0;
        for(int i=0;i<p.length;i+=3){
            double d=Math.abs(p[i]-xyz[i])+Math.abs(p[i+1]-xyz[i+1])+Math.abs(p[i+2]-xyz[i+2]);
            step=Math.max(step,d);
        }
        System.arraycopy(p,0,xyz,0,p.length);
        if(step!=0)travel=Math.nextUp(travel+step+EPS);
        if(travel>1_000_000){epoch++;travel=0;}
    }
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
        private final double radius;
        private long seenEpoch=-1;
        private double anchorTravel,ax,ay,az,first,second;
        private int winner=-1;
        long full,reused;
        Cursor(double radius){if(!(radius>=0&&radius<=128))throw new IllegalArgumentException();this.radius=radius;}
        int query(double x,double y,double z){
            ProofNearest.check(x);ProofNearest.check(y);ProofNearest.check(z);
            if(seenEpoch==epoch){
                double m=Math.abs(x-ax)+Math.abs(y-ay)+Math.abs(z-az)+(travel-anchorTravel)+EPS;
                if(winner<0?first-m>radius+EPS:first+m<radius-EPS&&first+m<second-m-EPS){reused++;return winner;}
            }
            full++;seenEpoch=epoch;anchorTravel=travel;ax=x;ay=y;az=z;
            double a=Double.POSITIVE_INFINITY,b=Double.POSITIVE_INFINITY;int best=-1;
            for(int i=0;i<xyz.length/3;i++){
                double d=d2(i,x,y,z);if(d<a){b=a;a=d;best=i;}else if(d<b)b=d;
            }
            first=Math.sqrt(a);second=Math.sqrt(b);winner=a<radius*radius?best:-1;return winner;
        }
    }
    static volatile long sink;
    static final String[] NAMES={"sparse-slow","dense","ties","fast-motion","membership-churn"};
    static void exercise(int mode){
        Random r=new Random(9812+mode);long checks=0,full=0,reused=0;
        for(int scene=0;scene<40;scene++){
            double c=scene%8==0?29_999_000:0;
            double span=mode==1?3:40;
            double[] p=new double[128*3];for(int i=0;i<p.length;i++)p[i]=c+(r.nextDouble()-.5)*span*2;
            MovingProofNearest k=new MovingProofNearest(p);Cursor[] cursors=new Cursor[40];double[][] q=new double[40][3];
            for(int i=0;i<40;i++){cursors[i]=k.new Cursor(i%7==0?0:24);Arrays.fill(q[i],c);}
            for(int tick=0;tick<150;tick++){
                double step=mode==3?3:.015;
                for(int i=0;i<p.length;i++)p[i]+=(r.nextDouble()-.5)*step;
                if(mode==2&&p.length>=6)System.arraycopy(p,0,p,3,3);
                if(mode==4&&tick%7==0){p=Arrays.copyOf(p,(tick%14==0?64:128)*3);for(int i=0;i<p.length;i++)p[i]=c+(r.nextDouble()-.5)*span*2;k.replace(p);}else k.move(p);
                for(int i=0;i<40;i++){
                    for(int d=0;d<3;d++)q[i][d]+=(r.nextDouble()-.5)*step;
                    double[] a=q[i];int got=cursors[i].query(a[0],a[1],a[2]);
                    if(got!=k.reference(a[0],a[1],a[2],cursors[i].radius))throw new AssertionError(mode+"/"+scene+"/"+tick+"/"+i);checks++;
                }
            }
            for(Cursor u:cursors){full+=u.full;reused+=u.reused;}
        }
        System.out.printf("%s parity=%d full=%d reused=%d reuse=%.3f%%%n",NAMES[mode],checks,full,reused,100.0*reused/checks);
    }
    // Includes the shared position validation, update, copy, and certificate maintenance in both paths.
    static long bench(boolean proof,int observers,int mode){
        Random r=new Random(222);double[] p=new double[256*3];for(int i=0;i<p.length;i++)p[i]=r.nextDouble()*80-40;
        MovingProofNearest k=new MovingProofNearest(p);Cursor[] u=new Cursor[observers];for(int i=0;i<observers;i++)u[i]=k.new Cursor(24);
        long sum=0,t=System.nanoTime();
        for(int tick=0;tick<2000;tick++){
            double move=mode==3?2:.008;
            for(int i=0;i<p.length;i++)p[i]+=(r.nextDouble()-.5)*move;
            if(proof)k.move(p);else System.arraycopy(p,0,k.xyz,0,p.length);
            for(int i=0;i<observers;i++){
                double x=Math.sin(tick*.01+i)*.5,y=Math.cos(tick*.01+i)*.5;
                sum+=proof?u[i].query(x,y,0):k.reference(x,y,0,24);
            }
        }
        long elapsed=System.nanoTime()-t;sink=sum;return elapsed;
    }
    public static void main(String[] args){
        for(int mode=0;mode<NAMES.length;mode++)exercise(mode);
        for(int mode:new int[]{0,3})for(int observers:new int[]{1,10,100}){
            for(int warm=0;warm<3;warm++){bench(false,observers,mode);bench(true,observers,mode);}
            long[] a=new long[5],b=new long[5];for(int i=0;i<5;i++){
                if(i%2==0){a[i]=bench(false,observers,mode);b[i]=bench(true,observers,mode);}else{b[i]=bench(true,observers,mode);a[i]=bench(false,observers,mode);}
            }
            Arrays.sort(a);Arrays.sort(b);System.out.printf("BENCH %s observers=%d ref_ms=%.3f proof_ms=%.3f ratio=%.3f%n",NAMES[mode],observers,a[2]/1e6,b[2]/1e6,(double)a[2]/b[2]);
        }
    }
}
