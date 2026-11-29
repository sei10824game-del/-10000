import java.util.*;
/** Synthetic nearest-only scan; identical candidate order, eligibility, arithmetic and ties. */
public final class NearestLayoutAudit {
    record Point(double x,double y,double z) {}
    static int objects(Point[] p,boolean[] ok,double x,double y,double z,double limit){int best=-1;for(int i=0;i<p.length;i++){if(!ok[i])continue;Point a=p[i];double dx=a.x-x,dy=a.y-y,dz=a.z-z,d=dx*dx+dy*dy+dz*dz;if(d<limit){limit=d;best=i;}}return best;}
    static final class Packed {
        final double[] x,y,z;
        Packed(Point[] p){x=new double[p.length];y=new double[p.length];z=new double[p.length];for(int i=0;i<p.length;i++)set(i,p[i]);}
        void set(int i,Point p){x[i]=p.x;y[i]=p.y;z[i]=p.z;}
        int nearest(boolean[] ok,double a,double b,double c,double limit){int best=-1;for(int i=0;i<x.length;i++){if(!ok[i])continue;double dx=x[i]-a,dy=y[i]-b,dz=z[i]-c,d=dx*dx+dy*dy+dz*dz;if(d<limit){limit=d;best=i;}}return best;}
    }
    static Point point(Random r,double c){return new Point(c+r.nextDouble()*80-40,c+r.nextDouble()*80-40,c+r.nextDouble()*80-40);}
    static Point[] points(int n,Random r,double c){Point[] p=new Point[n];Arrays.setAll(p,i->point(r,c));return p;}
    static volatile long sink;
    static long bench(int mode,int n,int changes){Random r=new Random(71);Point[] p=points(n,r,0);boolean[] ok=new boolean[n];for(int i=0;i<n;i++)ok[i]=r.nextInt(4)!=0;Packed a=new Packed(p);Point[] updates=points(1024,r,0);long sum=0,t=System.nanoTime();for(int j=0;j<20000;j++){for(int k=0;k<changes;k++){int i=(j+k)%n;Point q=updates[(j+k)&1023];if(mode!=1)p[i]=q;if(mode==1)a.set(i,q);ok[i]=(j+k)%5!=0;}if(mode==2)a=new Packed(p);double x=j*.001;sum+=mode==0?objects(p,ok,x,1,2,576):a.nearest(ok,x,1,2,576);}sink=sum;return System.nanoTime()-t;}
    public static void main(String[] args){Random r=new Random(19);long checks=0;for(int n:new int[]{0,1,7,32,64,256,1024})for(int scene=0;scene<100;scene++){double c=scene%2==0?0:29_999_000;Point[] p=points(n,r,c);if(n>1)p[1]=p[0];Packed a=new Packed(p);boolean[] ok=new boolean[n];Arrays.fill(ok,true);for(int j=0;j<1000;j++){if(n>0){int i=r.nextInt(n);p[i]=j%5==0?new Point(c,c,c):point(r,c);a.set(i,p[i]);ok[i]=r.nextBoolean();}double x=c+r.nextDouble(),limit=j%17==0?0:576;if(objects(p,ok,x,c,c,limit)!=a.nearest(ok,x,c,c,limit))throw new AssertionError(n+"/"+scene+"/"+j);checks++;}}System.out.println("PARITY "+checks);for(int n:new int[]{32,256,1024})for(int changes:new int[]{1,8}){for(int w=0;w<3;w++)for(int m=0;m<3;m++)bench(m,n,changes);long[][] times=new long[3][5];for(int i=0;i<5;i++)for(int k=0;k<3;k++){int m=(i+k)%3;times[m][i]=bench(m,n,changes);}for(long[] a:times)Arrays.sort(a);System.out.printf("n=%d changes=%d objects=%.3f packed=%.3f rebuild=%.3f ratio=%.3f%n",n,changes,times[0][2]/1e6,times[1][2]/1e6,times[2][2]/1e6,(double)times[0][2]/times[1][2]);}}
}
