package com.rlclones.ai;

import com.rlclones.clone.ClonePlayer;
import com.rlclones.clone.CloneMobs;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.EvokerFangs;

/** Only explicitly marked special attacks with matching ownership may produce evidence. */
public final class SpecialAttribution {
    private static final String ABILITY="rlclones_special_ability", OWNER="rlclones_special_soul";
    private SpecialAttribution(){}
    public static String key(Mob body,String kind){return Perception.typeId(body)+"#"+kind;}
    public static void mark(Entity projectile,ClonePlayer soul,Mob body,String kind){
        projectile.getPersistentData().putString(ABILITY,key(body,kind));
        projectile.getPersistentData().putUUID(OWNER,soul.getUUID());
    }
    public static void observe(Entity direct,Entity credited,LivingEntity victim,float damage){
        if(!(credited instanceof ClonePlayer soul)||direct==null||direct==victim||victim==soul)return;
        var data=direct.getPersistentData();
        if(!data.hasUUID(OWNER)||!soul.getUUID().equals(data.getUUID(OWNER)))return;
        Entity owner=direct instanceof Projectile p?p.getOwner():direct instanceof EvokerFangs f?f.getOwner():null;
        if(owner==null||CloneMobs.soulOf(owner)!=soul)return;
        if(!Senses.isHostileTo(victim,soul))return;
        String ability=data.getString(ABILITY);
        if(!ability.isEmpty())soul.getCloneBrain().specialExperience.record(ability,Perception.typeId(victim),damage);
    }
}
