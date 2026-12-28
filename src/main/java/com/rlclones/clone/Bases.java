package com.rlclones.clone;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.registries.ForgeRegistries;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Clone bases (small houses with storage chests) shared by all clones, plus what they last saw inside each
 * base chest. Saved with the world.
 */
public class Bases extends SavedData {
    public static final String NAME = "rlclones_bases";

    public static final class Base {
        public final ResourceKey<Level> dimension;
        public final BlockPos center;
        public final String founder;
        @Nullable public final UUID founderId;
        @Nullable public final UUID settlementId;
        @Nullable public final UUID parentSettlementId;
        public final String team;
        public final List<BlockPos> chests = new ArrayList<>();

        public Base(ResourceKey<Level> dimension, BlockPos center, String founder) {
            this(dimension,center,founder,null,null,"");
        }
        public Base(ResourceKey<Level> dimension, BlockPos center, String founder, UUID founderId, UUID settlementId, String team) {
            this(dimension,center,founder,founderId,settlementId,team,null);
        }
        public Base(ResourceKey<Level> dimension, BlockPos center, String founder, UUID founderId, UUID settlementId, String team, UUID parentSettlementId) {
            this.dimension = dimension;
            this.center = center.immutable();
            this.founder = founder;
            this.founderId = founderId;
            this.settlementId = settlementId;
            this.parentSettlementId = parentSettlementId;
            this.team = team;
        }
        public boolean verified() {
            return founderId!=null&&settlementId!=null&&!team.isBlank();
        }
    }

    public final List<Base> bases = new ArrayList<>();
    private final Map<UUID,UUID> homes = new LinkedHashMap<>();

    /** A fenced 5x5 animal pen (origin = north-west corner, gate in the middle of the north side). */
    public record Pen(ResourceKey<Level> dimension, BlockPos origin, String kind, int size) {
        public Pen(ResourceKey<Level> dimension, BlockPos origin) {
            this(dimension, origin, "", 5);
        }

        public boolean contains(Vec3 p) {
            return p.x >= origin.getX() + 1 && p.x <= origin.getX() + size - 1 && p.z >= origin.getZ() + 1 && p.z <= origin.getZ() + size - 1
                    && Math.abs(p.y - origin.getY()) < 3;
        }

        public BlockPos center() {
            return origin.offset(size / 2, 0, size / 2);
        }
    }

    public final List<Pen> pens = new ArrayList<>();

    /**
     * R-59: a big job shared by several clones. The blocks are laid in order, in segments; a clone takes the first segment nobody
     * has (a claim nobody has touched for 3000 ticks is up for grabs again) and works it through. Not saved: a plan lives for the session.
     */
    public static final class Plan {
        public final int id;
        public final ResourceKey<Level> dimension;
        public final String kind;
        public final List<BlockPos> blocks;
        public final int segSize;
        public final Map<Integer, java.util.UUID> claims = new HashMap<>();
        /** What lays block i (null / missing = any building block). Doors, pressure plates ... */
        public List<java.util.function.Predicate<ItemStack>> items = new ArrayList<>();
        /** True: a segment can be taken only when every earlier one is done (a tower: the next layer needs the one below it to rest on). */
        public boolean ordered;
        private final Map<Integer, Long> claimedAt = new HashMap<>();
        private final java.util.Set<Integer> done = new java.util.HashSet<>();

        Plan(int id, ResourceKey<Level> dimension, String kind, List<BlockPos> blocks, int segSize) {
            this.id = id;
            this.dimension = dimension;
            this.kind = kind;
            this.blocks = blocks;
            this.segSize = segSize;
        }

        public int segments() {
            return (blocks.size() + segSize - 1) / segSize;
        }

        /** The segment to work: the one this clone already holds, else the first one that is free. -1 when none is left. */
        public int claim(java.util.UUID who, long now) {
            for (int s = 0; s < segments(); s++) {
                if (ordered && s > 0 && !done.contains(s - 1)) {
                    return -1; // the one before is still being worked: wait for it
                }
                Long at = claimedAt.get(s);
                java.util.UUID by = claims.get(s);
                if (!done.contains(s) && (by == null || by.equals(who) || at == null || now - at > 3000)) {
                    claims.put(s, who);
                    claimedAt.put(s, now);
                    return s;
                }
            }
            return -1;
        }

        public void touch(int segment, long now) {
            claimedAt.put(segment, now);
        }

        public void finish(int segment) {
            done.add(segment);
        }

        public boolean complete() {
            return done.size() >= segments();
        }

        /** A finished segment that has been broken into again is open for work. */
        public void reopen(int segment) {
            done.remove(segment);
            claims.remove(segment);
            claimedAt.remove(segment);
        }
    }

    public final List<Plan> plans = new ArrayList<>();
    private int nextPlanId = 1;

    public Plan addPlan(ResourceKey<Level> dim, String kind, List<BlockPos> blocks, int segSize) {
        Plan plan = new Plan(nextPlanId++, dim, kind, blocks, segSize);
        plans.add(plan);
        return plan;
    }

    @Nullable
    public Plan plan(int id) {
        for (Plan p : plans) {
            if (p.id == id) {
                return p;
            }
        }
        return null;
    }

    /** An unfinished plan of this kind near {@code pos}. */
    @Nullable
    public Plan openPlanNear(ResourceKey<Level> dim, Vec3 pos, double radius) {
        for (Plan p : plans) {
            if (p.dimension == dim && !p.complete() && Vec3.atCenterOf(p.blocks.get(0)).distanceTo(pos) < radius) {
                return p;
            }
        }
        return null;
    }

    /** Nether portals the clones know about ({@code pos}: a portal block at the bottom of the opening). */
    public record Portal(ResourceKey<Level> dimension, BlockPos pos) {
    }

    public final List<Portal> portals = new ArrayList<>();
    /** A block of the open End portal in the overworld, once somebody has opened one. */
    @Nullable
    public BlockPos endPortal;
    /** What the first of us to see one found in the Nether: ground of a warped forest, a blaze spawner. */
    @Nullable
    public BlockPos warpedForest;
    @Nullable
    public BlockPos blazeSpawner;

    public void addPortal(ResourceKey<Level> dim, BlockPos pos) {
        for (Portal p : portals) {
            if (p.dimension() == dim && p.pos().distSqr(pos) < 16) {
                return; // already known
            }
        }
        portals.add(new Portal(dim, pos.immutable()));
        setDirty();
    }

    @Nullable
    public Portal nearestPortal(ResourceKey<Level> dim, Vec3 pos, double radius) {
        Portal best = null;
        double bestD = radius;
        for (Portal p : portals) {
            double d = Vec3.atCenterOf(p.pos()).distanceTo(pos);
            if (p.dimension() == dim && d < bestD) {
                bestD = d;
                best = p;
            }
        }
        return best;
    }

    public void forgetPortal(Portal p) {
        if (portals.remove(p)) {
            setDirty();
        }
    }

    public void addPen(ResourceKey<Level> dim, BlockPos origin) {
        addPen(dim, origin, "");
    }

    /** {@code kind}: the animal kept in it ("" = chickens / anything). */
    public void addPen(ResourceKey<Level> dim, BlockPos origin, String kind) {
        addPen(dim, origin, kind, 5);
    }

    public void addPen(ResourceKey<Level> dim, BlockPos origin, String kind, int size) {
        pens.add(new Pen(dim, origin.immutable(), kind, size));
        setDirty();
    }

    @Nullable
    public Pen nearestPen(ResourceKey<Level> dim, Vec3 pos, double radius, String kind) {
        Pen best = null;
        double bestD = radius;
        for (Pen p : pens) {
            double d = Vec3.atCenterOf(p.center()).distanceTo(pos);
            if (p.dimension() == dim && p.kind().equals(kind) && d < bestD) {
                bestD = d;
                best = p;
            }
        }
        return best;
    }

    // ---------------------------------------------------------------- staircases dug down for ore

    /** A staircase going down from {@code top} in direction {@code dir}; {@code end} = the lowest step dug so far. */
    public static final class Staircase {
        public final ResourceKey<Level> dimension;
        public final BlockPos top;
        public final net.minecraft.core.Direction dir;
        public BlockPos end;
        public boolean finished;
        /** Times a clone failed to follow it (not saved): two and it is given up. */
        public int failures;
        /** Water has got into it (not saved): nobody goes down it any more (an underground lake / aquifer was opened). */
        public boolean flooded;
        /** At the target depth the staircase goes on as a level tunnel (not saved): its tip, its direction, cells dug. */
        @Nullable
        public BlockPos tunnelEnd;
        @Nullable
        public net.minecraft.core.Direction tunnelDir;
        public int tunnelLen;

        public Staircase(ResourceKey<Level> dimension, BlockPos top, net.minecraft.core.Direction dir, BlockPos end, boolean finished) {
            this.dimension = dimension;
            this.top = top.immutable();
            this.dir = dir;
            this.end = end.immutable();
            this.finished = finished;
        }

        public int steps() {
            return top.getY() - end.getY();
        }
    }

    public final List<Staircase> staircases = new ArrayList<>();

    /**
     * The space a recorded staircase needs (its steps' feet and head cells, the lanes beside, and the two cells before its top): a furnace or a
     * table put there makes the stairs get cut about it (and cut again) every time.
     */
    public boolean isStairSpace(ResourceKey<Level> dim, BlockPos p) {
        return isStairSpace(dim, p, false);
    }

    /** {@code wide}: also the walls beyond the lanes and a staircase still being dug running on (for keeping clear of it); else just where the steps and lanes are. */
    public boolean isStairSpace(ResourceKey<Level> dim, BlockPos p, boolean wide) {
        for (Staircase s : staircases) {
            if (!s.dimension.equals(dim)) {
                continue;
            }
            if (com.rlclones.ai.util.StairFootprint.space(p.getX() - s.top.getX(), p.getY() - s.top.getY(),
                    p.getZ() - s.top.getZ(), s.dir.getStepX(), s.dir.getStepZ(), s.steps(), s.finished, wide)) return true;
        }
        return false;
    }

    /** On the middle line of a staircase: a station in the wall beside a narrow one is in nobody's way. */
    public boolean isStairLine(ResourceKey<Level> dim, BlockPos p) {
        for (Staircase s : staircases) {
            if (s.dimension.equals(dim) && com.rlclones.ai.util.StairFootprint.line(p.getX() - s.top.getX(), p.getY() - s.top.getY(),
                    p.getZ() - s.top.getZ(), s.dir.getStepX(), s.dir.getStepZ(), s.steps(), s.finished)) return true;
        }
        return false;
    }

    /**
     * A tread of a recorded staircase (the block each step is walked on, and the lanes dug beside it): taking it out cuts the way
     * (cobblestone gathering used to chew the stairs up, and the clones then stacked blocks to climb them).
     */
    public boolean isStairTread(ResourceKey<Level> dim, BlockPos p) {
        for (Staircase s : staircases) {
            if (!s.dimension.equals(dim)) {
                continue;
            }
            if (com.rlclones.ai.util.StairFootprint.tread(p.getX() - s.top.getX(), p.getY() - s.top.getY(),
                    p.getZ() - s.top.getZ(), s.dir.getStepX(), s.dir.getStepZ(), s.steps())) return !inTheWayOfAnother(s, p);
        }
        return false;
    }

    /** Another staircase leads through this cell: a block there would shut that one (soak: a crowd at one entrance filled and dug the same cells for an hour). */
    public boolean inTheWayOfAnother(Staircase s, BlockPos p) {
        for (Staircase o : staircases) {
            if (o != s && o.dimension.equals(s.dimension) && com.rlclones.ai.util.StairFootprint.space(p.getX() - o.top.getX(), p.getY() - o.top.getY(),
                    p.getZ() - o.top.getZ(), o.dir.getStepX(), o.dir.getStepZ(), o.steps(), true, false)) {
                return true;
            }
        }
        return false;
    }

    // ---------------------------------------------------------------- shafts dug straight down (ladder on one wall)

    /** A 1x1 shaft dug straight down from {@code top} (where one stands at the rim), ladders on the {@code wall} side. */
    public static final class Shaft {
        public final ResourceKey<Level> dimension;
        public final BlockPos top;
        public final net.minecraft.core.Direction wall;
        public BlockPos end;
        public boolean finished;
        /** Who is down there digging right now and when it last dug (not saved). */
        public String digger = "";
        public long lastDug;

        public Shaft(ResourceKey<Level> dimension, BlockPos top, net.minecraft.core.Direction wall, BlockPos end, boolean finished) {
            this.dimension = dimension;
            this.top = top.immutable();
            this.wall = wall;
            this.end = end.immutable();
            this.finished = finished;
        }

        public int depth() {
            return top.getY() - end.getY();
        }
    }

    public final List<Shaft> shafts = new ArrayList<>();

    /** A staircase of ours passes within two blocks (sideways) of a shaft that would be dug down from {@code top}? (they must not cut into each other) */
    public boolean stairsNear(ResourceKey<Level> dim, BlockPos top) {
        for (Staircase s : staircases) {
            if (s.dimension != dim) {
                continue;
            }
            for (int i = 0; i <= s.steps() + 1; i++) {
                BlockPos c = s.top.relative(s.dir, i).below(i);
                if (c.getY() <= top.getY() && Math.abs(c.getX() - top.getX()) <= 2 && Math.abs(c.getZ() - top.getZ()) <= 2) {
                    return true;
                }
            }
        }
        return false;
    }

    /** A shaft's column within {@code r} blocks (sideways) of {@code pos}, going below it? */
    public boolean shaftNear(ResourceKey<Level> dim, BlockPos pos, int r) {
        for (Shaft s : shafts) {
            if (s.dimension == dim && Math.abs(s.top.getX() - pos.getX()) <= r && Math.abs(s.top.getZ() - pos.getZ()) <= r && s.end.getY() <= pos.getY()) {
                return true;
            }
        }
        return false;
    }

    public Shaft addShaft(ResourceKey<Level> dim, BlockPos top, net.minecraft.core.Direction wall) {
        Shaft s = new Shaft(dim, top, wall, top, false);
        shafts.add(s);
        setDirty();
        return s;
    }

    /** The nearest shaft not dug to the bottom that nobody else is digging right now. */
    @Nullable
    public Shaft nearestShaft(ResourceKey<Level> dim, Vec3 pos, double radius, String me, long now) {
        Shaft best = null;
        double bestD = radius;
        for (Shaft s : shafts) {
            double d = Vec3.atCenterOf(s.top).distanceTo(pos);
            boolean taken = !s.digger.isEmpty() && !s.digger.equals(me) && now - s.lastDug < 200;
            if (s.dimension == dim && !s.finished && !taken && d < bestD) {
                bestD = d;
                best = s;
            }
        }
        return best;
    }

    // ---------------------------------------------------------------- things creative clones built for everyone

    /** "kind@x,y,z" of portals, enchanting rooms, farms... built by creative clones (each built once per place). */
    public final java.util.Set<String> projects = new java.util.LinkedHashSet<>();

    public boolean hasProject(ResourceKey<Level> dim, String kind, BlockPos near, int radius) {
        for (String p : projects) {
            String[] parts = p.split("@|,|\\|");
            if (parts.length == 5 && parts[0].equals(kind) && parts[1].equals(dim.location().toString().replace(':', '_'))) {
                BlockPos at = new BlockPos(Integer.parseInt(parts[2]), Integer.parseInt(parts[3]), Integer.parseInt(parts[4]));
                if (at.distManhattan(near) <= radius) {
                    return true;
                }
            }
        }
        return false;
    }

    public void addProject(ResourceKey<Level> dim, String kind, BlockPos at) {
        projects.add(kind + "@" + dim.location().toString().replace(':', '_') + "|" + at.getX() + "," + at.getY() + "," + at.getZ());
        setDirty();
    }

    public Staircase addStaircase(ResourceKey<Level> dim, BlockPos top, net.minecraft.core.Direction dir) {
        Staircase s = new Staircase(dim, top, dir, top, false);
        staircases.add(s);
        setDirty();
        return s;
    }

    /** The nearest staircase not yet dug to the bottom (where a clone would carry on digging). */
    @Nullable
    public Staircase nearestStaircase(ResourceKey<Level> dim, Vec3 pos, double radius) {
        return nearestStaircase(dim, pos, radius, s -> true);
    }

    /**
     * The way OUT: the staircase whose top is nearest the open sky (a branch dug inside a shaft has its top deep underground: going "up to
     * the top" of it left clones where they were, and the soak starved them there), weighed against how far away it is.
     */
    @Nullable
    public Staircase exitStaircase(net.minecraft.server.level.ServerLevel level, Vec3 pos, double radius, java.util.function.Predicate<Staircase> ok) {
        Staircase best = null;
        double bestScore = Double.MAX_VALUE;
        for (Staircase s : staircases) {
            if (s.dimension != level.dimension() || !ok.test(s)) {
                continue;
            }
            double d = Math.min(Vec3.atCenterOf(s.top).distanceTo(pos), Vec3.atCenterOf(s.end).distanceTo(pos));
            if (d > radius) {
                continue;
            }
            int surface = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, s.top.getX(), s.top.getZ());
            double score = d + 4.0 * Math.max(0, surface - s.top.getY());
            if (score < bestScore) {
                bestScore = score;
                best = s;
            }
        }
        return best;
    }

    @Nullable
    public Staircase nearestStaircase(ResourceKey<Level> dim, Vec3 pos, double radius, java.util.function.Predicate<Staircase> ok) {
        Staircase best = null;
        double bestD = radius;
        for (Staircase s : staircases) {
            if (s.dimension != dim || s.finished) {
                continue;
            }
            double d = Math.min(s.top.distToCenterSqr(pos), s.end.distToCenterSqr(pos));
            if (s.tunnelEnd != null) {
                d = Math.min(d, s.tunnelEnd.distToCenterSqr(pos)); // down in the tunnel: it is the tip that is near
            }
            d = Math.sqrt(d);
            if (d < bestD && ok.test(s)) {
                bestD = d;
                best = s;
            }
        }
        return best;
    }

    @Nullable
    public Pen penAt(ResourceKey<Level> dim, Vec3 pos) {
        for (Pen p : pens) {
            if (p.dimension() == dim && p.contains(pos)) {
                return p;
            }
        }
        return null;
    }

    @Nullable
    public Pen nearestPen(ResourceKey<Level> dim, Vec3 pos, double radius) {
        Pen best = null;
        double bestD = radius;
        for (Pen p : pens) {
            double d = Vec3.atCenterOf(p.center()).distanceTo(pos);
            if (p.dimension() == dim && d < bestD) {
                bestD = d;
                best = p;
            }
        }
        return best;
    }
    private final Map<String, Map<String, Integer>> contents = new HashMap<>();

    public static Bases get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(Bases::load, Bases::new, NAME);
    }

    private static String key(ResourceKey<Level> dim, BlockPos pos) {
        return dim.location() + "|" + pos.getX() + "," + pos.getY() + "," + pos.getZ();
    }

    @Nullable
    public Base nearest(ResourceKey<Level> dim, Vec3 pos, double radius) {
        Base best = null;
        double bestD = radius;
        for (Base b : bases) {
            if (b.dimension != dim) {
                continue;
            }
            double d = Vec3.atCenterOf(b.center).distanceTo(pos);
            if (d < bestD) {
                bestD = d;
                best = b;
            }
        }
        return best;
    }

    public Base add(ResourceKey<Level> dim, BlockPos center, String founder) {
        Base b = new Base(dim, center, founder);
        bases.add(b);
        setDirty();
        return b;
    }

    /** Register only a base actually built/claimed by this live founder. Legacy names remain unverified. */
    public Base addOwned(ResourceKey<Level> dim, BlockPos center, net.minecraft.server.level.ServerPlayer founder) {
        return addOwned(dim,center,founder,null);
    }
    public Base addOwned(ResourceKey<Level> dim, BlockPos center, net.minecraft.server.level.ServerPlayer founder,@Nullable Base parent) {
        if(founder.level().dimension()!=dim)throw new IllegalArgumentException("founder dimension mismatch");
        String team=com.rlclones.ai.Senses.teamOf(founder);
        if(parent!=null&&(!(founder instanceof ClonePlayer clone)||homeOf(clone)!=parent
                ||!parent.verified()||parent.dimension!=dim||!parent.team.equals(team)))throw new IllegalArgumentException("invalid parent settlement");
        Base b=new Base(dim,center,founder.getGameProfile().getName(),founder.getUUID(),UUID.randomUUID(),team,parent==null?null:parent.settlementId);
        bases.add(b);
        if(founder instanceof ClonePlayer clone && homeOf(clone)==null)assignHome(clone,b);
        setDirty();
        return b;
    }

    @Nullable public Base homeOf(ClonePlayer clone) {
        UUID id=homes.get(clone.getUUID());
        if(id==null)return null;
        for(Base b:bases)if(b.verified()&&id.equals(b.settlementId)&&b.team.equals(clone.cloneTeam()))return b;
        return null;
    }

    /** Membership changes only after physical arrival, never from a remote plan. */
    public boolean assignHome(ClonePlayer clone,Base destination) {
        if(CloneManager.battleRoyaleOn()||!clone.isAlive()||clone.isSpectator()
                ||!bases.contains(destination)||!destination.verified()
                ||clone.level().dimension()!=destination.dimension||!clone.cloneTeam().equals(destination.team)
                ||clone.position().distanceToSqr(Vec3.atCenterOf(destination.center))>=24*24)return false;
        if(!destination.settlementId.equals(homes.put(clone.getUUID(),destination.settlementId)))setDirty();
        return true;
    }

    public void addChest(Base base, BlockPos chest) {
        if (!base.chests.contains(chest)) {
            base.chests.add(chest.immutable());
            setDirty();
        }
    }

    public boolean isBaseChest(ResourceKey<Level> dim, BlockPos pos) {
        for (Base b : bases) {
            if (b.dimension == dim && b.chests.contains(pos)) {
                return true;
            }
        }
        return false;
    }

    /** Remember what is in a base chest right now (called whenever a clone had it open). */
    public void record(ResourceKey<Level> dim, BlockPos pos, Container container) {
        Map<String, Integer> items = new LinkedHashMap<>();
        for (int i = 0; i < container.getContainerSize(); i++) {
            ItemStack s = container.getItem(i);
            if (!s.isEmpty()) {
                ResourceLocation id = ForgeRegistries.ITEMS.getKey(s.getItem());
                if (id != null) {
                    items.merge(id.toString(), s.getCount(), Integer::sum);
                }
            }
        }
        contents.put(key(dim, pos), Map.copyOf(items));
        decodedContents.remove(key(dim, pos));
        setDirty();
    }

    public Map<String, Integer> contents(ResourceKey<Level> dim, BlockPos pos) {
        return contents.getOrDefault(key(dim, pos), Map.of());
    }

    private record Decoded(Map<String,Integer> source, Map<net.minecraft.world.item.Item,Integer> items) {}
    private final Map<String,Decoded> decodedContents = new LinkedHashMap<>();
    /** Registry resolution is shared, but wants/gear checks and actual inventory transfers stay live. */
    public Map<net.minecraft.world.item.Item,Integer> itemContents(ResourceKey<Level> dim, BlockPos pos) {
        String k=key(dim,pos); var source=contents(dim,pos); var cached=decodedContents.get(k);
        if(cached!=null && cached.source()==source)return cached.items();
        Map<net.minecraft.world.item.Item,Integer> resolved=new LinkedHashMap<>();
        source.forEach((id,count)->{var location=ResourceLocation.tryParse(id);var item=location==null?null:ForgeRegistries.ITEMS.getValue(location);if(item!=null)resolved.put(item,count);});
        var result=java.util.Collections.unmodifiableMap(resolved);
        if(decodedContents.size()>=512)decodedContents.remove(decodedContents.keySet().iterator().next());
        decodedContents.put(k,new Decoded(source,result));return result;
    }

    public static Bases load(CompoundTag tag) {
        Bases r = new Bases();
        ListTag list = tag.getList("bases", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag b = list.getCompound(i);
            ResourceKey<Level> dim = ResourceKey.create(Registries.DIMENSION, new ResourceLocation(b.getString("dim")));
            boolean verified=b.hasUUID("founderId")&&b.hasUUID("settlementId")&&!b.getString("team").isBlank();
            Base base = new Base(dim, NbtUtils.readBlockPos(b.getCompound("center")), b.getString("founder"),
                    verified?b.getUUID("founderId"):null,verified?b.getUUID("settlementId"):null,verified?b.getString("team"):"",
                    verified&&b.hasUUID("parentSettlementId")?b.getUUID("parentSettlementId"):null);
            ListTag chests = b.getList("chests", Tag.TAG_COMPOUND);
            for (int j = 0; j < chests.size(); j++) {
                base.chests.add(NbtUtils.readBlockPos(chests.getCompound(j)));
            }
            r.bases.add(base);
        }
        ListTag memberships=tag.getList("settlementHomes",Tag.TAG_COMPOUND);
        for(int i=0;i<memberships.size();i++){
            CompoundTag m=memberships.getCompound(i);
            if(m.hasUUID("clone")&&m.hasUUID("settlement"))r.homes.put(m.getUUID("clone"),m.getUUID("settlement"));
        }
        ListTag pens = tag.getList("pens", Tag.TAG_COMPOUND);
        for (int i = 0; i < pens.size(); i++) {
            CompoundTag pt = pens.getCompound(i);
            r.pens.add(new Pen(ResourceKey.create(Registries.DIMENSION, new ResourceLocation(pt.getString("dim"))), NbtUtils.readBlockPos(pt.getCompound("origin")),
                    pt.getString("kind"), pt.contains("size") ? pt.getInt("size") : 5));
        }
        ListTag stairList = tag.getList("staircases", Tag.TAG_COMPOUND);
        for (int i = 0; i < stairList.size(); i++) {
            CompoundTag st = stairList.getCompound(i);
            r.staircases.add(new Staircase(ResourceKey.create(Registries.DIMENSION, new ResourceLocation(st.getString("dim"))),
                    NbtUtils.readBlockPos(st.getCompound("top")), net.minecraft.core.Direction.from3DDataValue(st.getInt("dir")),
                    NbtUtils.readBlockPos(st.getCompound("end")), st.getBoolean("finished")));
        }
        ListTag shaftList = tag.getList("shafts", Tag.TAG_COMPOUND);
        for (int i = 0; i < shaftList.size(); i++) {
            CompoundTag st = shaftList.getCompound(i);
            r.shafts.add(new Shaft(ResourceKey.create(Registries.DIMENSION, new ResourceLocation(st.getString("dim"))),
                    NbtUtils.readBlockPos(st.getCompound("top")), net.minecraft.core.Direction.from3DDataValue(st.getInt("wall")),
                    NbtUtils.readBlockPos(st.getCompound("end")), st.getBoolean("finished")));
        }
        ListTag projectList = tag.getList("projects", Tag.TAG_STRING);
        for (int i = 0; i < projectList.size(); i++) {
            r.projects.add(projectList.getString(i));
        }
        if (tag.contains("end_portal")) {
            r.endPortal = NbtUtils.readBlockPos(tag.getCompound("end_portal"));
        }
        r.warpedForest = tag.contains("warped_forest") ? NbtUtils.readBlockPos(tag.getCompound("warped_forest")) : null;
        r.blazeSpawner = tag.contains("blaze_spawner") ? NbtUtils.readBlockPos(tag.getCompound("blaze_spawner")) : null;
        ListTag portalList = tag.getList("portals", Tag.TAG_COMPOUND);
        for (int i = 0; i < portalList.size(); i++) {
            CompoundTag pt = portalList.getCompound(i);
            r.portals.add(new Portal(ResourceKey.create(Registries.DIMENSION, new ResourceLocation(pt.getString("dim"))), NbtUtils.readBlockPos(pt.getCompound("pos"))));
        }
        CompoundTag c = tag.getCompound("contents");
        for (String k : c.getAllKeys()) {
            CompoundTag items = c.getCompound(k);
            Map<String, Integer> m = new LinkedHashMap<>();
            for (String item : items.getAllKeys()) {
                m.put(item, items.getInt(item));
            }
            r.contents.put(k, m);
        }
        return r;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        ListTag list = new ListTag();
        for (Base base : bases) {
            CompoundTag b = new CompoundTag();
            b.putString("dim", base.dimension.location().toString());
            b.put("center", NbtUtils.writeBlockPos(base.center));
            b.putString("founder", base.founder);
            if(base.verified()){
                b.putUUID("founderId",base.founderId);
                b.putUUID("settlementId",base.settlementId);
                b.putString("team",base.team);
                if(base.parentSettlementId!=null)b.putUUID("parentSettlementId",base.parentSettlementId);
            }
            ListTag chests = new ListTag();
            for (BlockPos p : base.chests) {
                chests.add(NbtUtils.writeBlockPos(p));
            }
            b.put("chests", chests);
            list.add(b);
        }
        tag.put("bases", list);
        if(!homes.isEmpty()){
            ListTag memberships=new ListTag();
            homes.forEach((clone,settlement)->{
                CompoundTag m=new CompoundTag();
                m.putUUID("clone",clone);m.putUUID("settlement",settlement);
                memberships.add(m);
            });
            tag.put("settlementHomes",memberships);
        }
        ListTag penList = new ListTag();
        for (Pen p : pens) {
            CompoundTag pt = new CompoundTag();
            pt.putString("dim", p.dimension().location().toString());
            pt.put("origin", NbtUtils.writeBlockPos(p.origin()));
            pt.putString("kind", p.kind());
            pt.putInt("size", p.size());
            penList.add(pt);
        }
        tag.put("pens", penList);
        ListTag stairList = new ListTag();
        for (Staircase st : staircases) {
            CompoundTag t = new CompoundTag();
            t.putString("dim", st.dimension.location().toString());
            t.put("top", NbtUtils.writeBlockPos(st.top));
            t.put("end", NbtUtils.writeBlockPos(st.end));
            t.putInt("dir", st.dir.get3DDataValue());
            t.putBoolean("finished", st.finished);
            stairList.add(t);
        }
        tag.put("staircases", stairList);
        ListTag shaftList = new ListTag();
        for (Shaft st : shafts) {
            CompoundTag t = new CompoundTag();
            t.putString("dim", st.dimension.location().toString());
            t.put("top", NbtUtils.writeBlockPos(st.top));
            t.put("end", NbtUtils.writeBlockPos(st.end));
            t.putInt("wall", st.wall.get3DDataValue());
            t.putBoolean("finished", st.finished);
            shaftList.add(t);
        }
        tag.put("shafts", shaftList);
        ListTag projectList = new ListTag();
        for (String p : projects) {
            projectList.add(net.minecraft.nbt.StringTag.valueOf(p));
        }
        tag.put("projects", projectList);
        ListTag portalList = new ListTag();
        for (Portal p : portals) {
            CompoundTag pt = new CompoundTag();
            pt.putString("dim", p.dimension().location().toString());
            pt.put("pos", NbtUtils.writeBlockPos(p.pos()));
            portalList.add(pt);
        }
        tag.put("portals", portalList);
        if (endPortal != null) {
            tag.put("end_portal", NbtUtils.writeBlockPos(endPortal));
        }
        if (warpedForest != null) {
            tag.put("warped_forest", NbtUtils.writeBlockPos(warpedForest));
        }
        if (blazeSpawner != null) {
            tag.put("blaze_spawner", NbtUtils.writeBlockPos(blazeSpawner));
        }
        CompoundTag c = new CompoundTag();
        contents.forEach((k, items) -> {
            CompoundTag t = new CompoundTag();
            items.forEach(t::putInt);
            c.put(k, t);
        });
        tag.put("contents", c);
        return tag;
    }
}
