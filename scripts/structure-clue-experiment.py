#!/usr/bin/env python3
"""Observe dungeon clues using existing sight rays, without additional area scans."""
import argparse
from pathlib import Path
import shutil
import json

def patch(path,old,new):
    s=path.read_text(encoding="utf-8")
    if s.count(old)!=1: raise RuntimeError("Unexpected anchor: "+old)
    path.write_text(s.replace(old,new,1),encoding="utf-8")

def main():
    p=argparse.ArgumentParser()
    p.add_argument("--root",type=Path,required=True)
    p.add_argument("--variant",choices=["baseline","candidate"],required=True)
    a=p.parse_args()
    src=a.root/"src/main/java/com/rlclones"
    perc=src/"ai/Perception.java"
    if a.variant=="candidate":
        patch(perc,"    private void scanBlocks() {","""    private static final net.minecraft.tags.TagKey<net.minecraft.world.level.block.Block> STRUCTURE_CLUE =
            net.minecraft.tags.TagKey.create(net.minecraft.core.registries.Registries.BLOCK,new net.minecraft.resources.ResourceLocation("rlclones","structure_clues"));
    private final java.util.LinkedHashSet<BlockPos> structureClues = new java.util.LinkedHashSet<>();
    private Level clueLevel;
    public static boolean structureClue(BlockState state) {
        var b=state.getBlock();
        return b instanceof net.minecraft.world.level.block.DoorBlock
                || b instanceof net.minecraft.world.level.block.BedBlock
                || b instanceof net.minecraft.world.level.block.SpawnerBlock
                || state.is(STRUCTURE_CLUE);
    }
    private void observeStructureClue(Level level,BlockPos pos) {
        if(clueLevel!=level){structureClues.clear();clueLevel=level;}
        if(!structureClue(level.getBlockState(pos)))return;
        if(structureClues.size()<32)structureClues.add(pos.immutable());
    }
    public java.util.List<BlockPos> takeStructureClues() {
        if(clueLevel!=self.level()){structureClues.clear();return java.util.List.of();}
        var result=java.util.List.copyOf(structureClues);
        structureClues.clear();
        return result;
    }

    private void scanBlocks() {""")
        patch(perc,"            BlockPos pos = hit.getBlockPos().immutable();\n            BlockKind kind = kindOf(pos);","            BlockPos pos = hit.getBlockPos().immutable();\n            observeStructureClue(level,pos);\n            BlockKind kind = kindOf(pos);")
        st=src/"ai/Structures.java"
        patch(st,"        if (!villageSaid) {","""        // Reuse only visible clues; no unexplored chunk generation or locate commands.
        for (BlockPos p : perception.takeStructureClues()) {
            if (!level.hasChunkAt(p) || known(p) || p.distSqr(self.blockPosition()) >= 48*48
                    || !Perception.structureClue(level.getBlockState(p))) continue;
            var manager=level.structureManager();
            boolean inside=false;
            for (var structure : manager.getAllStructuresAt(p).keySet()) {
                if(manager.getStructureAt(p,structure).isValid()){inside=true;break;}
            }
            if(inside && add(p)) Chat.say(self,Component.literal("STRUCT"),"STRUCT "+p.getX()+" "+p.getY()+" "+p.getZ());
        }
        if (!villageSaid) {""")
    else:
        patch(perc,"    private void scanBlocks() {","""    public static boolean structureClue(BlockState state){return false;}
    public java.util.List<BlockPos> takeStructureClues(){return java.util.List.of();}
    private void scanBlocks() {""")
    data=a.root/"src/main/resources/data"
    tags=data/"rlclones/tags/blocks"
    tags.mkdir(parents=True,exist_ok=True)
    (tags/"structure_clues.json").write_text(json.dumps({"replace":False,"values":["minecraft:gold_block",{"id":"nonexistent_mod:marker","required":False}]}),encoding="utf-8")
    tests=src/"gametest/CloneGameTests.java"
    marker="    private static ClonePlayer clone(GameTestHelper h, double x, double z, float yaw, boolean ai) {"
    method="""    public static void structureCluesUseSightAndTags(GameTestHelper h) {
        clearBases(h);
        ClonePlayer c=clone(h,3.5,7.5,-90f,false);
        var p=c.controller().perception();
        h.assertTrue(com.rlclones.ai.Perception.structureClue(Blocks.SPAWNER.defaultBlockState()),"spawner clue");
        h.assertTrue(com.rlclones.ai.Perception.structureClue(Blocks.OAK_DOOR.defaultBlockState()),"door clue");
        h.assertTrue(com.rlclones.ai.Perception.structureClue(Blocks.RED_BED.defaultBlockState()),"bed clue");
        h.assertTrue(com.rlclones.ai.Perception.structureClue(Blocks.GOLD_BLOCK.defaultBlockState()),"custom datapack clue");
        h.assertTrue(!com.rlclones.ai.Perception.structureClue(Blocks.STONE.defaultBlockState()),"ordinary stone not a clue");
        BlockPos visible=new BlockPos(8,3,7);
        BlockPos hidden=new BlockPos(11,3,7);
        h.setBlock(visible,Blocks.GOLD_BLOCK);
        h.setBlock(hidden,Blocks.GOLD_BLOCK);
        for(int y=2;y<=5;y++) for(int z=1;z<=13;z++) h.setBlock(new BlockPos(10,y,z),Blocks.STONE);
        c.setYRot(-90f);c.setYHeadRot(-90f);c.setXRot(0);
        h.succeedWhen(()->{
            p.update(h.getLevel().getGameTime());
            var clues=p.takeStructureClues();
            h.assertTrue(!clues.contains(h.absolutePos(hidden)),"occluded clue is not observed");
            h.assertTrue(clues.contains(h.absolutePos(visible)),"visible tagged block observed by existing rays");
            h.assertTrue(p.takeStructureClues().isEmpty(),"clue queue drained");
            // The arena is not a generated registry structure; a clue alone must not count as a site.
            h.assertTrue(h.getLevel().structureManager().getAllStructuresAt(h.absolutePos(visible)).isEmpty(),"fixture outside generated structure");
            p.update(h.getLevel().getGameTime()+8);
            c.controller().structures().tick(h.getLevel().getGameTime()+(40-(h.getLevel().getGameTime()+c.getId())%40)%40,p);
            h.assertTrue(c.controller().structures().found==0,"isolated clue does not create false site");
            finish(h,c);
        });
    }

"""
    patch(tests,marker,method+marker)
    ns="rlclones_structure_clues"
    (src/"gametest/StructureClueProbe.java").write_text(f"""package com.rlclones.gametest;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
@GameTestHolder("{ns}")
@PrefixGameTestTemplate(false)
public final class StructureClueProbe {{
    @GameTest(template="arena",timeoutTicks=160,batch="structure-clue")
    public static void clues(GameTestHelper h) {{ CloneGameTests.structureCluesUseSightAndTags(h); }}
}}
""",encoding="utf-8")
    dest=data/ns/"structures/arena.nbt"
    dest.parent.mkdir(parents=True,exist_ok=True)
    shutil.copyfile(data/"rlclones/structures/arena.nbt",dest)
if __name__=="__main__":main()
