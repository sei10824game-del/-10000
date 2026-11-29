package com.rlclones.ai.observe;

import java.util.ArrayDeque;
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

    static final int FOUGHT=1,HUNTED=2,ATE=4,PICKED=8,LOGS_BROKEN=16,ORES_BROKEN=32,CRAFTED=64;
    /** Event-only observations; no observer-specific context or reward is stored here. */
    record Facts(Event latestAttack,Kind firstSpecial,int flags) {
        static Facts of(List<Event> events) {
            Event attack=null;
            Kind special=null;
            int bits=0;
            for(Event event:events){
                switch(event.kind()){
                    case ATTACK -> {
                        attack=event;
                        bits|=(event.flags()&FLAG_HOSTILE)!=0?FOUGHT:HUNTED;
                    }
                    case DEALT -> bits|=(event.flags()&FLAG_HOSTILE)!=0?FOUGHT:HUNTED;
                    case KILL_HOSTILE -> bits|=FOUGHT;
                    case KILL_ANIMAL -> bits|=HUNTED;
                    case EAT -> bits|=ATE;
                    case PICKUP -> bits|=PICKED;
                    case BREAK_LOG -> bits|=LOGS_BROKEN;
                    case BREAK_ORE -> bits|=ORES_BROKEN;
                    case CRAFT -> bits|=CRAFTED;
                    case PILLAR,SHOOT -> {if(special==null)special=event.kind();}
                    default -> {}
                }
            }
            return new Facts(attack,special,bits);
        }
        boolean has(int bit){return (flags&bit)!=0;}
    }
    private static final long KEEP_TICKS = 200;
    // Immutable event contents, lazy pure summaries shared across observers. Server-thread only.
    static final class Range {
        final long from, to;
        final List<Event> events;
        private boolean combatReady, strategyReady;
        private float combat, strategy;
        private Facts facts;
        Facts facts(){if(facts==null)facts=Facts.of(events);return facts;}
        Range(long from,long to,List<Event> events) {
            this.from=from; this.to=to; this.events=events;
        }
        float combatReward() {
            if (!combatReady) {combat=AgentWatcher.combatReward(events);combatReady=true;}
            return combat;
        }
        float strategyReward() {
            if (!strategyReady) {strategy=AgentWatcher.strategyReward(events);strategyReady=true;}
            return strategy;
        }
    }
    private static final Range EMPTY = new Range(0,0,List.of());
    private static final class AgentLog {
        final ArrayDeque<Event> events = new ArrayDeque<>();
        final Range[] ranges = new Range[4];
        int next;
        void invalidate() { java.util.Arrays.fill(ranges, null); next = 0; }
    }
    private static final Map<UUID, AgentLog> LOGS = new HashMap<>();

    private AgentEvents() {
    }

    public static void record(UUID agent, long tick, Kind kind, float amount, int targetId, int flags) {
        AgentLog entry = LOGS.computeIfAbsent(agent, k -> new AgentLog());
        entry.invalidate();
        ArrayDeque<Event> log = entry.events;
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
        List<Event> out = new ArrayList<>();
        for (Event e : entry.events) {
            if (e.tick() > from && e.tick() <= to) {
                out.add(e);
            }
        }
        return out;
    }

    /** Immutable shared snapshot; recording or pruning invalidates every cached range for this agent. */
    public static List<Event> sharedBetween(UUID agent, long from, long to) {
        return sharedRange(agent,from,to).events;
    }

    static Range sharedRange(UUID agent,long from,long to) {
        AgentLog entry = LOGS.get(agent);
        if (entry == null || entry.events.isEmpty()) return EMPTY;
        for (Range range : entry.ranges) {
            if (range != null && range.from == from && range.to == to) return range;
        }
        List<Event> snapshot = List.copyOf(between(agent, from, to));
        Range range = new Range(from,to,snapshot);
        entry.ranges[entry.next] = range;
        entry.next = (entry.next + 1) % entry.ranges.length;
        return range;
    }

    public static void prune(long now) {
        Iterator<Map.Entry<UUID, AgentLog>> it = LOGS.entrySet().iterator();
        while (it.hasNext()) {
            AgentLog entry = it.next().getValue();
            ArrayDeque<Event> log = entry.events;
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
