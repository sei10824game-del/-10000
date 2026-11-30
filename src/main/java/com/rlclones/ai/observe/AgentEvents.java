package com.rlclones.ai.observe;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Short-term log of what every agent (real player or clone - they are treated identically) did.
 * Observers only read the parts of it that happened while the agent was inside their field of view.
 */
public final class AgentEvents {
    public enum Kind {
        ATTACK, DEALT, HURT, KILL_HOSTILE, KILL_ANIMAL, DEATH, PICKUP, BREAK_LOG, BREAK_ORE, BREAK_OTHER, PILLAR, EAT, BLOCKED, SHOOT, CRAFT, WORK_SUCCESS
    }

    public static final int FLAG_CRIT = 1;
    public static final int FLAG_SPRINT = 2;
    public static final int FLAG_HOSTILE = 4;

    public record Event(long tick, Kind kind, float amount, int targetId, int flags) {
    }

    private static final long KEEP_TICKS = 200;
    private record Range(long from, long to, List<Event> events) {}
    private static final class AgentLog {
        final EventRing events = new EventRing();
        final Range[] ranges = new Range[4];
        int next;
        void invalidate() { java.util.Arrays.fill(ranges, null); next = 0; }
    }
    /** A small growable ring keeps insertion order; nonmonotonic ticks use the original scan. */
    private static final class EventRing {
        private Event[] data=new Event[8];
        private int head,size;
        private boolean ordered=true;
        int size(){return size;}
        boolean isEmpty(){return size==0;}
        Event get(int i){return data[(head+i)&(data.length-1)];}
        Event peekFirst(){return get(0);}
        void addLast(Event e){
            if(size>0&&e.tick()<get(size-1).tick())ordered=false;
            if(size==data.length){
                Event[] next=new Event[data.length*2];
                for(int i=0;i<size;i++)next[i]=get(i);
                data=next;head=0;
            }
            data[(head+size)&(data.length-1)]=e;size++;
        }
        void pollFirst(){
            data[head]=null;head=(head+1)&(data.length-1);
            if(--size==0){head=0;ordered=true;}
        }
        private int upper(long tick){
            int lo=0,hi=size;
            while(lo<hi){
                int mid=(lo+hi)>>>1;
                if(get(mid).tick()<=tick)lo=mid+1;else hi=mid;
            }
            return lo;
        }
        List<Event> between(long from,long to){
            if(ordered){
                int start=upper(from),end=upper(to);
                List<Event> out=new ArrayList<>(Math.max(0,end-start));
                for(int i=start;i<end;i++)out.add(get(i));
                return out;
            }
            List<Event> out=new ArrayList<>();
            for(int i=0;i<size;i++){
                Event e=get(i);
                if(e.tick()>from&&e.tick()<=to)out.add(e);
            }
            return out;
        }
    }
    private static final Map<UUID, AgentLog> LOGS = new HashMap<>();

    private AgentEvents() {
    }

    public static void record(UUID agent, long tick, Kind kind, float amount, int targetId, int flags) {
        AgentLog entry = LOGS.computeIfAbsent(agent, k -> new AgentLog());
        entry.invalidate();
        EventRing log = entry.events;
        log.addLast(new Event(tick, kind, amount, targetId, flags));
        while (!log.isEmpty() && (tick - log.peekFirst().tick() > KEEP_TICKS || log.size() > 256)) {
            log.pollFirst();
        }
    }

    /** Events with {@code from < tick <= to}. */
    public static List<Event> between(UUID agent, long from, long to) {
        AgentLog entry = LOGS.get(agent);
        if (entry == null || entry.events.isEmpty()) {
            return List.of();
        }
        return entry.events.between(from,to);
    }

    /** Immutable shared snapshot; recording or pruning invalidates every cached range for this agent. */
    public static List<Event> sharedBetween(UUID agent, long from, long to) {
        AgentLog entry = LOGS.get(agent);
        if (entry == null || entry.events.isEmpty()) return List.of();
        for (Range range : entry.ranges) {
            if (range != null && range.from == from && range.to == to) return range.events;
        }
        List<Event> snapshot = List.copyOf(between(agent, from, to));
        entry.ranges[entry.next] = new Range(from, to, snapshot);
        entry.next = (entry.next + 1) % entry.ranges.length;
        return snapshot;
    }

    public static void prune(long now) {
        Iterator<Map.Entry<UUID, AgentLog>> it = LOGS.entrySet().iterator();
        while (it.hasNext()) {
            AgentLog entry = it.next().getValue();
            EventRing log = entry.events;
            boolean changed = false;
            while (!log.isEmpty() && now - log.peekFirst().tick() > KEEP_TICKS) {
                log.pollFirst();
                changed = true;
            }
            if (changed) entry.invalidate();
            if (log.isEmpty()) {
                it.remove();
            }
        }
    }

    public static void clear() {
        LOGS.clear();
    }
}
