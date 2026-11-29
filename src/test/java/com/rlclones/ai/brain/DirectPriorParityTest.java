package com.rlclones.ai.brain;

import java.util.Random;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DirectPriorParityTest {
    @Test void sameAsTemporaryTableAndPreservesRandom(){
        Random input=new Random(20261129),a=new Random(10824),b=new Random(10824);
        float[] special={Float.NaN,Float.POSITIVE_INFINITY,Float.NEGATIVE_INFINITY,-0f,0f,1e-6f,-1e-6f,1f};
        for(int i=0;i<100000;i++){
            int n=1+input.nextInt(32),state=input.nextInt(),mask=i%5==0?0:i%5==1?-1:input.nextInt();
            float[] q=new float[n];
            for(int j=0;j<n;j++)q[j]=i%3==0?special[input.nextInt(special.length)]:i%3==1?Float.intBitsToFloat(input.nextInt()):input.nextInt(4)*1e-6f;
            QTable.Entry entry=new QTable(n).get(state,(s,out)->System.arraycopy(q,0,out,0,n));
            assertEquals(QTable.argmax(entry,mask,a),QTable.argmax(q,mask,b));
            assertEquals(a.nextLong(),b.nextLong());
        }
    }
}
