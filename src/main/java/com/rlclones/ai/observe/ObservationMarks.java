package com.rlclones.ai.observe;

import java.util.Arrays;
import java.util.UUID;

/** Fixed-size scratch area, reused on every observation pass.
 * Capacity equals the existing maximum observations per pass. */
final class ObservationMarks {
    private final UUID[] ids;
    private int size;
    ObservationMarks(int capacity){ids=new UUID[capacity];}
    void add(UUID id){
        if(size>=ids.length)throw new IllegalStateException("observation limit exceeded");
        ids[size++]=id;
    }
    boolean missing(UUID id){
        for(int i=0;i<size;i++)if(ids[i].equals(id))return false;
        return true;
    }
    void clear(){
        Arrays.fill(ids,0,size,null);
        size=0;
    }
}
