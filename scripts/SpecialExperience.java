package com.rlclones.ai.brain;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.nbt.ListTag;
import java.util.LinkedHashMap;
import java.util.Map;

/** Confirmed damage evidence, not an estimate of misses, casts or immunity. */
public final class SpecialExperience {
    private static final int LIMIT=256;
    private record Entry(int hits,double total) {}
    private final Map<String,Entry> entries=new LinkedHashMap<>();
    private static String key(String ability,String enemy) {return ability+"|"+enemy;}
    public void record(String ability,String enemy,float damage) {
        if(ability==null||enemy==null||!Float.isFinite(damage)||damage<=0)return;
        String k=key(ability,enemy);
        if(k.length()>256||(!entries.containsKey(k)&&entries.size()>=LIMIT))return;
        Entry e=entries.getOrDefault(k,new Entry(0,0));
        if(e.hits<Integer.MAX_VALUE)entries.put(k,new Entry(e.hits+1,e.total+Math.min(1000,damage)));
    }
    public int hits(String ability,String enemy) {
        Entry e=entries.get(key(ability,enemy));return e==null?0:e.hits;
    }
    public double mean(String ability,String enemy) {
        Entry e=entries.get(key(ability,enemy));return e==null?0:e.total/e.hits;
    }
    public CompoundTag save() {
        CompoundTag tag=new CompoundTag();ListTag list=new ListTag();
        entries.forEach((k,e)->{CompoundTag row=new CompoundTag();row.putString("key",k);row.putInt("hits",e.hits);row.putDouble("total",e.total);list.add(row);});
        tag.put("entries",list);return tag;
    }
    public void mergeSaved(CompoundTag tag) {
        ListTag list=tag.getList("entries",Tag.TAG_COMPOUND);
        for(int i=0;i<Math.min(list.size(),LIMIT);i++){
            CompoundTag row=list.getCompound(i);String k=row.getString("key");int hits=row.getInt("hits");double total=row.getDouble("total");
            if(k.isEmpty()||k.length()>256||hits<=0||!Double.isFinite(total)||total<=0||total>1000.0*hits)continue;
            if(!entries.containsKey(k)&&entries.size()>=LIMIT)continue;
            Entry e=entries.getOrDefault(k,new Entry(0,0));
            long n=(long)e.hits+hits;double sum=e.total+total;
            int capped=(int)Math.min(n,Integer.MAX_VALUE);
            entries.put(k,new Entry(capped,sum*((double)capped/n)));
        }
    }
    public void merge(SpecialExperience other){if(other!=this)mergeSaved(other.save());}
}
