package com.rlclones.ai.brain;

import org.junit.jupiter.api.Test;
import java.lang.reflect.Field;
import java.util.Random;
import static org.junit.jupiter.api.Assertions.*;

class LazyReplayStorageTest {
    private static Object[] storage(ReplayBuffer buffer) throws Exception {
        Field field=ReplayBuffer.class.getDeclaredField("items");
        field.setAccessible(true);
        return (Object[])field.get(buffer);
    }
    private static void add(ReplayBuffer b,int s) {
        b.add("minecraft:zombie",s,1,1f,s+1,false,.9f,3,1f);
    }
    @Test void emptyAndSparseBuffersAllocateOnlyWhatTheyNeed() throws Exception {
        ReplayBuffer a=new ReplayBuffer(4096), b=new ReplayBuffer(4096);
        assertSame(storage(a),storage(b));
        assertEquals(0,storage(a).length);
        for(int i=0;i<400;i++) {
            add(a,i);
            assertTrue(storage(a).length >= a.size());
            assertTrue(storage(a).length <= 512);
        }
        assertEquals(0,storage(b).length);
        assertEquals(400,a.size());
    }
    @Test void growthRetainsObjectsAndWrapUsesOriginalSlots() throws Exception {
        ReplayBuffer b=new ReplayBuffer(33);
        add(b,0);
        var first=b.sample(new Random(1));
        for(int i=1;i<33;i++)add(b,i);
        assertEquals(33,storage(b).length);
        assertSame(first,storage(b)[0]);
        add(b,33);
        assertSame(first,storage(b)[0]);
        assertEquals(33,first.s);
        assertEquals(33,b.size());
        ReplayBuffer restored=new ReplayBuffer(33);
        restored.readFrom(b.toBytes());
        assertArrayEquals(b.toBytes(),restored.toBytes());
    }
}
