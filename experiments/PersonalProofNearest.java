import java.util.*;

/** Shared geometry, private ordered eligibility lists. Synthetic single-threaded experiment. */
public final class PersonalProofNearest {
    static final double EPS=1e-5;
    final double[] xyz;
    double travel;
    long epoch;
    boolean enabled;
    PersonalProofNearest(double[] p){xyz=p.clone();}
    void update(double[] p,boolean proof){
        if(p.length!=xyz.length)throw new IllegalArgumentException();
        double step=0;
        if(proof)for(int i=0;i<p.length;i+=3){
            double d=Math.abs(p[i]-xyz[i])+Math.abs(p[i+1]-xyz[i+1])+Math.abs(p[i+2]-xyz[i+2]);
            step=Math.max(step,d);
        }
        boolean next=proof&&step<=.25;
        if(!next||!enabled||travel>1_000_000){epoch++;travel=0;}
        else if(step!=0)travel=Math.nextUp(travel+step+EPS);
        enabled=next;
        System.arraycopy(p,0,xyz,0,p.length);
    }
    double d2(int id,double x,double y,double z){
        double a=xyz[id*3]-x,b=xyz[id*3+1]-y,c=xyz[id*3+2]-z;
        return a*a+b*b+c*c;
    }
    final class Cursor {
        final double radius;
        int[] ids;
        long seen=-1,hit,scan,direct;
        double at,ax,ay,az,first,second;
        int winner=-1;
        Cursor(int[] ids,double r){radius=r;replace(ids);}
        // Replace on every identity/order/eligibility change, including identical coordinates.
        void replace(int[] next){ids=next.clone();seen=-1;}
        int reference(double x,double y,double z){
            double best=radius*radius;int index=-1;
            for(int id:ids){double d=d2(id,x,y,z);if(d<best){best=d;index=id;}}
            return index;
        }
        int query(double x,double y,double z){
            if(!enabled||ids.length<32){direct++;return reference(x,y,z);}
            if(seen==epoch){
                double m=Math.abs(x-ax)+Math.abs(y-ay)+Math.abs(z-az)+(travel-at)+EPS;
                if(winner<0?first-m>radius+EPS:first+m<radius-EPS&&first+m<second-m-EPS){hit++;return winner;}
            }
            seen=epoch;at=travel;ax=x;ay=y;az=z;scan++;
            double a=Double.POSITIVE_INFINITY,b=Double.POSITIVE_INFINITY;int best=-1;
            for(int id:ids){double d=d2(id,x,y,z);if(d<a){b=a;a=d;best=id;}else if(d<b)b=d;}
            first=Math.sqrt(a);second=Math.sqrt(b);winner=a<radius*radius?best:-1;return winner;
        }
    }
    static volatile long sink;
    static final String[] MODE={"slow","fast","mixed","churn","dense-ties"};
    static long run(int mode,int size,int observers,int ticks,boolean proof,boolean verify){
        Random r=new Random(8751+mode);double[] p=new double[512*3];double center=verify&&mode%2==0?29_999_000:0,span=mode==4?2:40;
        for(int i=0;i<p.length;i++)p[i]=center+(r.nextDouble()-.5)*2*span;
        PersonalProofNearest k=new PersonalProofNearest(p);Cursor[] u=new Cursor[observers];
        for(int i=0;i<observers;i++){
            int[] ids=new int[size];for(int d=0;d<size;d++)ids[d]=(i*17+d*3)%512;
            u[i]=k.new Cursor(ids,i%9==0?0:24);
        }
        long sum=0,start=System.nanoTime();
        for(int t=0;t<ticks;t++){
            double move=mode==1||mode==2&&t%200>=100?2:.008;
            for(int i=0;i<p.length;i++)p[i]+=(r.nextDouble()-.5)*move;
            if(mode==4)for(int i=0;i<30;i+=6)System.arraycopy(p,i,p,i+3,3);
            k.update(p,proof&&size>=32&&observers>=16);
            for(int i=0;i<observers;i++){
                Cursor c=u[i];
                if(mode==3&&(t+i)%11==0){int[] next=c.ids.clone();int a=r.nextInt(size),b=r.nextInt(size);int tmp=next[a];next[a]=next[b];next[b]=tmp;next[a]=r.nextInt(512);c.replace(next);}
                double x=center+Math.sin(t*.01+i)*.5,y=center+Math.cos(t*.01+i)*.5;
                int v=proof?c.query(x,y,center):c.reference(x,y,center);
                if(verify&&v!=c.reference(x,y,center))throw new AssertionError(mode+"/"+t+"/"+i);
                sum+=v;
            }
        }
        long time=System.nanoTime()-start;sink=sum;
        if(verify){long hit=0,scan=0,direct=0;for(Cursor c:u){hit+=c.hit;scan+=c.scan;direct+=c.direct;}System.out.printf("%s size=%d checks=%d hit=%d scan=%d direct=%d%n",MODE[mode],size,(long)ticks*observers,hit,scan,direct);}
        return time;
    }
    public static void main(String[] args){
        for(int m=0;m<MODE.length;m++)for(int n:new int[]{16,64,256})run(m,n,100,1000,true,true);
        for(int m:new int[]{0,1,2,3})for(int n:new int[]{16,64,256}){
            for(int i=0;i<2;i++){run(m,n,100,1000,false,false);run(m,n,100,1000,true,false);}
            long[] a=new long[5],b=new long[5];for(int i=0;i<5;i++)if(i%2==0){a[i]=run(m,n,100,1000,false,false);b[i]=run(m,n,100,1000,true,false);}else{b[i]=run(m,n,100,1000,true,false);a[i]=run(m,n,100,1000,false,false);}
            Arrays.sort(a);Arrays.sort(b);System.out.printf("BENCH %s size=%d ref=%.3f proof=%.3f ratio=%.3f%n",MODE[m],n,a[2]/1e6,b[2]/1e6,(double)a[2]/b[2]);
        }
    }
}
