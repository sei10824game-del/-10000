package com.rlclones.ai.brain;

import com.rlclones.ai.combat.CombatAction;
import com.rlclones.ai.strategy.Option;
import net.minecraft.nbt.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import static org.junit.jupiter.api.Assertions.*;

/** Identical fixed external inputs and internal Java Random seed; no world simulation. */
class ExactBrainReplayTest {
    private static void put(MessageDigest d,String text){
        byte[] b=text.getBytes(StandardCharsets.UTF_8);
        d.update(java.nio.ByteBuffer.allocate(4).putInt(b.length).array());
        d.update(b);
    }
    private static void tag(MessageDigest d,Tag t){
        d.update(t.getId());
        if(t instanceof CompoundTag c){
            var keys=new ArrayList<>(c.getAllKeys());
            Collections.sort(keys);
            put(d,Integer.toString(keys.size()));
            for(String key:keys){put(d,key);tag(d,c.get(key));}
        }else if(t instanceof ListTag list){
            put(d,Integer.toString(list.size()));
            for(Tag v:list)tag(d,v);
        }else if(t instanceof FloatTag f){
            put(d,Integer.toHexString(Float.floatToRawIntBits(f.getAsFloat())));
        }else if(t instanceof DoubleTag v){
            put(d,Long.toHexString(Double.doubleToRawLongBits(v.getAsDouble())));
        }else put(d,t.toString());
    }
    private static String[] replay() throws Exception {
        var brain=new Brain();
        var field=Brain.class.getDeclaredField("random");
        field.setAccessible(true);
        ((Random)field.get(brain)).setSeed(10824L);
        // Standalone JUnit does not initialize the Minecraft server/CloneManager.
        // Exercise the actual Q update and actual replay engine directly, rather
        // than invoking the server scheduling bridge in Brain.learn().
        var apply=Brain.class.getDeclaredMethod("apply",String.class,int.class,int.class,float.class,int.class,
                boolean.class,float.class,int.class,float.class,boolean.class);
        apply.setAccessible(true);
        var replayField=Brain.class.getDeclaredField("replay");
        replayField.setAccessible(true);
        var replay=(ReplayBuffer)replayField.get(brain);
        var pending=Brain.class.getDeclaredField("pendingReplay");
        pending.setAccessible(true);
        var inputs=new Random(629041L);
        var digest=MessageDigest.getInstance("SHA-256");
        var checkpoints=new ArrayList<String>();
        for(int i=0;i<10000;i++){
            boolean strategy=inputs.nextBoolean();
            String table=strategy?Brain.STRATEGY:"minecraft:"+new String[]{"zombie","skeleton","creeper"}[inputs.nextInt(3)];
            int actions=strategy?Option.COUNT:CombatAction.COUNT;
            int state=inputs.nextInt(500),next=inputs.nextInt(500),mask=(inputs.nextInt()&(-1>>>(32-actions)))|1;
            int a=strategy?brain.chooseStrategy(state,mask):brain.chooseCombat(table,state,mask);
            put(digest,Integer.toString(a));
            assertTrue(a>=0&&a<actions&&(mask&(1<<a))!=0);
            if(i%3==0)brain.recordDemo(table,state,a);
            float reward=(inputs.nextInt(201)-100)/10f;
            boolean terminal=inputs.nextInt(9)==0;
            float weight=inputs.nextBoolean()?1f:0.8f;
            apply.invoke(brain,table,state,a,reward,next,terminal,0.9f,mask,weight,true);
            replay.add(table,state,a,reward,next,terminal,0.9f,mask,weight);
            pending.setLong(brain,pending.getLong(brain)+4);
            if(i%2==0)brain.imitationUpdates++;else brain.ownUpdates++;
            brain.replaySome(i%5);
            if(i%10==0)put(digest,Integer.toString(brain.greedy(table,next,mask)));
            if((i+1)%250==0){
                tag(digest,brain.save());
                checkpoints.add(HexFormat.of().formatHex(digest.digest()));
            }
        }
        return checkpoints.toArray(String[]::new);
    }
    @Test void deterministicInputReplay() throws Exception {
        var a=replay();var b=replay();
        assertArrayEquals(a,b,"identical input and RNG must reproduce decision and learning checkpoints");
        for(int i=0;i<a.length;i++)System.out.println("EXACT-BRAIN step="+((i+1)*250)+" sha256="+a[i]);
    }
}
