package com.rlclones.ai.util;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.*;
import net.minecraft.world.level.pathfinder.Node;
import java.lang.ref.WeakReference;
import java.util.*;

/** Conservative section-level guard for the existing approximate shared-path optimization.
 * Not a proof that a reused suffix is the same as a fresh vanilla path search.
 * Never loads chunks; unavailable or untracked terrain falls back to ordinary pathfinding.
 */
public final class PathTerrainStamp {
    private record Section(int x,int y,int z) {}
    private record Cell(Section section,WeakReference<PalettedContainer<?>> palette,long version) {}
    private final WeakReference<ServerLevel> world;
    private final long generation;
    private final List<Cell> cells;
    private PathTerrainStamp(ServerLevel level,List<Cell> cells) {
        world=new WeakReference<>(level); generation=TerrainSections.generation();this.cells=cells;
    }
    private static PalettedContainer<?> palette(ServerLevel level,Section s) {
        var chunk=level.getChunk(s.x(),s.z(),ChunkStatus.FULL,false);
        if(!(chunk instanceof LevelChunk))return null;
        return chunk.getSection(chunk.getSectionIndex(s.y()<<4)).getStates();
    }
    public static PathTerrainStamp capture(ServerLevel level,List<Node> nodes) {
        if(nodes.isEmpty()||nodes.size()>256)return null;
        Set<Section> sections=new LinkedHashSet<>();
        for(Node n:nodes) {
            int loY=Math.max(level.getMinBuildHeight(),n.y-2),hiY=Math.min(level.getMaxBuildHeight()-1,n.y+3);
            if(loY>hiY)return null;
            for(int x=(n.x-2)>>4;x<=(n.x+2)>>4;x++)
                for(int z=(n.z-2)>>4;z<=(n.z+2)>>4;z++)
                    for(int y=loY>>4;y<=hiY>>4;y++) {
                        sections.add(new Section(x,y,z));
                        if(sections.size()>64)return null;
                    }
        }
        List<Cell> cells=new ArrayList<>(sections.size());
        for(Section section:sections) {
            var p=palette(level,section);
            if(!(p instanceof TerrainVersion tracked))return null;
            cells.add(new Cell(section,new WeakReference<>(p),tracked.rlclones$terrainVersion()));
        }
        return new PathTerrainStamp(level,cells);
    }
    public boolean valid(ServerLevel level) {
        if(world.get()!=level||generation!=TerrainSections.generation())return false;
        for(Cell c:cells) {
            var p=palette(level,c.section());
            if(p==null||p!=c.palette().get()||!(p instanceof TerrainVersion tracked)
                    ||tracked.rlclones$terrainVersion()!=c.version())return false;
        }
        return true;
    }
}
