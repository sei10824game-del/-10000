package com.rlclones.ai.util;

import java.util.List;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import net.minecraft.world.level.pathfinder.Node;

/** Exact first-match search over an existing immutable-coordinate route.
 * No new routes, terrain assumptions, scheduling changes or world access.
 * The last node is deliberately excluded, just as in Motor's previous scan. */
public final class PathNodeIndex {
    private static final int MIN_INDEXED_NODES=64;
    private static final int MIN_QUERIES=3;
    private final List<Node> nodes;
    private int queries;
    private Long2ObjectOpenHashMap<IntArrayList> columns;

    public PathNodeIndex(List<Node> nodes){this.nodes=nodes;}

    private static long key(int x,int z){return ((long)x<<32)|(z&0xffffffffL);}
    private static boolean matches(Node n,double x,double y,double z) {
        return Math.abs(n.x+0.5-x)<1.0 && Math.abs(n.z+0.5-z)<1.0 && Math.abs(n.y-y)<=1.0;
    }
    private int linear(double x,double y,double z) {
        for(int i=0;i<nodes.size()-1;i++)if(matches(nodes.get(i),x,y,z))return i;
        return -1;
    }
    public int firstMatch(double x,double y,double z) {
        // Preserve original floating-point behavior, including unusual coordinates.
        if(!Double.isFinite(x)||!Double.isFinite(y)||!Double.isFinite(z)
                ||Math.abs(x)>Integer.MAX_VALUE-4.0||Math.abs(z)>Integer.MAX_VALUE-4.0)
            return linear(x,y,z);
        if(columns==null) {
            if(nodes.size()<MIN_INDEXED_NODES||++queries<MIN_QUERIES)return linear(x,y,z);
            columns=new Long2ObjectOpenHashMap<>();
            for(int i=0;i<nodes.size()-1;i++){
                Node n=nodes.get(i);
                columns.computeIfAbsent(key(n.x,n.z),k->new IntArrayList()).add(i);
            }
        }
        // Every eligible node lies in one of the nine columns around floor(pos-.5).
        int cx=(int)Math.floor(x-.5),cz=(int)Math.floor(z-.5);
        int best=nodes.size()-1;
        for(int dx=-1;dx<=1;dx++)for(int dz=-1;dz<=1;dz++){
            var list=columns.get(key(cx+dx,cz+dz));
            if(list==null)continue;
            for(int j=0;j<list.size();j++){
                int i=list.getInt(j);
                if(i>=best)break;
                if(matches(nodes.get(i),x,y,z)){best=i;break;}
            }
        }
        return best==nodes.size()-1?-1:best;
    }
}
