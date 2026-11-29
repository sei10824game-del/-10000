package com.rlclones.ai.observe;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class EventAbsenceTest {
    @Test void matchesReferenceAcrossEvictionPruningAndClockChanges() {
        Random random=new Random(10824);
        UUID[] ids={new UUID(1,1),new UUID(2,2),new UUID(3,3)};
        Map<UUID,ArrayDeque<AgentEvents.Event>> ref=new HashMap<>();
        AgentEvents.clear();
        try {
            long tick=1000;
            for(int i=0;i<100000;i++){
                tick+=i%97==0?-20:random.nextInt(4);
                UUID id=ids[random.nextInt(ids.length)];
                if(i%19==0){
                    AgentEvents.prune(tick);
                    for(var q:ref.values())while(!q.isEmpty()&&tick-q.peekFirst().tick()>200)q.removeFirst();
                }else if(i%997==0){AgentEvents.clear();ref.clear();}
                else{
                    var kind=AgentEvents.Kind.values()[random.nextInt(AgentEvents.Kind.values().length)];
                    var e=new AgentEvents.Event(tick,kind,random.nextFloat(),i,0);
                    AgentEvents.record(id,e.tick(),e.kind(),e.amount(),e.targetId(),e.flags());
                    var q=ref.computeIfAbsent(id,k->new ArrayDeque<>());
                    q.addLast(e);
                    while(!q.isEmpty()&&(tick-q.peekFirst().tick()>200||q.size()>256))q.removeFirst();
                }
                for(UUID who:ids){
                    var q=ref.getOrDefault(who,new ArrayDeque<>());
                    assertEquals(q.stream().anyMatch(e->e.kind()==AgentEvents.Kind.ATTACK),AgentEvents.hasAttack(who));
                    assertEquals(q.stream().anyMatch(e->e.kind()==AgentEvents.Kind.WORK_SUCCESS),AgentEvents.hasWorkSuccess(who));
                    long from=tick-20,to=tick;
                    var expected=q.stream().filter(e->e.tick()>from&&e.tick()<=to).toList();
                    assertEquals(expected,AgentEvents.sharedBetween(who,from,to));
                }
            }
        } finally {AgentEvents.clear();}
    }
    @Test void sharedRangeBoundsPreserveInclusiveEndAndOutOfOrderEvents() {
        UUID id = new UUID(8, 9);
        AgentEvents.clear();
        try {
            var kind = AgentEvents.Kind.ATTACK;
            AgentEvents.record(id, 10, kind, 1, 1, 0);
            AgentEvents.record(id, 20, kind, 1, 2, 0);
            assertTrue(AgentEvents.sharedBetween(id, 20, 30).isEmpty());
            assertTrue(AgentEvents.sharedBetween(id, 0, 9).isEmpty());
            assertTrue(AgentEvents.sharedBetween(id, 10, 10).isEmpty());
            assertTrue(AgentEvents.sharedBetween(id, 20, 10).isEmpty());
            assertEquals(List.of(new AgentEvents.Event(10, kind, 1, 1, 0)),
                    AgentEvents.sharedBetween(id, 0, 10));
            var snapshot = AgentEvents.sharedBetween(id, 10, 20);
            assertEquals(List.of(new AgentEvents.Event(20, kind, 1, 2, 0)), snapshot);
            assertThrows(UnsupportedOperationException.class, snapshot::clear);
            AgentEvents.record(id, 5, kind, 1, 3, 0);
            assertEquals(List.of(new AgentEvents.Event(5, kind, 1, 3, 0)),
                    AgentEvents.sharedBetween(id, 0, 9));
            assertEquals(List.of(new AgentEvents.Event(20, kind, 1, 2, 0)),
                    AgentEvents.sharedBetween(id, 15, 25));
            AgentEvents.record(id, 25, kind, 1, 4, 0);
            assertEquals(2, AgentEvents.sharedBetween(id, 15, 25).size());
            assertEquals(1, snapshot.size());
            AgentEvents.prune(226);
            assertTrue(AgentEvents.sharedBetween(id, 0, 100).isEmpty());
        } finally { AgentEvents.clear(); }
    }
    @Test void capacityEvictionRemovesLastKind(){
        UUID id=new UUID(4,5);
        AgentEvents.clear();
        try {
            AgentEvents.record(id,0,AgentEvents.Kind.ATTACK,1,0,0);
            AgentEvents.record(id,0,AgentEvents.Kind.WORK_SUCCESS,1,0,0);
            for(int i=0;i<256;i++)AgentEvents.record(id,0,AgentEvents.Kind.PICKUP,1,0,0);
            assertFalse(AgentEvents.hasAttack(id));
            assertFalse(AgentEvents.hasWorkSuccess(id));
            AgentEvents.record(id,1,AgentEvents.Kind.ATTACK,1,0,0);
            assertTrue(AgentEvents.hasAttack(id));
            AgentEvents.prune(202);
            assertFalse(AgentEvents.hasAttack(id));
        }finally{AgentEvents.clear();}
    }
}
