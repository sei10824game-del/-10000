package com.rlclones.ai.util;
import java.util.*;
import net.minecraft.world.level.pathfinder.Node;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PathNodeIndexTest {
    private static int reference(List<Node> nodes,double x,double y,double z){
        for(int i=0;i<nodes.size()-1;i++){
            Node n=nodes.get(i);
            if(Math.abs(n.x+.5-x)<1&&Math.abs(n.z+.5-z)<1&&Math.abs(n.y-y)<=1)return i;
        }
        return -1;
    }
    @Test void exactFirstIndexAcrossLinearAndIndexedPaths(){
        Random r=new Random(10824);
        for(int count:new int[]{0,1,2,63,64,65,128,512}){
            List<Node> nodes=new ArrayList<>();
            for(int i=0;i<count;i++)nodes.add(new Node(r.nextInt(40)-20,r.nextInt(10)-5,r.nextInt(40)-20));
            PathNodeIndex index=new PathNodeIndex(nodes);
            for(int q=0;q<10000;q++){
                double x=r.nextInt(42)-21+r.nextInt(4)*.5,y=r.nextInt(12)-6+r.nextInt(3)*.5,z=r.nextInt(42)-21+r.nextInt(4)*.5;
                if(!nodes.isEmpty()&&q%4==0){Node n=nodes.get(r.nextInt(nodes.size()));x=n.x+.5;y=n.y;z=n.z+.5;}
                assertEquals(reference(nodes,x,y,z),index.firstMatch(x,y,z));
            }
            assertEquals(reference(nodes,Double.NaN,0,0),index.firstMatch(Double.NaN,0,0));
        }
    }
    @Test void earliestOverlappingNodeAndExclusiveLastNode(){
        List<Node> nodes=new ArrayList<>();
        nodes.add(new Node(-1,1,-1));nodes.add(new Node(-1,0,-1));
        for(int i=0;i<65;i++)nodes.add(new Node(i+10,0,10));
        nodes.add(new Node(-50,0,-50));
        PathNodeIndex index=new PathNodeIndex(nodes);
        for(int i=0;i<5;i++){
            assertEquals(0,index.firstMatch(-.5,0,-.5));
            assertEquals(-1,index.firstMatch(-49.5,0,-49.5));
        }
    }
}
