package com.rlclones.ai.brain;

import java.util.Random;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SparseActionParityTest {
    private static float max(float[] q,int mask){
        float best=Float.NEGATIVE_INFINITY;
        for(int a=0;a<q.length;a++)if((mask&(1<<a))!=0&&q[a]>best)best=q[a];
        return best==Float.NEGATIVE_INFINITY?0f:best;
    }
    private static int argmax(float[] q,int mask,Random random){
        int best=-1,ties=0;float bestQ=Float.NEGATIVE_INFINITY;
        for(int a=0;a<q.length;a++){
            if((mask&(1<<a))==0)continue;
            float v=q[a];
            if(v>bestQ+1e-6f){bestQ=v;best=a;ties=1;}
            else if(Math.abs(v-bestQ)<=1e-6f){ties++;if(random.nextInt(ties)==0)best=a;}
        }
        return best;
    }
    @Test void preservesBitsActionsAndRandomConsumption(){
        Random source=new Random(20261129),a=new Random(9),b=new Random(9);
        float[] special={Float.NaN,Float.POSITIVE_INFINITY,Float.NEGATIVE_INFINITY,0f,-0f,1e-6f,Math.nextUp(1e-6f),Math.nextDown(1e-6f),1f,-1f};
        for(int i=0;i<100000;i++){
            QTable.Entry e=new QTable.Entry(1+source.nextInt(32));
            for(int j=0;j<e.q.length;j++)e.q[j]=i%3==0?special[source.nextInt(special.length)]:i%3==1?Float.intBitsToFloat(source.nextInt()):source.nextInt(5)*1e-6f;
            int m=i%7==0?0:i%7==1?-1:i%7==2?1<<31:source.nextInt();
            assertEquals(Float.floatToRawIntBits(max(e.q,m)),Float.floatToRawIntBits(QTable.max(e,m)));
            assertEquals(argmax(e.q,m,a),QTable.argmax(e,m,b));
            assertEquals(a.nextLong(),b.nextLong());
        }
    }
}
