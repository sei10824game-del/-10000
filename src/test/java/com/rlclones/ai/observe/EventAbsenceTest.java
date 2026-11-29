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
    @Test void strategyFactsShareExactRewardAndInvalidateWithHistory() {
        UUID id = new UUID(10, 11);
        AgentEvents.clear();
        try {
            AgentEvents.record(id, 10, AgentEvents.Kind.HURT, 2f, 0, 0);
            AgentEvents.record(id, 11, AgentEvents.Kind.DEALT, 3f, 0, AgentEvents.FLAG_HOSTILE);
            AgentEvents.record(id, 12, AgentEvents.Kind.ATTACK, 0f, 0, 0);
            AgentEvents.record(id, 13, AgentEvents.Kind.PICKUP, 9f, 0, 0);
            AgentEvents.record(id, 14, AgentEvents.Kind.BREAK_LOG, 1f, 0, 0);
            AgentEvents.record(id, 15, AgentEvents.Kind.BREAK_ORE, 1f, 0, 0);
            AgentEvents.record(id, 16, AgentEvents.Kind.CRAFT, 0.3f, 0, 0);
            AgentEvents.record(id, 17, AgentEvents.Kind.EAT, 1f, 0, 0);
            AgentEvents.record(id, 18, AgentEvents.Kind.KILL_HOSTILE, 1f, 0, 0);
            AgentEvents.record(id, 19, AgentEvents.Kind.KILL_ANIMAL, 1f, 0, 0);
            AgentEvents.record(id, 20, AgentEvents.Kind.DEATH, 1f, 0, 0);
            float expected = 0;
            expected -= 2f;
            expected += 3f * 0.2f;
            expected += 5f * 0.2f;
            expected += 0.5f;
            expected += 0.8f;
            expected += 0.3f;
            expected += 6f;
            expected += 2f;
            expected -= 30f;
            var evidence = AgentEvents.sharedStrategy(id, 0, 20);
            assertEquals(Float.floatToIntBits(expected), Float.floatToIntBits(evidence.reward()));
            assertTrue(evidence.fought() && evidence.hunted() && evidence.ate()
                    && evidence.picked() && evidence.logs() && evidence.ores() && evidence.crafted());
            assertSame(evidence, AgentEvents.sharedStrategy(id, 0, 20));
            var empty = AgentEvents.sharedStrategy(id, 20, 30);
            assertEquals(0f, empty.reward());
            assertFalse(empty.fought() || empty.hunted() || empty.ate());
            AgentEvents.record(id, 9, AgentEvents.Kind.HURT, 1f, 0, 0);
            assertEquals(Float.floatToIntBits(expected - 1f),
                    Float.floatToIntBits(AgentEvents.sharedStrategy(id, 0, 20).reward()));
            assertEquals(Float.floatToIntBits(expected), Float.floatToIntBits(evidence.reward()));
            AgentEvents.prune(221);
            assertEquals(0f, AgentEvents.sharedStrategy(id, 0, 20).reward());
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
