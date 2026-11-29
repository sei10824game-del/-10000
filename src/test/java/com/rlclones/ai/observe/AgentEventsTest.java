package com.rlclones.ai.observe;

import org.junit.jupiter.api.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class AgentEventsTest {
    @BeforeEach void clear() { AgentEvents.clear(); }
    private void record(UUID id, long tick) { AgentEvents.record(id, tick, AgentEvents.Kind.ATTACK, 1, 9, 0); }
    @Test void sharesExactReadOnlySnapshots() {
        UUID id = UUID.randomUUID();
        for (int i = 0; i < 40; i++) record(id, i);
        for (long from : new long[]{-1, 0, 10, 20}) {
            var expected = AgentEvents.between(id, from, 30);
            var snapshot = AgentEvents.sharedBetween(id, from, 30);
            assertEquals(expected, snapshot);
            assertSame(snapshot, AgentEvents.sharedBetween(id, from, 30));
            assertThrows(UnsupportedOperationException.class, () -> snapshot.add(new AgentEvents.Event(1, AgentEvents.Kind.EAT, 1, 0, 0)));
        }
    }
    @Test void seesNewEventsRecordedInTheSameTick() {
        UUID id = UUID.randomUUID(); record(id, 10);
        var first = AgentEvents.sharedBetween(id, 9, 10);
        record(id, 10);
        var second = AgentEvents.sharedBetween(id, 9, 10);
        assertEquals(1, first.size()); assertEquals(2, second.size());
        assertEquals(AgentEvents.between(id, 9, 10), second);
    }
    @Test void pruningAndOverflowNeverLeaveStaleEvents() {
        UUID id = UUID.randomUUID(); record(id, 0); record(id, 1);
        var old = AgentEvents.sharedBetween(id, -1, 1);
        AgentEvents.prune(201);
        assertEquals(1, AgentEvents.sharedBetween(id, -1, 1).size());
        assertEquals(2, old.size());
        for (int i = 0; i < 300; i++) record(id, 201);
        assertEquals(256, AgentEvents.sharedBetween(id, -1, 201).size());
        AgentEvents.prune(402);
        assertTrue(AgentEvents.sharedBetween(id, -1, 500).isEmpty());
    }
    @Test void rangeEvictionAndClearPreserveResults() {
        UUID id = UUID.randomUUID(); for (int i = 0; i < 100; i++) record(id, i);
        for (int i = 0; i < 30; i++) assertEquals(AgentEvents.between(id, i, 70), AgentEvents.sharedBetween(id, i, 70));
        AgentEvents.clear(); assertTrue(AgentEvents.sharedBetween(id, 0, 100).isEmpty());
        record(id, 90); assertEquals(1, AgentEvents.sharedBetween(id, 0, 100).size());
    }

    @Test void sharedRewardSummariesPreserveExactFloatOrderAndSameTickInvalidation() {
        UUID id=UUID.randomUUID();
        Random random=new Random(10824);
        var kinds=AgentEvents.Kind.values();
        for(int i=0;i<500;i++) {
            long tick=i/3;
            AgentEvents.record(id,tick,kinds[random.nextInt(kinds.length)],random.nextFloat()*50,9,random.nextInt(8));
            var expected=AgentEvents.between(id,tick-40,tick);
            var range=AgentEvents.sharedRange(id,tick-40,tick);
            assertEquals(expected,range.events);
            assertSame(range,AgentEvents.sharedRange(id,tick-40,tick));
            assertEquals(Float.floatToRawIntBits(AgentWatcher.combatReward(expected)),Float.floatToRawIntBits(range.combatReward()));
            assertEquals(Float.floatToRawIntBits(AgentWatcher.strategyReward(expected)),Float.floatToRawIntBits(range.strategyReward()));
            AgentEvents.record(id,tick,AgentEvents.Kind.HURT,3,9,0);
            var next=AgentEvents.sharedRange(id,tick-40,tick);
            assertNotSame(range,next);
            assertEquals(Float.floatToRawIntBits(AgentWatcher.combatReward(next.events)),Float.floatToRawIntBits(next.combatReward()));
            assertEquals(Float.floatToRawIntBits(AgentWatcher.strategyReward(next.events)),Float.floatToRawIntBits(next.strategyReward()));
        }
    }

    @Test void sharedFactsMatchIndependentScansAndInvalidateOnRecord(){
        UUID id=UUID.randomUUID();
        Random random=new Random(10824);
        var kinds=AgentEvents.Kind.values();
        for(int i=0;i<2000;i++){
            long tick=i/4;
            AgentEvents.record(id,tick,kinds[random.nextInt(kinds.length)],random.nextFloat(),9,random.nextInt(8));
            var range=AgentEvents.sharedRange(id,tick-random.nextInt(100)-1,tick);
            var facts=range.facts();
            assertSame(facts,range.facts());
            var events=range.events;
            AgentEvents.Event attack=null;
            AgentEvents.Kind special=null;
            for(int j=events.size()-1;j>=0;j--)if(events.get(j).kind()==AgentEvents.Kind.ATTACK){attack=events.get(j);break;}
            for(var event:events)if(event.kind()==AgentEvents.Kind.PILLAR||event.kind()==AgentEvents.Kind.SHOOT){special=event.kind();break;}
            assertEquals(attack,facts.latestAttack());
            assertEquals(special,facts.firstSpecial());
            assertEquals(events.stream().anyMatch(x->x.kind()==AgentEvents.Kind.KILL_HOSTILE||
                ((x.kind()==AgentEvents.Kind.ATTACK||x.kind()==AgentEvents.Kind.DEALT)&&(x.flags()&AgentEvents.FLAG_HOSTILE)!=0)),facts.has(AgentEvents.FOUGHT));
            assertEquals(events.stream().anyMatch(x->x.kind()==AgentEvents.Kind.KILL_ANIMAL||
                ((x.kind()==AgentEvents.Kind.ATTACK||x.kind()==AgentEvents.Kind.DEALT)&&(x.flags()&AgentEvents.FLAG_HOSTILE)==0)),facts.has(AgentEvents.HUNTED));
            int[] bits={AgentEvents.ATE,AgentEvents.PICKED,AgentEvents.LOGS_BROKEN,AgentEvents.ORES_BROKEN,AgentEvents.CRAFTED};
            var ks=new AgentEvents.Kind[]{AgentEvents.Kind.EAT,AgentEvents.Kind.PICKUP,AgentEvents.Kind.BREAK_LOG,AgentEvents.Kind.BREAK_ORE,AgentEvents.Kind.CRAFT};
            for(int j=0;j<bits.length;j++){var kind=ks[j];assertEquals(events.stream().anyMatch(x->x.kind()==kind),facts.has(bits[j]));}
            AgentEvents.record(id,tick,AgentEvents.Kind.ATTACK,1,9,AgentEvents.FLAG_CRIT);
            var next=AgentEvents.sharedRange(id,range.from,range.to);
            assertNotSame(range,next);
            assertEquals(AgentEvents.FLAG_CRIT,next.facts().latestAttack().flags());
        }
    }
}
