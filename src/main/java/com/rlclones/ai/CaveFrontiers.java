package com.rlclones.ai;

import com.rlclones.clone.CloneManager;
import com.rlclones.clone.ClonePlayer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import java.util.*;

/** Temporary, dimension-local coordination only. No ore knowledge or visibility is fabricated. */
public final class CaveFrontiers {
    private static final int LIMIT = 512;
    private static final long LEASE = 200, MEMORY = 1200;
    private record Report(UUID owner, String team, Vec3 pos, long at, boolean visited) {}
    private static final Map<ServerLevel, List<Report>> BOARDS = new WeakHashMap<>();
    private CaveFrontiers() {}
    private static boolean expired(Report r,long now) {
        return now < r.at() || now-r.at() >= (r.visited()?MEMORY:LEASE);
    }
    public static List<Vec3> recent(ClonePlayer self,long now) {
        if(CloneManager.battleRoyaleOn()) return List.of();
        var board=BOARDS.get(self.serverLevel());
        if(board==null)return List.of();
        board.removeIf(r->expired(r,now));
        List<Vec3> out=new ArrayList<>();
        for(var r:board)if(!r.owner().equals(self.getUUID())&&r.team().equals(self.cloneTeam())
                &&r.pos().distanceToSqr(self.position())<=64*64)out.add(r.pos());
        return out;
    }
    public static void reserve(ClonePlayer self,Vec3 pos,long now) {
        release(self);
        add(self,pos,now,false);
    }
    public static void visited(ClonePlayer self,Vec3 pos,long now) {
        release(self);
        if(self.position().distanceToSqr(pos)<=6.25)add(self,pos,now,true);
    }
    private static void add(ClonePlayer self,Vec3 pos,long now,boolean visited) {
        if(CloneManager.battleRoyaleOn())return;
        var board=BOARDS.computeIfAbsent(self.serverLevel(),k->new ArrayList<>());
        board.removeIf(r->expired(r,now));
        if(board.size()>=LIMIT)board.remove(0);
        board.add(new Report(self.getUUID(),self.cloneTeam(),pos,now,visited));
    }
    public static void release(ClonePlayer self) {
        var board=BOARDS.get(self.serverLevel());
        if(board!=null)board.removeIf(r->!r.visited()&&r.owner().equals(self.getUUID()));
    }
}
