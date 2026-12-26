package com.rlclones.ai;

import com.rlclones.ai.util.Sight;
import com.rlclones.Config;
import com.rlclones.ai.util.NearestCandidates;
import com.rlclones.ai.util.EntityGeometry;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.Tags;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Vision of a clone. Only things inside the view frustum (head yaw/pitch + FOV), within view distance
 * (reduced by darkness / blindness) and with an unobstructed line of sight are perceived. No wall hacks.
 * Seen things are remembered for a while so the clone has object permanence.
 */
public final class Perception {
    public enum BlockKind {LOG, ORE, TABLE, FURNACE, CHEST, HARMFUL, STONE, BREWING, UNKNOWN, WOOD, FOOD}

    public static final class Seen {
        public final Entity entity;
        public final int id;
        public final String typeId;
        public Vec3 pos;
        public Vec3 prevPos;
        public long lastSeen;
        public long prevSeen;
        public final long firstSeen;
        public boolean visible;
        public int airborneStreak;
        public long swellStart = -1;
        public boolean flaggedBurn;
        public boolean flaggedClimb;
        /** Last tick this entity was only heard (not seen); -1 if never. */
        public long heardAt = -1;

        Seen(Entity entity, long now) {
            this.entity = entity;
            this.id = entity.getId();
            this.typeId = typeId(entity);
            this.pos = entity.position();
            this.prevPos = pos;
            this.lastSeen = now;
            this.prevSeen = now;
            this.firstSeen = now;
        }

        /** Horizontal speed in blocks per tick estimated from the last two sightings. */
        public double horizontalSpeed() {
            long dt = lastSeen - prevSeen;
            if (dt <= 0 || dt > 10) {
                return 0;
            }
            double dx = pos.x - prevPos.x;
            double dz = pos.z - prevPos.z;
            return Math.sqrt(dx * dx + dz * dz) / dt;
        }

        public boolean alive() {
            return !entity.isRemoved() && entity.isAlive();
        }
    }

    private static final int MAX_BLOCKS = 128;
    private static final int MAX_VISION_CHECKS = 64;
    private final NearestCandidates<Entity> candidates = new NearestCandidates<>(MAX_VISION_CHECKS);
    private static final int MEMORY_TICKS = 200;

    private final ServerPlayer self;
    private final Int2ObjectOpenHashMap<Seen> memory = new Int2ObjectOpenHashMap<>();
    /** Those of them that are no players: a crowd remembers little but its own members, and foes, prey and items are looked for every tick. */
    private final List<Seen> others = new ArrayList<>();
    private final List<Seen> visible = new ArrayList<>();
    /** Those in view that are no players. */
    private final List<Seen> visibleOthers = new ArrayList<>();
    private long indexedVersion = -1;
    private final java.util.EnumMap<BlockKind, List<BlockPos>> blockIndex = new java.util.EnumMap<>(BlockKind.class);
    private final BlockMemory blocks = new BlockMemory();

    /** The same bounded insertion-ordered memory, with exact counts updated on mutation. */
    static final class BlockMemory extends LinkedHashMap<BlockPos, BlockKind> {
        private final int[] counts = new int[BlockKind.values().length];
        long version;
        BlockMemory() { super(64, 0.75f, false); }
        @Override public BlockKind put(BlockPos p, BlockKind k) {
            BlockKind old = super.put(p, k);
            if (old != k) {
                if (old != null) counts[old.ordinal()]--;
                counts[k.ordinal()]++;
                version++;
            }
            return old;
        }
        @Override public BlockKind remove(Object p) {
            BlockKind old = super.remove(p);
            if (old != null) {
                counts[old.ordinal()]--;
                version++;
            }
            return old;
        }
        @Override protected boolean removeEldestEntry(Map.Entry<BlockPos, BlockKind> eldest) {
            if (size() <= MAX_BLOCKS) return false;
            counts[eldest.getValue().ordinal()]--;
            version++;
            return true;
        }
        int count(BlockKind k) { return counts[k.ordinal()]; }
    }
    private long lastUpdate = Long.MIN_VALUE;
    /** Block ids this clone has learned hurt (magma, infection blocks...). */
    private java.util.function.Predicate<String> harmful = id -> false;
    /** Blocks the clone has never examined but could obtain (see Discovery). */
    private java.util.function.BiPredicate<BlockState, BlockPos> unknown = (st, pos) -> false;
    /** Things newly noticed (entities coming into view, interesting blocks); used to judge how well looking around works. */
    public int discoveries;

    public Perception(ServerPlayer self) {
        this.self = self;
    }

    /** Arrows / tridents lying around that a player could pick up. */
    public static boolean isRetrievable(Entity e) {
        return e instanceof net.minecraft.world.entity.projectile.AbstractArrow a
                && a.pickup == net.minecraft.world.entity.projectile.AbstractArrow.Pickup.ALLOWED
                && (a.getDeltaMovement().lengthSqr() < 0.25 || a.tickCount > 60);
    }

    /** Registry names as strings: asked thousands of times a tick, and registries are frozen before a world runs. */
    private static final Map<net.minecraft.world.entity.EntityType<?>, String> TYPE_IDS = new java.util.concurrent.ConcurrentHashMap<>();
    private static final Map<net.minecraft.world.level.block.Block, String> BLOCK_IDS = new java.util.concurrent.ConcurrentHashMap<>();

    public static String typeId(Entity e) {
        return TYPE_IDS.computeIfAbsent(e.getType(), t -> {
            var key = net.minecraftforge.registries.ForgeRegistries.ENTITY_TYPES.getKey(t);
            return key == null ? "unknown" : key.toString();
        });
    }

    // ------------------------------------------------------------------ update

    public void update(long now) {
        lastUpdate = now;
        ownThreats.tick = othersThreats.tick = Long.MIN_VALUE;
        visible.clear();
        visibleOthers.clear();
        double range = maxRange();
        Level level = self.level();
        Vec3 eye = self.getEyePosition();
        double range2 = range * range;
        // (nothing further than the view range can pass canSee: those are left out before sorting)
        long pe = Prof.t();
        // within NEAR blocks every tick; the whole view range only every FAR_EVERY looks (a look is every 4 ticks): the big box is what costs
        // (what lies further out is a few ticks late in turning up; the entities themselves are read live)
        boolean full = range <= NEAR || updates++ % FAR_EVERY == 0;
        double reach = full ? range : NEAR;
        java.util.function.Predicate<Entity> wanted = e -> e.isAlive() && !e.isSpectator()
                && (e instanceof LivingEntity || e instanceof ItemEntity || e instanceof PrimedTnt || e instanceof net.minecraft.world.entity.AreaEffectCloud
                || isRetrievable(e));
        candidates.clear();
        friends.clear();
        crowd = level.players().size() > 24 && !com.rlclones.clone.ClonePlayer.playersFight();
        if (full) farSeen.clear();
        for (Entity e : level.getEntities(self, self.getBoundingBox().inflate(reach), wanted)) {
            var geometry = EntityGeometry.sample(e);
            double centerDistance = geometry.center().distanceToSqr(eye);
            if (centerDistance <= reach * reach) {
                offerInView(e, eye, geometry);
                if (full && centerDistance > NEAR * NEAR) {
                    farSeen.add(e);
                }
            }
        }
        if (!full) {
            for (Entity e : farSeen) {
                var geometry = EntityGeometry.sample(e);
                double distance2 = geometry.center().distanceToSqr(eye);
                if (e.isAlive() && e.level() == level && distance2 > NEAR * NEAR && distance2 <= range2) {
                    offerInView(e, eye, geometry);
                }
            }
        }
        friends.sort();
        for (int i = 0; i < friends.size(); i++) {
            candidates.offer(friends.get(i), friends.get(i).distanceToSqr(eye));
        }
        friends.clear();
        candidates.sort();
        Prof.add(Prof.P_ENTITIES, pe);
        long pv = Prof.t();
        for (int i = 0; i < candidates.size(); i++) {
            Entity e = candidates.get(i);
            if (!canSee(e, range)) {
                continue;
            }
            Seen s = memory.get(e.getId());
            if (s == null || s.entity != e) {
                s = new Seen(e, now);
                memory.put(e.getId(), s);
                discoveries++;
            } else {
                if (!s.visible && now - s.lastSeen > 20) {
                    discoveries++; // lost sight of it a while ago and found it again
                }
                s.prevPos = s.pos;
                s.prevSeen = s.lastSeen;
                s.pos = e.position();
                s.lastSeen = now;
            }
            s.visible = true;
            visible.add(s);
            if (!(e instanceof net.minecraft.world.entity.player.Player)) {
                visibleOthers.add(s);
            }
        }
        candidates.clear();
        others.clear();
        for (var it = memory.values().iterator(); it.hasNext(); ) {
            Seen s = it.next();
            if (s.lastSeen != now) {
                s.visible = false;
                if (now - s.lastSeen > MEMORY_TICKS || now - s.lastSeen > 20 && s.entity.isRemoved()) {
                    it.remove();
                    continue;
                }
            }
            if (!(s.entity instanceof net.minecraft.world.entity.player.Player)) {
                others.add(s);
            }
        }
        if (now % 40 == 0) {
            lines.values().removeIf(l -> now - l.at > LINE_TTL);
        }
        Prof.add(Prof.P_VISION, pv);
        long pb = Prof.t();
        // both every 8 ticks, by the time since the last one (not by the tick number: a look comes when (now + id) is a multiple of 4, so
        // "now & 7 == id & 7" never came true for a clone with an odd id, and it never looked for the ores next to it)
        if (((now / 4) & 1) == 0 || now - lastBlockScan >= 8) { // (every other look of four ticks as before; the time rule is for a clone that looks every eight)
            lastBlockScan = now;
            scanBlocks();
        }
        if (now - lastOreScan >= 8) {
            lastOreScan = now;
            scanNearOres();
        }
        Prof.add(Prof.P_BLOCKS, pb);
    }

    private static final double[] LIGHT_FACTORS = new double[16];
    static {for(int i=0;i<LIGHT_FACTORS.length;i++)LIGHT_FACTORS[i]=0.35+0.65*Math.pow(i/15.0,0.7);}

    /** Reject off-screen candidates before the bounded LOS budget; keep farSeen unfiltered
     * so turning the head still finds distant entities between full queries. */
    private void offerInView(Entity e, Vec3 eye, EntityGeometry.Sample geometry) {
        Vec3 center = geometry.center();
        double radius = geometry.radius();
        if (inFov(eye, center, radius, eye.distanceTo(center))) {
            (crowd && e instanceof com.rlclones.clone.ClonePlayer ? friends : candidates).offer(e, e.distanceToSqr(eye));
        }
    }

    /** In a big crowd the nearest few of our own are looked at, no more: they used up the whole budget of looks, and a monster behind them went unseen. */
    private final NearestCandidates<Entity> friends = new NearestCandidates<>(16);
    private boolean crowd;

    private static final double NEAR = 24.0;
    private static final int FAR_EVERY = 2;
    private int updates;
    private long lastBlockScan = Long.MIN_VALUE / 2, lastOreScan = Long.MIN_VALUE / 2;
    /** What the last full-range look found beyond NEAR blocks. */
    private final List<Entity> farSeen = new java.util.ArrayList<>();

    /** An answer to "is there a clear line?", good while neither the clone's eye nor the entity has moved (items on the ground, sleepers, a clone mining). */
    private record Line(Vec3 eye, Vec3 pos, long at, boolean clear) {
    }

    private static final int LINE_TTL = 4;
    private final Int2ObjectOpenHashMap<Line> lines = new Int2ObjectOpenHashMap<>();

    // ------------------------------------------------------------------ vision checks

    public double maxRange() {
        if (self.hasEffect(MobEffects.BLINDNESS)) {
            return 5.0;
        }
        if (self.hasEffect(MobEffects.DARKNESS)) {
            return 10.0;
        }
        return Config.get(Config.VIEW_DISTANCE, 128.0);
    }

    /** Instant check: can this clone see the entity right now? */
    public boolean canSee(Entity e) {
        return canSee(e, maxRange());
    }

    private boolean canSee(Entity e, double range) {
        if (e == self || e.isRemoved() || e.isSpectator() || e.level() != self.level()) {
            return false;
        }
        Vec3 eye = self.getEyePosition();
        var geometry = EntityGeometry.sample(e);
        AABB bb = geometry.box();
        Vec3 center = geometry.center();
        double dist = eye.distanceTo(center);
        if (dist > range * lightFactor(e)) {
            return false;
        }
        if (e.isInvisibleTo(self) && !(e instanceof LivingEntity le && wearsSomething(le))) {
            return false;
        }
        double radius = geometry.radius();
        if (!inFov(eye, center, radius, dist)) {
            return false;
        }
        if (bb.contains(eye)) {
            return true;
        }
        long gt = self.level().getGameTime();
        Line l = lines.get(e.getId());
        if (l != null && gt - l.at() < LINE_TTL && l.eye().equals(eye) && l.pos().equals(e.position())) {
            return l.clear();
        }
        boolean clear = clearLine(eye, e.getEyePosition()) || clearLine(eye, center) || clearLine(eye, new Vec3(center.x, bb.minY + 0.1, center.z));
        lines.put(e.getId(), new Line(eye, e.position(), gt, clear));
        return clear;
    }

    /** Human-readable breakdown of the vision check (for debugging and test diagnostics). */
    public String explain(Entity e) {
        Vec3 eye = self.getEyePosition();
        AABB bb = e.getBoundingBox();
        Vec3 c = bb.getCenter();
        double dist = eye.distanceTo(c);
        double radius = Math.max(bb.getXsize(), bb.getYsize()) * 0.5;
        BlockHitResult hit = Sight.clip(self.level(), eye, c, ClipContext.Block.VISUAL, self);
        String blocker = hit.getType() == HitResult.Type.MISS ? "none" : hit.getBlockPos().toShortString() + "=" + self.level().getBlockState(hit.getBlockPos());
        return String.format(java.util.Locale.ROOT,
                "eye=(%.2f,%.2f,%.2f) yaw=%.1f head=%.1f pitch=%.1f target=(%.2f,%.2f,%.2f) dist=%.2f range=%.1f light=%.2f invisible=%s fov=%s los=%s/%s/%s blocker=%s",
                eye.x, eye.y, eye.z, self.getYRot(), self.getYHeadRot(), self.getXRot(), c.x, c.y, c.z, dist, maxRange(), lightFactor(e),
                e.isInvisibleTo(self), inFov(eye, c, radius, dist), clearLine(eye, e.getEyePosition()), clearLine(eye, c),
                clearLine(eye, new Vec3(c.x, bb.minY + 0.1, c.z)), blocker);
    }

    private static boolean wearsSomething(LivingEntity le) {
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            if (!le.getItemBySlot(slot).isEmpty()) {
                return true;
            }
        }
        return false;
    }

    private double lightFactor(Entity e) {
        if (!Config.get(Config.DARKNESS_LIMITS_VISION, true) || self.hasEffect(MobEffects.NIGHT_VISION)
                || e.isCurrentlyGlowing() || e.isOnFire()) {
            return 1.0;
        }
        int light = self.level().getMaxLocalRawBrightness(e.blockPosition());
        return light>=0&&light<LIGHT_FACTORS.length?LIGHT_FACTORS[light]:0.35+0.65*Math.pow(light/15.0,0.7);
    }

    public boolean inFov(Vec3 eye, Vec3 point, double radius, double dist) {
        double dx = point.x - eye.x;
        double dy = point.y - eye.y;
        double dz = point.z - eye.z;
        double horiz = Math.sqrt(dx * dx + dz * dz);
        float yawTo = (float) Math.toDegrees(Mth.atan2(dz, dx)) - 90.0F;
        float pitchTo = (float) -Math.toDegrees(Mth.atan2(dy, horiz));
        double slack = Math.toDegrees(Math.atan2(radius, Math.max(0.2, dist)));
        float yawDiff = Mth.degreesDifferenceAbs(self.getYHeadRot(), yawTo);
        float pitchDiff = Math.abs(pitchTo - self.getXRot());
        double hf = Config.get(Config.FOV_HORIZONTAL, 102.0) * 0.5;
        double vf = Config.get(Config.FOV_VERTICAL, 70.0) * 0.5;
        return yawDiff <= hf + slack && pitchDiff <= vf + slack;
    }

    public boolean clearLine(Vec3 from, Vec3 to) {
        return Sight.clip(self.level(), from, to, ClipContext.Block.VISUAL, self).getType() == HitResult.Type.MISS;
    }

    // ------------------------------------------------------------------ blocks

    /**
     * Underground, an ore showing in the wall of the cave or tunnel is plain to see for anyone looking that way: ten random rays a few times a
     * second miss most of them. Ores within 6 blocks, in front of us (the field of view), with an open face and a clear line, are noticed.
     */
    private void scanNearOres() {
        Level level = self.level();
        BlockPos c = self.blockPosition();
        if (level.getBrightness(net.minecraft.world.level.LightLayer.SKY, c) >= 8) {
            return; // out in the open: the rays do well enough
        }

        Vec3 eye = self.getEyePosition();
        Vec3 look = self.getViewVector(1.0F);
        for (BlockPos p : com.rlclones.ai.util.TerrainSections.positions(level, c.offset(-6, -4, -6), c.offset(6, 4, 6), com.rlclones.ai.util.TerrainSections.Target.ORE)) {
            if (blocks.containsKey(p) || !level.getBlockState(p).is(Tags.Blocks.ORES)) {
                continue;
            }
            Vec3 to = Vec3.atCenterOf(p).subtract(eye);
            if (to.lengthSqr() > 1.0e-4 && to.normalize().dot(look) < 0.5) {
                continue; // behind or beside us
            }
            boolean open = false;
            for (net.minecraft.core.Direction d : net.minecraft.core.Direction.values()) {
                open |= !level.getBlockState(p.relative(d)).canOcclude();
            }
            if (!open) {
                continue;
            }
            BlockHitResult hit = Sight.clip(level, eye, Vec3.atCenterOf(p), ClipContext.Block.OUTLINE, self);
            if (hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(p)) {
                noteBlock(p);
                oresNoticed++;
            }
        }
    }

    /** Ores noticed by the close-range look (diagnostics, tests). */
    public int oresNoticed;

    private void scanBlocks() {
        Level level = self.level();
        Vec3 eye = self.getEyePosition();
        double hf = Config.get(Config.FOV_HORIZONTAL, 102.0) * 0.5;
        double vf = Config.get(Config.FOV_VERTICAL, 70.0) * 0.5;
        for (int i = 0; i < 10; i++) {
            float yaw = self.getYHeadRot() + (i == 0 ? 0f : (float) ((self.getRandom().nextDouble() * 2 - 1) * hf));
            float pitch = Mth.clamp(self.getXRot() + (i == 0 ? 0f : (float) ((self.getRandom().nextDouble() * 2 - 1) * vf)), -90f, 90f);
            Vec3 dir = Vec3.directionFromRotation(pitch, yaw);
            BlockHitResult hit = Sight.clip(level, eye, eye.add(dir.scale(24)), ClipContext.Block.OUTLINE, self);
            if (hit.getType() != HitResult.Type.BLOCK) {
                continue;
            }
            BlockPos pos = hit.getBlockPos().immutable();
            BlockKind kind = kindOf(pos);
            if (kind == BlockKind.STONE && !blocks.containsKey(pos) && !diggable.test(pos)) {
                continue;
            }
            if (kind != null && !blocks.containsKey(pos) && (kind == BlockKind.STONE || kind == BlockKind.UNKNOWN || kind == BlockKind.WOOD || kind == BlockKind.FOOD)
                    && count(kind) >= (kind == BlockKind.UNKNOWN ? 12 : 8)) {
                continue; // plenty of those remembered already
            }
            if (kind != null) {
                if (blocks.put(pos, kind) == null) {
                    discoveries++;
                }
            }
        }
        peripheralOres(level);
    }

    /**
     * What is beside us is seen too, not only what is in front: every few ticks the ores within three blocks that show a face to the air are noted, whatever
     * way the clone looks (down a tunnel the walls beside it are out of the frame of the random looks). ponytail: 7x7x4 blocks every 8 ticks.
     */
    private void peripheralOres(Level level) {
        if (((level.getGameTime() + self.getId()) & 7) != 0 || !self.onGround()) {
            return;
        }
        BlockPos c = self.blockPosition();
        for (BlockPos p : com.rlclones.ai.util.TerrainSections.positions(level, c.offset(-3, -1, -3), c.offset(3, 2, 3), com.rlclones.ai.util.TerrainSections.Target.ORE)) {
            BlockState st = level.getBlockState(p);
            if (!st.is(Tags.Blocks.ORES) || blocks.containsKey(p)) {
                continue;
            }
            for (Direction d : Direction.values()) {
                if (level.getBlockState(p.relative(d)).isAir()) {
                    if (blocks.put(p.immutable(), BlockKind.ORE) == null) {
                        discoveries++;
                    }
                    break;
                }
            }
        }
    }

    /** Like {@link #classify(BlockState)}, but logs only count when they belong to a natural tree (not a house wall). */
    public static BlockKind classify(Level level, BlockPos pos) {
        BlockKind kind = classify(level.getBlockState(pos));
        if (kind == BlockKind.LOG && !isTreeLogOnce(level, pos)) {
            return BlockKind.WOOD; // a log that is part of something built
        }
        return kind;
    }

    private static long treeTick = Long.MIN_VALUE,treeGeneration=Long.MIN_VALUE;
    private static Level treeLevel;
    private static final it.unimi.dsi.fastutil.longs.Long2BooleanOpenHashMap TREE_LOGS = new it.unimi.dsi.fastutil.longs.Long2BooleanOpenHashMap();

    /** The same log is looked at by every clone in a grove, every time: worked out once a tick (it depends on the world only, not on who asks). */
    private static boolean isTreeLogOnce(Level level, BlockPos pos) {
        long gt = level.getGameTime();
        if (gt != treeTick || level != treeLevel||treeGeneration!=CLASSIFICATION_GENERATION.get()) {
            treeGeneration=CLASSIFICATION_GENERATION.get();
            TREE_LOGS.clear();
            treeTick = gt;
            treeLevel = level;
        }
        long key = pos.asLong();
        if (TREE_LOGS.containsKey(key)) {
            return TREE_LOGS.get(key);
        }
        boolean r = isTreeLog(level, pos);
        TREE_LOGS.put(key, r);
        return r;
    }

    private static boolean isTreeLog(Level level, BlockPos pos) {
        BlockPos top = pos; // the crown sits on top of the trunk: a low log of a tall trunk is a tree log too
        while (top.getY() - pos.getY() < 32 && level.getBlockState(top.above()).is(BlockTags.LOGS)) {
            top = top.above();
        }
        BlockPos min=pos.offset(-2,0,-2),max=top.offset(2,5,2);
        Boolean indexed=com.rlclones.ai.util.TerrainSections.naturalLeavesInLoadedBox(level,min,max);
        if(indexed!=null)return indexed;
        for (BlockPos p : BlockPos.betweenClosed(min,max)) {
            BlockState s = level.getBlockState(p);
            if (s.getBlock() instanceof LeavesBlock && s.hasProperty(LeavesBlock.PERSISTENT) && !s.getValue(LeavesBlock.PERSISTENT)) {
                return true;
            }
        }
        return false;
    }

    /** Food growing or stored in the open: a ripe crop, a ripe sweet berry bush, a melon, a hay bale (villages, wild patches). */
    public static boolean isWildFood(BlockState st) {
        var b = st.getBlock();
        return b instanceof net.minecraft.world.level.block.CropBlock c && c.isMaxAge(st)
                || b == net.minecraft.world.level.block.Blocks.SWEET_BERRY_BUSH && st.getValue(net.minecraft.world.level.block.SweetBerryBushBlock.AGE) >= 2
                || b == net.minecraft.world.level.block.Blocks.MELON || b == net.minecraft.world.level.block.Blocks.HAY_BLOCK;
    }

    private static final java.util.concurrent.atomic.AtomicLong CLASSIFICATION_GENERATION=new java.util.concurrent.atomic.AtomicLong();
    private static final class KindCache {long generation=-1,hits,misses;final java.util.IdentityHashMap<BlockState,java.util.Optional<BlockKind>> values=new java.util.IdentityHashMap<>();}
    private static final ThreadLocal<KindCache> KINDS=ThreadLocal.withInitial(KindCache::new);
    public static void invalidateClassifications(){CLASSIFICATION_GENERATION.incrementAndGet();com.rlclones.ai.util.QuietBlocks.clear();com.rlclones.ai.util.TerrainSections.invalidate();}
    public static long classificationHits(){return KINDS.get().hits;}
    public static long classificationMisses(){return KINDS.get().misses;}
    /** Reuse immutable state classifications; position-dependent trees, hazards and discoveries remain live. */
    public static BlockKind classify(BlockState state){
        KindCache cache=KINDS.get();long generation=CLASSIFICATION_GENERATION.get();if(cache.generation!=generation){cache.values.clear();cache.generation=generation;}
        var known=cache.values.get(state);if(known!=null){cache.hits++;return known.orElse(null);}
        BlockKind result=classifyUncached(state);if(cache.values.size()>=512)cache.values.clear();cache.values.put(state,java.util.Optional.ofNullable(result));cache.misses++;return result;
    }
    public static BlockKind classifyUncached(BlockState state) {
        if (state.is(net.minecraft.world.level.block.Blocks.CRAFTING_TABLE)) {
            return BlockKind.TABLE;
        }
        if (state.getBlock() instanceof net.minecraft.world.level.block.AbstractFurnaceBlock) {
            return BlockKind.FURNACE;
        }
        if (state.is(BlockTags.LOGS)) {
            return BlockKind.LOG;
        }
        if (state.is(Tags.Blocks.ORES)) {
            return BlockKind.ORE;
        }
        if (state.getBlock() instanceof net.minecraft.world.level.block.ChestBlock
                || state.getBlock() instanceof net.minecraft.world.level.block.BarrelBlock) {
            return BlockKind.CHEST;
        }
        if (state.getBlock() instanceof net.minecraft.world.level.block.BrewingStandBlock) {
            return BlockKind.BREWING;
        }
        if (state.is(BlockTags.BASE_STONE_OVERWORLD) || state.is(Tags.Blocks.COBBLESTONE)) {
            return BlockKind.STONE;
        }
        if (isWildFood(state) && !state.is(net.minecraft.world.level.block.Blocks.HAY_BLOCK)) { // (a hay bale stays an unknown block: Discovery mines and learns it)
            return BlockKind.FOOD;
        }
        if (state.is(BlockTags.PLANKS)) {
            return BlockKind.WOOD;
        }
        return null;
    }

    /**
     * Look over the ground around for blocks already known to hurt (in view and with a clear line to their top face,
     * like a player scanning the floor after stepping on magma).
     */
    public void scanForHarmful(int radius) {
        Level level = self.level();
        Vec3 eye = self.getEyePosition();
        BlockPos feet = self.blockPosition();
        if (new com.rlclones.ai.util.SectionPresence(level, feet.offset(-radius, -3, -radius), feet.offset(radius, 2, radius),
                st -> !st.isAir() && harmful.test(blockId(st))).none()) {
            return;
        }
        BlockState harmless = null;
        for (BlockPos p : BlockPos.betweenClosed(feet.offset(-radius, -3, -radius), feet.offset(radius, 2, radius))) {
            BlockState st = level.getBlockState(p);
            if (st == harmless || st.isAir()) {
                continue;
            }
            if (!harmful.test(blockId(st))) {
                harmless = st; // (the next one is mostly more of the same)
                continue;
            }
            Vec3 top = new Vec3(p.getX() + 0.5, p.getY() + 1.0, p.getZ() + 0.5);
            double dist = eye.distanceTo(top);
            if (!inFov(eye, top, 0.5, dist) && !p.equals(self.getOnPos())) {
                continue;
            }
            BlockHitResult hit = Sight.clip(level, eye, top.add(0, -0.05, 0), ClipContext.Block.OUTLINE, self);
            if (hit.getType() == HitResult.Type.MISS || hit.getBlockPos().equals(p)) {
                blocks.put(p.immutable(), BlockKind.HARMFUL);
            }
        }
    }

    public void setHarmful(java.util.function.Predicate<String> harmful) {
        this.harmful = harmful;
    }

    public static String blockId(BlockState state) {
        return BLOCK_IDS.computeIfAbsent(state.getBlock(), b -> String.valueOf(net.minecraftforge.registries.ForgeRegistries.BLOCKS.getKey(b)));
    }

    public void setUnknown(java.util.function.BiPredicate<BlockState, BlockPos> unknown) {
        this.unknown = unknown;
    }

    /** Stone worth remembering: only where it can safely be dug (not the thin floor over a drop). */
    private java.util.function.Predicate<BlockPos> diggable = pos -> true;

    public void setDiggable(java.util.function.Predicate<BlockPos> diggable) {
        this.diggable = diggable;
    }

    private int count(BlockKind kind) {
        return blocks.count(kind);
    }

    /** What this clone makes of the block at {@code pos} (its own harmful / unknown knowledge included). */
    public BlockKind kindAt(BlockPos pos) {
        return kindOf(pos);
    }

    private BlockKind kindOf(BlockPos pos) {
        BlockState state = self.level().getBlockState(pos);
        if (!state.isAir() && harmful.test(blockId(state))) {
            return BlockKind.HARMFUL;
        }
        BlockKind k = classify(self.level(), pos);
        if (k == null && !state.isAir() && unknown.test(state, pos)) {
            return BlockKind.UNKNOWN;
        }
        return k;
    }

    private static final class ThreatCache {
        long tick = Long.MIN_VALUE;
        Entity agent;
        final it.unimi.dsi.fastutil.doubles.Double2ObjectOpenHashMap<List<Seen>> byRadius = new it.unimi.dsi.fastutil.doubles.Double2ObjectOpenHashMap<>();
    }

    /** Our own threats apart from those of the agents we watch: looking at a neighbour's must not throw ours away. */
    private final ThreatCache ownThreats = new ThreatCache(), othersThreats = new ThreatCache();

    /** Threat lists already worked out this tick (same agent, same radius). */
    @javax.annotation.Nullable
    public List<Seen> cachedThreats(Entity agent, long now, double radius) {
        ThreatCache c = agent == self ? ownThreats : othersThreats;
        return now == c.tick && agent == c.agent ? c.byRadius.get(radius) : null;
    }

    public void cacheThreats(Entity agent, long now, double radius, List<Seen> list) {
        ThreatCache c = agent == self ? ownThreats : othersThreats;
        if (now != c.tick || agent != c.agent) {
            c.byRadius.clear();
            c.tick = now;
            c.agent = agent;
        }
        c.byRadius.put(radius, list);
    }

    /** Ores joined to {@code from} (corners count), within 5 blocks of it, at most 16: remembered whether they were seen or not. */
    public void noteVein(BlockPos from) {
        java.util.ArrayDeque<BlockPos> todo = new java.util.ArrayDeque<>();
        java.util.Set<BlockPos> seen = new java.util.HashSet<>();
        todo.add(from.immutable());
        seen.add(from.immutable());
        int found = 0;
        while (!todo.isEmpty() && found < 16) {
            BlockPos c = todo.poll();
            for (BlockPos n : BlockPos.betweenClosed(c.offset(-1, -1, -1), c.offset(1, 1, 1))) {
                if (Math.abs(n.getX() - from.getX()) > 5 || Math.abs(n.getY() - from.getY()) > 5 || Math.abs(n.getZ() - from.getZ()) > 5) {
                    continue;
                }
                BlockPos k = n.immutable();
                if (seen.add(k) && classify(self.level().getBlockState(k)) == BlockKind.ORE) {
                    blocks.put(k, BlockKind.ORE);
                    todo.add(k);
                    found++;
                }
            }
        }
    }

    /** Remember a block the clone is looking at directly (e.g. the block it just mined next to). */
    public void noteBlock(BlockPos pos) {
        BlockKind kind = kindOf(pos);
        if (kind != null) {
            blocks.put(pos.immutable(), kind);
        } else {
            blocks.remove(pos);
        }
    }

    /**
     * The clone heard this entity at {@code pos} (it may be behind it or behind a wall). Like a player it now knows
     * roughly where it is, but it is not "visible" until it actually comes into view.
     */
    public Seen hear(Entity e, Vec3 pos, long now) {
        Seen s = memory.get(e.getId());
        if (s == null || s.entity != e) {
            others.remove(s);
            s = new Seen(e, now);
            s.pos = pos;
            s.prevPos = pos;
            memory.put(e.getId(), s);
            if (!(e instanceof net.minecraft.world.entity.player.Player)) {
                others.add(s);
            }
        } else if (!s.visible) {
            s.prevPos = pos;
            s.prevSeen = now;
            s.pos = pos;
            s.lastSeen = now;
        }
        s.heardAt = now;
        return s;
    }

    public void forgetBlock(BlockPos pos) {
        blocks.remove(pos);
    }

    /** Reuse known search results; never share personal discoveries with other clones. */
    public List<BlockPos> knownBlocks(BlockKind kind) {
        if (indexedVersion != blocks.version) {
            blockIndex.clear();
            blocks.forEach((pos, k) -> blockIndex.computeIfAbsent(k, ignored -> new ArrayList<>()).add(pos));
            blockIndex.replaceAll((k, positions) -> List.copyOf(positions));
            indexedVersion = blocks.version;
        }
        return blockIndex.getOrDefault(kind, List.of());
    }

    public Map<BlockPos, BlockKind> blocks() {
        return Collections.unmodifiableMap(blocks);
    }

    // ------------------------------------------------------------------ queries

    public List<Seen> visible() {
        return visible;
    }

    /** Everything in view except players and clones, nearest first. */
    public List<Seen> visibleOthers() {
        return visibleOthers;
    }

    public Collection<Seen> remembered() {
        return memory.values();
    }

    /** Everything remembered except players and clones. */
    public Collection<Seen> rememberedOthers() {
        return others;
    }

    public Seen get(Entity e) {
        Seen s = memory.get(e.getId());
        return s != null && s.entity == e ? s : null;
    }

    public boolean isVisible(Entity e) {
        Seen s = get(e);
        return s != null && s.visible;
    }

    public long lastUpdate() {
        return lastUpdate;
    }
}
