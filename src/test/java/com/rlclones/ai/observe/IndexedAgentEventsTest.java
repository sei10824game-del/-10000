package com.rlclones.ai.observe;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class IndexedAgentEventsTest {
    @Test void originalOrderingRetentionAndSnapshots(){
        AgentEvents.clear();
        try{
            Random r=new Random(20261130);
            UUID id=new UUID(7,19);
            ArrayDeque<AgentEvents.Event> reference=new ArrayDeque<>();
            long tick=0;
            for(int i=0;i<20000;i++){
                tick+=r.nextInt(3);
                // Exercise ordinary monotonic logs, repeated ticks, and clock rewinds.
                long at=(i%6000>=3000&&r.nextInt(10)==0)?tick-r.nextInt(100):tick;
                var e=new AgentEvents.Event(at,AgentEvents.Kind.values()[i%AgentEvents.Kind.values().length],r.nextFloat(),i,i%8);
                AgentEvents.record(id,e.tick(),e.kind(),e.amount(),e.targetId(),e.flags());
                reference.addLast(e);
                while(!reference.isEmpty()&&(at-reference.peekFirst().tick()>200||reference.size()>256))reference.pollFirst();
                long from=tick-r.nextInt(400),to=tick-r.nextInt(50);
                var expected=reference.stream().filter(x->x.tick()>from&&x.tick()<=to).toList();
                var snapshot=AgentEvents.sharedBetween(id,from,to);
                assertEquals(expected,snapshot);
                assertSame(snapshot,AgentEvents.sharedBetween(id,from,to));
                var direct=AgentEvents.between(id,from,to);assertEquals(expected,direct);
                direct.clear();assertEquals(expected,snapshot);
                if(!snapshot.isEmpty())assertThrows(UnsupportedOperationException.class,()->snapshot.clear());
                if(i%37==0){
                    long now=tick+220;
                    AgentEvents.prune(now);
                    while(!reference.isEmpty()&&now-reference.peekFirst().tick()>200)reference.pollFirst();
                    assertEquals(List.copyOf(reference),AgentEvents.between(id,Long.MIN_VALUE,Long.MAX_VALUE));
                    assertEquals(expected,snapshot);
                }
            }
            // Same-tick entries beyond the ring's logical maximum, and inclusive upper bound.
            AgentEvents.clear();reference.clear();
            for(int i=0;i<600;i++){
                var e=new AgentEvents.Event(100,AgentEvents.Kind.ATTACK,1,i,0);
                AgentEvents.record(id,100,e.kind(),1,i,0);
                reference.addLast(e);if(reference.size()>256)reference.pollFirst();
            }
            assertEquals(List.copyOf(reference),AgentEvents.between(id,99,100));
            assertTrue(AgentEvents.between(id,100,100).isEmpty());
            assertTrue(AgentEvents.between(id,101,99).isEmpty());
            var old=AgentEvents.sharedBetween(id,99,100);
            AgentEvents.record(id,100,AgentEvents.Kind.HURT,2,999,0);
            assertNotEquals(old,AgentEvents.sharedBetween(id,99,100));
            assertEquals(344,old.get(0).targetId());
        }finally{AgentEvents.clear();}
    }
}
