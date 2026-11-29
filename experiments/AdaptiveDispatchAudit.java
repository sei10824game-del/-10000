import java.util.*;
import java.util.concurrent.*;
/** Experimental selector for detached pure nearest-query batches. Timing affects implementation only. */
public final class AdaptiveDispatchAudit {
    static final int MIN_WORK=196608;
    static final class Estimate {
        long serial,parallel; int calls,ns,np;
        void record(boolean p,long elapsed){if(p){parallel=np++==0?elapsed:(parallel*7+elapsed)/8;}else{serial=ns++==0?elapsed:(serial*7+elapsed)/8;}}
        boolean choose(){int k=calls++;if(k<8)return (k&1)==1;if(k%32==0)return false;if(k%32==1)return true;return parallel<serial*.90;}
    }
    static final class Selector {
        final Estimate[] estimates=new Estimate[6];long serial,parallel;
        Selector(){Arrays.setAll(estimates,i->new Estimate());}
        void run(ExecutorService pool,ParallelQueryAudit.Input in,int[] out,double shift,int group)throws Exception{
            long work=(long)out.length*in.allowed()[0].length;
            if(work<MIN_WORK){ParallelQueryAudit.range(in,out,0,out.length,shift);serial++;return;}
            Estimate e=estimates[group];boolean p=e.choose();long t=System.nanoTime();
            if(p){ParallelQueryAudit.parallel(pool,in,out,shift);parallel++;}else{ParallelQueryAudit.range(in,out,0,out.length,shift);serial++;}
            e.record(p,System.nanoTime()-t);
        }
    }
    static final int[] OBS={10,100,300,100,300,300}, CAND={16,256,256,1024,1024,2048};
    static final int[] SCHEDULE={0,1,2,3,4,5,4,0,1,4,5,2};
    static volatile long sink;
    record Run(long ns,long serial,long parallel,long checks){}
    static Run run(ExecutorService pool,ParallelQueryAudit.Input[] in,int mode,int frames,boolean verify)throws Exception{
        Selector selector=new Selector();int[][] out=new int[in.length][],ref=new int[in.length][];
        for(int i=0;i<in.length;i++){out[i]=new int[OBS[i]];ref[i]=new int[OBS[i]];}
        long sum=0,checks=0,s=0,p=0,t=System.nanoTime();
        for(int f=0;f<frames;f++){
            int g=SCHEDULE[(f/8)%SCHEDULE.length];var input=in[g];double shift=f*.001;
            if(mode==2)selector.run(pool,input,out[g],shift,g);
            else if(mode==1 && (long)OBS[g]*CAND[g]>=MIN_WORK){ParallelQueryAudit.parallel(pool,input,out[g],shift);p++;}
            else{ParallelQueryAudit.range(input,out[g],0,OBS[g],shift);s++;}
            if(verify){ParallelQueryAudit.range(input,ref[g],0,OBS[g],shift);if(!Arrays.equals(ref[g],out[g]))throw new AssertionError("frame "+f);checks+=OBS[g];}
            sum+=out[g][f%OBS[g]];
        }
        sink=sum;return new Run(System.nanoTime()-t,s+selector.serial,p+selector.parallel,checks);
    }
    public static void main(String[] args)throws Exception{
        var in=new ParallelQueryAudit.Input[OBS.length];for(int i=0;i<in.length;i++)in[i]=ParallelQueryAudit.input(OBS[i],CAND[i],81+i);
        ExecutorService pool=Executors.newFixedThreadPool(4);try{
            var check=run(pool,in,2,960,true);System.out.printf("PARITY checks=%d serial=%d parallel=%d%n",check.checks,check.serial,check.parallel);
            for(int i=0;i<2;i++)for(int m=0;m<3;m++)run(pool,in,m,192,false);
            long[][] ns=new long[3][5];for(int i=0;i<5;i++)for(int k=0;k<3;k++){int m=(i+k)%3;var r=run(pool,in,m,480,false);ns[m][i]=r.ns;System.out.printf("pair=%d mode=%d ms=%.3f serial=%d parallel=%d%n",i,m,r.ns/1e6,r.serial,r.parallel);}
            for(int m=0;m<3;m++)Arrays.sort(ns[m]);System.out.printf("MEDIANS serial=%.3f fixed=%.3f adaptive=%.3f fixedRatio=%.3f adaptiveRatio=%.3f%n",ns[0][2]/1e6,ns[1][2]/1e6,ns[2][2]/1e6,(double)ns[0][2]/ns[1][2],(double)ns[0][2]/ns[2][2]);
        }finally{pool.shutdownNow();}
    }
}
