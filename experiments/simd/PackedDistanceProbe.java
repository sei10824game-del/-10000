import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

/** Compare a direct object scan against packing, vector calculation, and ordered result extraction.
 * Synthetic immutable entity positions, not a Forge world benchmark. */
public final class PackedDistanceProbe {
    record Position(double x,double y,double z){}
    static final class Workspace {
        final double[] x,y,z;
        final boolean[] mask;
        final int[] indexes;
        Workspace(int n){x=new double[n];y=new double[n];z=new double[n];mask=new boolean[n];indexes=new int[n];}
    }
    static volatile long sink;
    static int direct(List<Position> positions,Position eye,double limit,Workspace w){
        int count=0;
        for(int i=0;i<positions.size();i++){
            Position p=positions.get(i);
            double x=p.x-eye.x,y=p.y-eye.y,z=p.z-eye.z;
            if(x*x+y*y+z*z<=limit)w.indexes[count++]=i;
        }
        return count;
    }
    static int packed(List<Position> positions,Position eye,double limit,Workspace w,boolean vector){
        int n=positions.size();
        for(int i=0;i<n;i++){
            Position p=positions.get(i);
            w.x[i]=p.x-eye.x;w.y[i]=p.y-eye.y;w.z[i]=p.z-eye.z;
        }
        if(vector)DistanceVectorProbe.vector(w.x,w.y,w.z,limit,w.mask,n);
        else DistanceVectorProbe.scalar(w.x,w.y,w.z,limit,w.mask,n);
        int count=0;
        for(int i=0;i<n;i++)if(w.mask[i])w.indexes[count++]=i;
        return count;
    }
    static void verify(){
        Random r=new Random(10824);
        long checked=0;
        for(int round=0;round<2000;round++){
            int n=r.nextInt(1025);
            var positions=new ArrayList<Position>(n);
            for(int i=0;i<n;i++)positions.add(new Position(r.nextDouble()*256-128,r.nextDouble()*256-128,r.nextDouble()*256-128));
            var eye=new Position(r.nextDouble()*64,r.nextDouble()*64,r.nextDouble()*64);
            double limit=r.nextDouble()*16384;
            if(n>0&&round%5==0){
                var p=positions.get(r.nextInt(n));
                double x=p.x-eye.x,y=p.y-eye.y,z=p.z-eye.z;
                limit=x*x+y*y+z*z;
            }
            if(n>0&&round%7==0)positions.set(0,new Position(Double.NaN,0,0));
            Workspace a=new Workspace(n),b=new Workspace(n),c=new Workspace(n);
            int x=direct(positions,eye,limit,a),y=packed(positions,eye,limit,b,false),z=packed(positions,eye,limit,c,true);
            if(x!=y||x!=z||!Arrays.equals(Arrays.copyOf(a.indexes,x),Arrays.copyOf(b.indexes,y))||
                    !Arrays.equals(Arrays.copyOf(a.indexes,x),Arrays.copyOf(c.indexes,z)))
                throw new AssertionError("candidate order mismatch "+round);
            checked+=n;
        }
        System.out.println("packed verified decisions="+checked);
    }
    static long measure(int mode,List<Position> positions,Position[] eyes,Workspace w,int reps,double limit){
        long sum=0,start=System.nanoTime();
        for(int r=0;r<reps;r++){
            int n=mode==0?direct(positions,eyes[r&255],limit,w):packed(positions,eyes[r&255],limit,w,mode==2);
            sum+=n;
            if(n>0)sum+=w.indexes[r%n];
        }
        long elapsed=System.nanoTime()-start;sink=sum;return elapsed;
    }
    public static void main(String[] args){
        verify();
        Random r=new Random(10824);
        Position[] eyes=new Position[256];
        for(int i=0;i<eyes.length;i++)eyes[i]=new Position(r.nextDouble()*4,r.nextDouble()*4,r.nextDouble()*4);
        for(int n:new int[]{16,64,256,1024,4096}){
            List<Position> positions=new ArrayList<>(n);
            for(int i=0;i<n;i++)positions.add(new Position(r.nextDouble()*128-64,r.nextDouble()*128-64,r.nextDouble()*128-64));
            Workspace w=new Workspace(n);
            int reps=Math.max(1000,1_000_000/n);
            for(double limit:new double[]{1024,4096,16384}){
                for(int warm=0;warm<5;warm++)for(int mode=0;mode<3;mode++)measure(mode,positions,eyes,w,reps,limit);
                long[][] times=new long[3][9];
                for(int round=0;round<9;round++)for(int j=0;j<3;j++){
                    int mode=(j+round)%3;
                    times[mode][round]=measure(mode,positions,eyes,w,reps,limit);
                }
                for(long[] row:times)Arrays.sort(row);
                System.out.printf(java.util.Locale.ROOT,"packed n=%d limit=%.0f direct=%.3fms scalar=%.3fms vector=%.3fms direct/vector=%.3f%n",
                        n,limit,times[0][4]/1e6,times[1][4]/1e6,times[2][4]/1e6,(double)times[0][4]/times[2][4]);
            }
        }
    }
}
