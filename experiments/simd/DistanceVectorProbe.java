import jdk.incubator.vector.DoubleVector;
import jdk.incubator.vector.VectorSpecies;
import jdk.incubator.vector.VectorOperators;
import java.util.Arrays;
import java.util.Random;

/** Standalone experiment: no Minecraft, native drivers or production JVM flags. */
public final class DistanceVectorProbe {
    static final VectorSpecies<Double> SPECIES=DoubleVector.SPECIES_PREFERRED;
    static volatile long sink;
    static void scalar(double[] x,double[] y,double[] z,double limit,boolean[] out,int n){
        for(int i=0;i<n;i++)out[i]=x[i]*x[i]+y[i]*y[i]+z[i]*z[i]<=limit;
    }
    static void vector(double[] x,double[] y,double[] z,double limit,boolean[] out,int n){
        int end=SPECIES.loopBound(n),i=0;
        for(;i<end;i+=SPECIES.length()){
            var a=DoubleVector.fromArray(SPECIES,x,i);
            var b=DoubleVector.fromArray(SPECIES,y,i);
            var c=DoubleVector.fromArray(SPECIES,z,i);
            a.mul(a).add(b.mul(b)).add(c.mul(c)).compare(VectorOperators.LE,limit).intoArray(out,i);
        }
        for(;i<n;i++)out[i]=x[i]*x[i]+y[i]*y[i]+z[i]*z[i]<=limit;
    }
    static void verify(){
        Random r=new Random(10824);
        double[] x=new double[1024],y=x.clone(),z=x.clone();
        boolean[] a=new boolean[1024],b=a.clone();
        double[] special={0,-0.0,Double.NaN,Double.POSITIVE_INFINITY,Double.NEGATIVE_INFINITY,Double.MAX_VALUE,Double.MIN_VALUE,1,Math.nextDown(1.0),Math.nextUp(1.0)};
        long checked=0;
        for(int k=0;k<2000;k++){
            int n=r.nextInt(1025);
            for(int i=0;i<n;i++){
                x[i]=r.nextDouble()*256-128;y[i]=r.nextDouble()*256-128;z[i]=r.nextDouble()*256-128;
                if(i%11==0)x[i]=special[r.nextInt(special.length)];
                if(i%13==0)y[i]=special[r.nextInt(special.length)];
                if(i%17==0)z[i]=special[r.nextInt(special.length)];
            }
            double limit=k%7==0?special[r.nextInt(special.length)]:r.nextDouble()*16384;
            if(n>0&&k%5==0){int i=r.nextInt(n);limit=x[i]*x[i]+y[i]*y[i]+z[i]*z[i];}
            Arrays.fill(a,false);Arrays.fill(b,false);
            scalar(x,y,z,limit,a,n);vector(x,y,z,limit,b,n);
            if(!Arrays.equals(a,b))throw new AssertionError("mask mismatch at batch "+k);
            checked+=n;
        }
        System.out.println("verified decisions="+checked+" lanes="+SPECIES.length());
    }
    static long measure(boolean simd,double[] x,double[] y,double[] z,boolean[] out,int repetitions){
        long sum=0,start=System.nanoTime();
        for(int r=0;r<repetitions;r++){
            double limit=4096+(r&255);
            if(simd)vector(x,y,z,limit,out,x.length);else scalar(x,y,z,limit,out,x.length);
            sum+=out[r%x.length]?1:0;
        }
        long elapsed=System.nanoTime()-start;sink=sum;return elapsed;
    }
    public static void main(String[] args){
        verify();
        Random random=new Random(10824);
        for(int n:new int[]{16,64,256,1024,4096}){
            double[] x=new double[n],y=new double[n],z=new double[n];boolean[] out=new boolean[n];
            for(int i=0;i<n;i++){x[i]=random.nextDouble()*128-64;y[i]=random.nextDouble()*128-64;z[i]=random.nextDouble()*128-64;}
            int reps=Math.max(2000,2_000_000/n);
            for(int i=0;i<6;i++){measure(false,x,y,z,out,reps);measure(true,x,y,z,out,reps);}
            long[] a=new long[7],b=new long[7];
            for(int i=0;i<7;i++){
                if(i%2==0){a[i]=measure(false,x,y,z,out,reps);b[i]=measure(true,x,y,z,out,reps);}
                else{b[i]=measure(true,x,y,z,out,reps);a[i]=measure(false,x,y,z,out,reps);}
            }
            Arrays.sort(a);Arrays.sort(b);
            System.out.printf(java.util.Locale.ROOT,"n=%d scalar=%.3fms vector=%.3fms ratio=%.3f%n",n,a[3]/1e6,b[3]/1e6,(double)a[3]/b[3]);
        }
    }
}
