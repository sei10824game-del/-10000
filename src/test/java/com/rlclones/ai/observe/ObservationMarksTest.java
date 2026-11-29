package com.rlclones.ai.observe;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ObservationMarksTest {
    @Test void reusedMarksMatchHashSetRetention(){
        var random=new Random(10824);
        var ids=new UUID[24];
        for(int i=0;i<ids.length;i++)ids[i]=new UUID(random.nextLong(),random.nextLong());
        var marks=new ObservationMarks(8);
        var reference=new HashSet<UUID>();
        var old=new LinkedHashMap<UUID,Integer>();
        var fresh=new LinkedHashMap<UUID,Integer>();
        for(int round=0;round<12000;round++){
            marks.clear();reference.clear();
            int n=random.nextInt(9);
            for(int j=0;j<n;j++){
                UUID id=ids[random.nextInt(ids.length)];
                marks.add(id);reference.add(id);
                old.putIfAbsent(id,round);fresh.putIfAbsent(id,round);
            }
            for(UUID id:ids)assertEquals(!reference.contains(id),marks.missing(id));
            old.keySet().retainAll(reference);
            fresh.keySet().removeIf(marks::missing);
            assertEquals(old,fresh);
            assertEquals(new ArrayList<>(old.keySet()),new ArrayList<>(fresh.keySet()));
        }
        marks.clear();
        for(UUID id:ids)assertTrue(marks.missing(id));
    }
}
