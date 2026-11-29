package com.rlclones.ai.brain;

import java.util.*;
import java.security.MessageDigest;
import java.nio.ByteBuffer;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Fixed-input digest from the eager-array implementation at acc2a10.
 * Covers sampling, ring wrap, serialization, restoration and merging.
 * Does not assert whole-world behavioral equivalence. */
class ReplayBufferParityTest {
    private static void put(MessageDigest d,int n){d.update(ByteBuffer.allocate(4).putInt(n).array());}
    private static void sample(MessageDigest d,ReplayBuffer.Transition t){
        if(t==null){put(d,-1);return;}
        put(d,t.table.hashCode());put(d,t.s);put(d,t.a);put(d,Float.floatToRawIntBits(t.r));
        put(d,t.s2);put(d,t.terminal?1:0);put(d,Float.floatToRawIntBits(t.gamma));put(d,t.nextMask);
        put(d,Float.floatToRawIntBits(t.weight));
    }
    private static void add(ReplayBuffer b,Random r){
        b.add("enemy"+r.nextInt(4),r.nextInt(),r.nextInt(16),r.nextFloat(),r.nextInt(),
                r.nextBoolean(),r.nextFloat(),r.nextInt(),r.nextFloat()+0.1f);
    }
    @Test void fixedReplayBufferDigestPreservesSamplingAndSavedBytes() throws Exception {
        var d=MessageDigest.getInstance("SHA-256");long samples=0,checks=0;
        for(int cap:new int[]{1,3,16,17,31,32,33,100,4096}){
            var b=new ReplayBuffer(cap);var r=new Random(10824);var sr=new Random(9823);
            for(int i=0;i<Math.max(10000,cap*3);i++){
                add(b,r);
                for(int j=0;j<4;j++){sample(d,b.sample(sr));samples++;}
                if(i%251==0){
                    byte[] bytes=b.toBytes();d.update(bytes);
                    var copy=new ReplayBuffer(cap);copy.readFrom(bytes);
                    assertArrayEquals(bytes,copy.toBytes());
                    var other=new ReplayBuffer(Math.max(1,cap/2));other.addAll(copy);
                    d.update(other.toBytes());checks++;
                }
            }
        }
        assertEquals(369152L,samples);
        assertEquals(369L,checks);
        assertEquals("03faae468b97c2ff9b5d0880cf69f02c634d580ab6b82890051095116760939e",HexFormat.of().formatHex(d.digest()));
    }
}
