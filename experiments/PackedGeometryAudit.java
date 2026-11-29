import java.util.*;
public final class PackedGeometryAudit {
    record Point(double x,double y,double z) {}
    static final class Packed {
        final double[] x,y,z;
        Packed(Point[] p){x=new double[p.length];y=new double[p.length];z=new double[p.length];for(int i=0;i<p.length;i++){x[i]=p[i].x;y[i]=p[i].y;z[i]=p[i].z;}}
        void set(int i,Point p){x[i]=p.x;y[i]=p.y;z[i]=p.z;}
    }
    static void objects(Point[] p,double x,double y,double z,double[] out){for(int i=0;i<p.length;i++){Point a=p[i];double dx=a.x-x,dy=a.y-y,dz=a.z-z;out[i]=dx*dx+dy*dy+dz*dz;}}
    static void packed(Packed p,double x,double y,double z,double[] out){for(int i=0;i<p.x.length;i++){double dx=p.x[i]-x,dy=p.y[i]-y,dz=p.z[i]-z;out[i]=dx*dx+dy*dy+dz*dz;}}
    static Point[] points(int n,Random r,double center){Point[] p=new Point[n];for(int i=0;i<n;i++)p[i]=new Point(center+r.nextDouble()*256-128,center+r.nextDouble()*256-128,center+r.nextDouble()*256-128);return p;}
    static volatile double sink;
    static long bench(boolean packed,int n,boolean moving){Random r=new Random(71);Point[] p=points(n,r,0);Packed a=new Packed(p);double[] out=new double[n];double sum=0;long t=System.nanoTime();for(int j=0;j<20000;j++){if(moving){int i=j%n;Point q=new Point(j*.001,0,0);if(packed)a.set(i,q);else p[i]=q;}double x=j*.001;if(packed)packed(a,x,1,2,out);else objects(p,x,1,2,out);sum+=out[j%n];}sink=sum;return System.nanoTime()-t;}
    public static void main(String[] args){Random r=new Random(19);long checks=0;for(int n:new int[]{1,7,31,128,257,1024})for(int j=0;j<1000;j++){double c=j%2==0?0:29_999_000;Point[] p=points(n,r,c);Packed a=new Packed(p);int k=r.nextInt(n);Point q=new Point(c,-0.0,c);p[k]=q;a.set(k,q);double[] b=new double[n],d=new double[n];objects(p,c,c,c,b);packed(a,c,c,c,d);for(int i=0;i<n;i++){if(Double.doubleToRawLongBits(b[i])!=Double.doubleToRawLongBits(d[i]))throw new AssertionError();checks++;}}System.out.println("PACKED raw-bit checks="+checks);for(int n:new int[]{32,256,1024})for(boolean moving:new boolean[]{false,true}){for(int i=0;i<3;i++){bench(false,n,moving);bench(true,n,moving);}long[] a=new long[7],b=new long[7];for(int i=0;i<7;i++){if(i%2==0){a[i]=bench(false,n,moving);b[i]=bench(true,n,moving);}else{b[i]=bench(true,n,moving);a[i]=bench(false,n,moving);}}Arrays.sort(a);Arrays.sort(b);System.out.printf("n=%d moving=%s objects=%.3f packed=%.3f ratio=%.3f%n",n,moving,a[3]/1e6,b[3]/1e6,(double)a[3]/b[3]);}}
}
