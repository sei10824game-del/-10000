package com.rlclones.clone;

import com.mojang.authlib.GameProfile;
import com.rlclones.Config;
import com.rlclones.RLClones;
import com.rlclones.ai.brain.Brain;
import com.rlclones.ai.observe.AgentEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.ForgeEventFactory;

import javax.annotation.Nullable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Server-side owner of all clones: summoning (Z / spawn egg), the global link switch (X), the respawn
 * switch (P), vanilla-equivalent respawning, persistence of clones and their brains across restarts.
 */
public final class CloneManager {
    private static CloneManager instance;
    private static int errorCount;

    private final com.rlclones.ai.civilization.WorkBoard workBoard = new com.rlclones.ai.civilization.WorkBoard();
    public com.rlclones.ai.civilization.WorkBoard workBoard() { return workBoard; }

    private final MinecraftServer server;
    private final Map<UUID, ClonePlayer> clones = new LinkedHashMap<>();
    private final Map<UUID, Long> deadSince = new HashMap<>();
    private final Map<UUID, CloneConnection> connections = new HashMap<>();
    private Brain shared;
    private long ticks;
    private boolean restored;

    private CloneManager(MinecraftServer server) {
        this.server = server;
    }

    public static CloneManager get(MinecraftServer server) {
        if (instance == null || instance.server != server) {
            instance = new CloneManager(server);
        }
        return instance;
    }

    @Nullable
    public static CloneManager peek() {
        return instance;
    }

    /** G key: every clone and player against everybody else. */
    private boolean battleRoyale;

    public static boolean battleRoyaleOn() {
        return instance != null && instance.battleRoyale;
    }

    public boolean isBattleRoyale() {
        return battleRoyale;
    }

    public void setBattleRoyale(boolean on) {
        battleRoyale = on;
    }

    // ------------------------------------------------------------------ breeding (N key)

    /** Clones born so far (diagnostics, tests). */
    public int births;
    /** Game time each parent (and newborn) last bred or was born: no breeding again before {@link com.rlclones.ai.Breeding#COOLDOWN} passes. */
    private final java.util.Map<UUID, Long> bredAt = new java.util.HashMap<>();

    private long famineAt = Long.MIN_VALUE;
    private boolean famine;

    /** A quarter of the clones (at least 5) are hungry with nothing to eat: no breeding, and the hungry spread out to find food. Checked every 100 ticks. */
    public boolean famine(long now) {
        if (now - famineAt >= 100) {
            famineAt = now;
            int hungry = 0;
            for (ClonePlayer c : clones()) {
                hungry += !c.isCreative() && c.getFoodData().getFoodLevel() < 8 && com.rlclones.ai.FoodAid.foodItems(c) == 0 ? 1 : 0;
            }
            famine = hungry >= 5 && hungry * 4 >= clones().size();
        }
        return famine;
    }

    private record BreedingGroup(UUID settlement, UUID roaming, net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dimension, String team) {}
    private final Map<BreedingGroup, Float> breedingPriorities = new HashMap<>();
    private long breedingSnapshotAt = Long.MIN_VALUE;

    public static float localBreedingPriority(int population, int hungry, long foodItems) {
        return com.rlclones.ai.BreedingPolicy.localPriority(population, hungry, foodItems);
    }

    /** Verified settlements share a snapshot; unaffiliated clones use nearby same-team peers. */
    public float breedingPriority(ClonePlayer self) {
        long now = server.overworld().getGameTime();
        if (breedingSnapshotAt == Long.MIN_VALUE || now < breedingSnapshotAt || now - breedingSnapshotAt >= 100) {
            breedingSnapshotAt = now;
            breedingPriorities.clear();
        }
        Bases data = Bases.get(server);
        Bases.Base home = data.homeOf(self);
        if (home != null && home.dimension != self.level().dimension()) home = null;
        BreedingGroup key = new BreedingGroup(home == null ? null : home.settlementId,
                home == null ? self.getUUID() : null, self.level().dimension(), self.cloneTeam());
        Float cached = breedingPriorities.get(key);
        if (cached != null) return cached;
        Iterable<ClonePlayer> nearby = home != null ? clones.values() :
                self.serverLevel().getEntitiesOfClass(ClonePlayer.class, self.getBoundingBox().inflate(64));
        int population = 0, hungry = 0;
        long food = 0;
        for (ClonePlayer c : nearby) {
            if (!c.isAlive() || c.isRemoved() || c.isCreative() || c.isSpectator()
                    || c.level() != self.level() || !self.cloneTeam().equals(c.cloneTeam())) continue;
            if (home != null ? data.homeOf(c) != home : c.distanceToSqr(self) > 64 * 64) continue;
            int reserve = com.rlclones.ai.FoodAid.foodItems(c);
            population++;
            food += reserve;
            if (c.getFoodData().getFoodLevel() < 8 && reserve == 0) hungry++;
        }
        float priority = localBreedingPriority(population, hungry, food);
        breedingPriorities.put(key, priority);
        return priority;
    }

    public boolean coolingDown(net.minecraft.world.entity.player.Player p) {
        Long t = bredAt.get(p.getUUID());
        return t != null && p.level().getGameTime() - t < com.rlclones.ai.Breeding.COOLDOWN;
    }

    /**
     * Two parents - clones, or a player and a clone - with full stomachs and food to spare give most of their food
     * gauge to make a new clone that knows everything both of them knew. Returns the child, or null.
     */
    @Nullable
    public ClonePlayer breed(net.minecraft.world.entity.player.Player a, net.minecraft.world.entity.player.Player b) {
        if (!isBreeding() || battleRoyaleOn() || clones.size() >= Config.cloneLimit() || a == b || !com.rlclones.ai.Breeding.eligible(a) || !com.rlclones.ai.Breeding.eligible(b)
                || a.level() != b.level() || a.distanceTo(b) > 4.0 || !(a.level() instanceof ServerLevel level)) {
            return null;
        }
        ClonePlayer ca = a instanceof ClonePlayer x ? x : null;
        ClonePlayer cb = b instanceof ClonePlayer x ? x : null;
        if (!CloneMobs.compatible(a, b)
                || (ca != null && breedingPriority(ca) <= 0)
                || (cb != null && breedingPriority(cb) <= 0)
                || (ca != null && cb != null && !com.rlclones.ai.Senses.isAllyOf(ca, cb))
                || a.getHealth() < a.getMaxHealth() * .75f || b.getHealth() < b.getMaxHealth() * .75f) {
            return null;
        }
        List<Brain> brains = new ArrayList<>();
        if (ca != null && ca.getCloneBrain() != null) {
            brains.add(ca.getCloneBrain());
        }
        if (cb != null && cb.getCloneBrain() != null) {
            brains.add(cb.getCloneBrain());
        }
        Brain inherited = brains.isEmpty() ? new Brain() : Brain.merge(brains);
        inherited.members = 1;
        String team = ca != null ? ca.cloneTeam() : cb != null ? cb.cloneTeam() : ClonePlayer.DEFAULT_TEAM;
        Vec3 mid = a.position().add(b.position()).scale(0.5);
        GameProfile looks = (ca != null ? ca : a).getGameProfile();
        ClonePlayer child = summon(null, level, mid, a.getYRot(), team, inherited, looks);
        if (child == null) {
            return null;
        }
        net.minecraft.world.entity.Mob parentBody = CloneMobs.bodyOf(a);
        if (parentBody != null) {
            if (!CloneMobs.compatible(a, b)) { // (a clone mob with a plain clone: no; undo the soul)
                remove(child, true, Component.literal("no such pair"));
                return null;
            }
            CloneMobs.birth(a, b, child, mid);
        }
        for (net.minecraft.world.entity.player.Player p : List.of(a, b, child)) {
            bredAt.put(p.getUUID(), level.getGameTime());
        }
        for (net.minecraft.world.entity.player.Player p : List.of(a, b)) {
            p.getFoodData().setFoodLevel(Math.max(0, p.getFoodData().getFoodLevel() - com.rlclones.ai.Breeding.FOOD_COST));
            p.getFoodData().setSaturation(0f);
        }
        CloneRoster r = roster();
        r.parents.put(child.getUUID(), List.of(a.getUUID(), b.getUUID()));
        UUID owner = ca != null ? r.summoners.get(ca.getUUID()) : null;
        if (owner == null && cb != null) {
            owner = r.summoners.get(cb.getUUID());
        }
        if (owner == null && !(a instanceof ClonePlayer)) {
            owner = a.getUUID();
        }
        if (owner == null && !(b instanceof ClonePlayer)) {
            owner = b.getUUID();
        }
        if (owner != null) {
            r.summoners.put(child.getUUID(), owner);
        }
        r.setDirty();
        breedingPriorities.clear();
        births++;
        broadcast(Component.translatable("rlclones.msg.born", child.getGameProfile().getName(), a.getGameProfile().getName(), b.getGameProfile().getName())
                .withStyle(ChatFormatting.LIGHT_PURPLE));
        return child;
    }

    /** Note who a clone was born of (breeding; tests). */
    /** The clone with this UUID (null = none logged in). */
    @Nullable
    public ClonePlayer byId(UUID id) {
        return clones.get(id);
    }

    public void recordParents(UUID child, UUID a, UUID b) {
        roster().parents.put(child, List.of(a, b));
        roster().setDirty();
    }

    /** Is {@code parent} one of the two {@code child} was born of? */
    public static boolean isParentOf(net.minecraft.world.entity.player.Player parent, net.minecraft.world.entity.player.Player child) {
        CloneManager m = instance;
        if (m == null || parent == null || child == null) {
            return false;
        }
        List<UUID> ps = m.roster().parents.get(child.getUUID());
        return ps != null && ps.contains(parent.getUUID());
    }

    /** N key: clones (and players) with a full stomach and food to spare make new clones together. */
    public static boolean breedingOn() {
        return instance != null && instance.isBreeding();
    }

    public boolean isBreeding() {
        return roster().breeding;
    }

    public void setBreeding(boolean on) {
        roster().breeding = on;
        roster().setDirty();
    }

    /** /rlclone chat: whether clone chat lines show up in the players' chat (clones read each other either way). */
    public static boolean chatShown() {
        return instance == null || !instance.roster().chatHidden;
    }

    public void setChatShown(boolean on) {
        roster().chatHidden = !on;
        roster().setDirty();
    }

    /** /rlclone coward: no fighting at all - clones only flee and hide from enemies. */
    public static boolean coward() {
        return instance != null && instance.roster().coward;
    }

    public void setCoward(boolean on) {
        roster().coward = on;
        roster().setDirty();
    }

    /** /rlclone flee: whether clones may run away from enemies (on by default). */
    public static boolean fleeAllowed() {
        return instance == null || !instance.roster().noFlee;
    }

    public void setFleeAllowed(boolean on) {
        roster().noFlee = !on;
        roster().setDirty();
    }

    /** Entity-type ids whose natural spawns become clone mobs. */
    public java.util.Set<String> cloneMobTypes() {
        return java.util.Collections.unmodifiableSet(roster().mobTypes);
    }

    public void setCloneMobType(String id, boolean on) {
        if (on ? roster().mobTypes.add(id) : roster().mobTypes.remove(id)) {
            roster().setDirty();
        }
    }

    public static boolean mobPeace() {
        return instance != null && instance.roster().mobPeace;
    }

    public void setMobPeace(boolean on) {
        roster().mobPeace = on;
        roster().setDirty();
    }

    /** The book of what the clones have done: the first clone to earn an advancement / to hold an item is written down (true = new). */
    public boolean recordAdvancement(String id, String who) {
        boolean fresh = roster().advancementsDone.putIfAbsent(id, who) == null;
        if (fresh) {
            roster().setDirty();
        }
        return fresh;
    }

    public boolean recordItem(String id, String who) {
        boolean fresh = roster().itemsGot.putIfAbsent(id, who) == null;
        if (fresh) {
            roster().setDirty();
        }
        return fresh;
    }

    public java.util.Map<String, String> advancementBook() {
        return java.util.Collections.unmodifiableMap(roster().advancementsDone);
    }

    public java.util.Map<String, String> itemBook() {
        return java.util.Collections.unmodifiableMap(roster().itemsGot);
    }

    public boolean isEquipment(UUID id) {
        return roster().equipment.contains(id);
    }

    public void markEquipment(UUID id) {
        roster().equipment.add(id);
        roster().setDirty();
    }

    public static boolean plainStands() {
        return instance != null && instance.roster().plainStands;
    }

    public void setPlainStands(boolean on) {
        roster().plainStands = on;
        roster().setDirty();
    }

    public static boolean equipPeace() {
        return instance != null && instance.roster().equipPeace;
    }

    public void setEquipPeace(boolean on) {
        roster().equipPeace = on;
        roster().setDirty();
    }

    /** Whether mobs summoned by a clone mob are clone mobs too (they are on the players' side either way). */
    public boolean summonedAsClone() {
        return roster().summonedAsClone;
    }

    public void setSummonedAsClone(boolean on) {
        roster().summonedAsClone = on;
        roster().setDirty();
    }

    /** The settings the screen shows: battle royale, breeding, chat, coward, flee, link, respawn, summoned mobs as clones. */
    public boolean[] switches() {
        return new boolean[]{isBattleRoyale(), isBreeding(), chatShown(), coward(), fleeAllowed(), isLinked(), isRespawnEnabled(), summonedAsClone(), mobPeace(), equipPeace(), plainStands()};
    }

    public void sendSettings(ServerPlayer to) {
        com.rlclones.network.ModNetwork.CHANNEL.send(net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> to),
                new com.rlclones.network.ModNetwork.SettingsPacket(switches(), new java.util.ArrayList<>(roster().mobTypes)));
    }

    public static void shutdown() {
        instance = null;
        AgentEvents.clear();
    }

    public static int errors() {
        return errorCount;
    }

    /** The first AI exception of the run, short (test diagnostics: the stack trace itself is only in the log). */
    public static String firstError;

    public static void reportError(ClonePlayer clone, Throwable t) {
        errorCount++;
        if (firstError == null) {
            StringBuilder sb = new StringBuilder(clone.getGameProfile().getName() + ": " + t);
            for (int i = 0; i < Math.min(8, t.getStackTrace().length); i++) {
                sb.append(" < ").append(t.getStackTrace()[i].getClassName().replaceAll("^.*\\.", "")).append('.').append(t.getStackTrace()[i].getMethodName())
                        .append(':').append(t.getStackTrace()[i].getLineNumber());
            }
            firstError = sb.toString();
        }
        if (errorCount <= 10 || errorCount % 200 == 0) {
            RLClones.LOGGER.error("Clone {} AI error (#{})", clone.getGameProfile().getName(), errorCount, t);
        }
    }

    public MinecraftServer server() {
        return server;
    }

    private CloneRoster roster() {
        return server.overworld().getDataStorage().computeIfAbsent(CloneRoster::load, CloneRoster::new, CloneRoster.NAME);
    }

    public Collection<ClonePlayer> clones() {
        return Collections.unmodifiableCollection(clones.values());
    }

    @Nullable
    public ClonePlayer byName(String name) {
        for (ClonePlayer c : clones.values()) {
            if (c.getGameProfile().getName().equalsIgnoreCase(name)) {
                return c;
            }
        }
        return null;
    }

    public boolean isClone(Entity e) {
        return e instanceof ClonePlayer c && clones.get(c.getUUID()) == c;
    }

    /** For measuring and testing: -Drlclones.pace=N keeps this pace whatever the load; -1 goes by the load on the game-test server too (its tests run at pace 1 otherwise). */
    private static final int FIXED = Integer.getInteger("rlclones.pace", 0);
    private static int pace = Math.max(1, FIXED);
    private float load;

    /** A clone at peace thinks on one tick out of this many: 1 as long as the server keeps up. */
    public static int pace() {
        return pace;
    }

    /** Tests only: the server sets it by its load. */
    public static void setPace(int ticks) {
        pace = ticks;
    }

    private void watchLoad() {
        load += (server.getAverageTickTime() - load) * 0.02f;
        if (FIXED <= 0 && ticks % 100 == 0 && (FIXED < 0 || !(server instanceof net.minecraft.gametest.framework.GameTestServer))) {
            int next = Pace.next(pace, clones.size(), load);
            if (next != pace) {
                RLClones.LOGGER.debug("{} clones, {} ms a tick: each at peace now thinks on one tick in {}", clones.size(), Math.round(load), next);
            }
            pace = next;
        }
    }

    public boolean isLinked() {
        return roster().linked;
    }

    public boolean isRespawnEnabled() {
        return roster().respawn;
    }

    // ------------------------------------------------------------------ brains on disk

    private Path brainDir() {
        return server.getWorldPath(LevelResource.ROOT).resolve("rlclones").resolve("brains");
    }

    @Nullable
    private Brain loadBrain(String name) {
        writing.join();
        Path file = brainDir().resolve(name + ".dat");
        if (!Files.isRegularFile(file)) {
            return null;
        }
        try (InputStream in = Files.newInputStream(file)) {
            return Brain.load(NbtIo.readCompressed(in));
        } catch (IOException | RuntimeException e) {
            RLClones.LOGGER.warn("Could not read clone brain {}", file, e);
            return null;
        }
    }

    private void saveBrain(String name, Brain brain) {
        writing.join();
        writeBrain(name, brain.save());
    }

    private void writeBrain(String name, net.minecraft.nbt.CompoundTag brain) {
        try {
            Path dir = brainDir();
            Files.createDirectories(dir);
            Path tmp = dir.resolve(name + ".tmp");
            try (OutputStream out = Files.newOutputStream(tmp)) {
                NbtIo.writeCompressed(brain, out);
            }
            Files.move(tmp, dir.resolve(name + ".dat"), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException | RuntimeException e) {
            RLClones.LOGGER.warn("Could not save clone brain {}", name, e);
        }
    }

    private void deleteBrain(String name) {
        writing.join();
        try {
            Files.deleteIfExists(brainDir().resolve(name + ".dat"));
        } catch (IOException ignored) {
            // stale file only
        }
    }

    private Brain sharedBrain() {
        if (shared == null) {
            shared = loadBrain("shared");
            if (shared == null) {
                shared = new Brain();
            }
        }
        return shared;
    }

    private Brain brainFor(UUID id) {
        if (isLinked()) {
            return sharedBrain();
        }
        Brain b = loadBrain(id.toString());
        return b != null ? b : new Brain();
    }

    /** Clones whose files are due since the last automatic save. */
    private final java.util.LinkedHashSet<UUID> toSave = new java.util.LinkedHashSet<>();
    /** The brain files being written away from the server thread, one after the other; done before anybody else touches a brain file. */
    private java.util.concurrent.CompletableFuture<Void> writing = java.util.concurrent.CompletableFuture.completedFuture(null);

    /**
     * The save the server makes by itself every five minutes: with 400 clones it held everybody up for over a second. Their files are written a few a tick
     * after it instead. Any other save (a command, a paused game, the end of the server) writes everything at once.
     */
    private boolean savingByItself() {
        return server.isRunning() && !server.isStopped() && server.getTickCount() > 0 && server.getTickCount() % 6000 == 0;
    }

    /** True: this clone's files are written in the next seconds; false: write them now. */
    public boolean saveLater(ClonePlayer clone) {
        if (!savingByItself() || clones.get(clone.getUUID()) != clone) {
            return false;
        }
        toSave.add(clone.getUUID());
        return true;
    }

    /** The world is being saved. */
    public void onWorldSave() {
        if (!savingByItself()) {
            saveAll();
            return;
        }
        toSave.addAll(clones.keySet());
        if (isLinked() && shared != null) {
            writeBrainLater("shared", shared);
        }
        roster().setDirty();
    }

    private void writeBrainLater(String name, Brain brain) {
        var snapshot = brain.save().copy(); // (nested arrays too: the brain goes on learning meanwhile)
        writing = writing.thenRunAsync(() -> writeBrain(name, snapshot), net.minecraft.Util.ioPool());
    }

    /** Everybody's turn comes within 20 seconds. */
    private void saveSome() {
        var it = toSave.iterator();
        for (int i = clones.size() / 400; i >= 0 && it.hasNext(); i--) {
            ClonePlayer c = clones.get(it.next());
            it.remove();
            if (c != null) {
                ((com.rlclones.mixin.PlayerSaving) server.getPlayerList()).rlclones$save(c);
                if (!isLinked()) {
                    writeBrainLater(c.getUUID().toString(), c.getCloneBrain());
                }
            }
        }
    }

    /** Only detached snapshots enter the workers. All game/learning state and final file commits remain here. */
    private void saveBrainsParallel() {
        writing.join();
        int workers=Math.min(4,Math.max(1,Runtime.getRuntime().availableProcessors()-1));
        if(workers<2||clones.size()<2){
            for(ClonePlayer c:clones.values())saveBrain(c.getUUID().toString(),c.getCloneBrain());
            return;
        }
        var pool=java.util.concurrent.Executors.newFixedThreadPool(workers);
        try {
            var it=clones.values().iterator();
            while(it.hasNext()){
                var batch=new java.util.ArrayList<ClonePlayer>(workers);
                var tasks=new java.util.ArrayList<java.util.concurrent.Future<byte[]>>(workers);
                while(it.hasNext()&&batch.size()<workers){
                    ClonePlayer c=it.next();batch.add(c);
                    try {
                        // Copy all nested NBT data, including arrays, before any worker can see it.
                        var snapshot=c.getCloneBrain().save().copy();
                        tasks.add(pool.submit(()->com.rlclones.ai.brain.BrainCompression.encode(snapshot)));
                    } catch(RuntimeException e){tasks.add(null);}
                }
                for(int i=0;i<batch.size();i++){
                    ClonePlayer c=batch.get(i);String name=c.getUUID().toString();
                    var task=tasks.get(i);
                    if(task==null){saveBrain(name,c.getCloneBrain());continue;}
                    try{
                        byte[] bytes=task.get();
                        Path dir=brainDir();Files.createDirectories(dir);
                        Path tmp=dir.resolve(name+".tmp");
                        Files.write(tmp,bytes);
                        Files.move(tmp,dir.resolve(name+".dat"),StandardCopyOption.REPLACE_EXISTING);
                    }catch(InterruptedException e){
                        Thread.currentThread().interrupt();
                        saveBrain(name,c.getCloneBrain());
                    }catch(java.util.concurrent.ExecutionException|IOException|RuntimeException e){
                        RLClones.LOGGER.warn("Parallel brain compression failed for {}; using serial save",name,e);
                        saveBrain(name,c.getCloneBrain());
                    }
                }
            }
        } finally {pool.shutdownNow();}
    }

    public void saveAll() {
        if (isLinked()) {
            if (shared != null) {
                saveBrain("shared", shared);
            }
        } else if(server.isSameThread()&&Config.get(Config.PARALLEL_BRAIN_SAVE,true)) {
            saveBrainsParallel();
        } else {
            for (ClonePlayer c : clones.values()) {
                saveBrain(c.getUUID().toString(), c.getCloneBrain());
            }
        }
        roster().setDirty();
    }

    // ------------------------------------------------------------------ summoning / login

    public boolean mayControl(ServerPlayer player) {
        return !Config.get(Config.OPS_ONLY, false) || player.hasPermissions(2);
    }

    private String nextName(CloneRoster r) {
        while (true) {
            String name = "Clone" + r.nextIndex++;
            boolean taken = server.getPlayerList().getPlayerByName(name) != null
                    || (server.getSingleplayerProfile() != null && server.getSingleplayerProfile().getName().equalsIgnoreCase(name));
            if (!taken) {
                return name;
            }
        }
    }

    @Nullable
    public ClonePlayer summon(@Nullable ServerPlayer summoner, ServerLevel level, Vec3 pos, float yaw) {
        return summon(summoner, level, pos, yaw, ClonePlayer.DEFAULT_TEAM);
    }

    /** Summon a clone for {@code team}: clones of other teams are its enemies. */
    public ClonePlayer summon(@Nullable ServerPlayer summoner, ServerLevel level, Vec3 pos, float yaw, String team) {
        return summon(summoner, level, pos, yaw, team, null, summoner == null ? null : summoner.getGameProfile());
    }

    /** {@code brain}: what the new clone knows from the start (null = a fresh one); {@code looks}: whose skin it wears. */
    public ClonePlayer summon(@Nullable ServerPlayer summoner, ServerLevel level, Vec3 pos, float yaw, String team, @Nullable Brain brain,
                              @Nullable GameProfile looks) {
        restore();
        if (clones.size() >= Config.cloneLimit()) {
            return null;
        }
        CloneRoster r = roster();
        GameProfile profile = new GameProfile(UUID.randomUUID(), nextName(r));
        if (looks != null) {
            profile.getProperties().putAll("textures", looks.getProperties().get("textures"));
        }
        ClonePlayer clone = new ClonePlayer(server, level, profile, isLinked() ? sharedBrain() : brain != null ? brain : new Brain());
        if (isLinked()) {
            sharedBrain().members++;
        }
        login(clone);
        clone.setGameMode(GameType.SURVIVAL);
        Vec3 spot = freeSpot(level, pos, clone);
        clone.teleportTo(level, spot.x, spot.y, spot.z, yaw, 0f);
        clone.setHealth(clone.getMaxHealth());
        if (summoner != null && summoner.getRespawnPosition() != null) {
            clone.setRespawnPosition(summoner.getRespawnDimension(), summoner.getRespawnPosition(), summoner.getRespawnAngle(), summoner.isRespawnForced(), false);
        }
        r.profiles.put(profile.getId(), NbtUtils.writeGameProfile(new CompoundTag(), profile));
        if (summoner != null) {
            r.summoners.put(profile.getId(), summoner.getUUID());
        }
        clone.setCloneTeam(team);
        if (!ClonePlayer.DEFAULT_TEAM.equals(clone.cloneTeam())) {
            r.teams.put(profile.getId(), clone.cloneTeam());
        }
        r.setDirty();
        return clone;
    }

    private static Vec3 freeSpot(ServerLevel level, Vec3 pos, ClonePlayer clone) {
        for (int dy = 0; dy < 4; dy++) {
            Vec3 p = pos.add(0, dy, 0);
            if (level.noCollision(clone, clone.getDimensions(clone.getPose()).makeBoundingBox(p))) {
                return p;
            }
        }
        return pos;
    }

    // ------------------------------------------------------------------ player slots

    private static java.lang.reflect.Field maxPlayersField;
    private int baseMaxPlayers = -1;

    /** PlayerList.maxPlayers: the only non-static final int field of PlayerList (mapping independent lookup). */
    private static java.lang.reflect.Field maxPlayersField() {
        if (maxPlayersField == null) {
            for (java.lang.reflect.Field f : PlayerList.class.getDeclaredFields()) {
                int mod = f.getModifiers();
                if (f.getType() == int.class && java.lang.reflect.Modifier.isFinal(mod) && !java.lang.reflect.Modifier.isStatic(mod)) {
                    f.setAccessible(true);
                    maxPlayersField = f;
                    break;
                }
            }
        }
        return maxPlayersField;
    }

    /**
     * Clones must never take the slots of real players: otherwise a world saved with many clones answers
     * "server is full" to its own owner. Raise the cap by the number of online clones.
     */
    public void updatePlayerSlots() {
        try {
            java.lang.reflect.Field f = maxPlayersField();
            if (f == null) {
                return;
            }
            PlayerList list = server.getPlayerList();
            if (baseMaxPlayers < 0) {
                baseMaxPlayers = f.getInt(list);
            }
            long cap = (long) baseMaxPlayers + clones.size();
            f.setInt(list, (int) Math.min(Integer.MAX_VALUE, cap));
        } catch (ReflectiveOperationException | RuntimeException e) {
            RLClones.LOGGER.warn("Could not adjust the player slot limit for clones", e);
        }
    }

    public int realPlayerSlots() {
        return baseMaxPlayers < 0 ? server.getPlayerList().getMaxPlayers() : baseMaxPlayers;
    }

    private void login(ClonePlayer clone) {
        CloneConnection connection = new CloneConnection();
        connections.put(clone.getUUID(), connection);
        server.getPlayerList().placeNewPlayer(connection, clone);
        connection.setOwner(clone);
        clone.showAllSkinLayers();
        clones.put(clone.getUUID(), clone);
        updatePlayerSlots();
    }

    /** Bring back every clone listed in the world save (called once the server has started). */
    public void restore() {
        if (restored) {
            return;
        }
        restored = true;
        restoreMissing();
    }

    /** Logs in every roster clone that is not currently online (position, inventory and brain come from disk). */
    public void restoreMissing() {
        CloneRoster r = roster();
        for (Map.Entry<UUID, CompoundTag> e : new ArrayList<>(r.profiles.entrySet())) {
            if (server.getPlayerList().getPlayer(e.getKey()) != null) {
                continue;
            }
            GameProfile profile = NbtUtils.readGameProfile(e.getValue());
            if (profile == null || profile.getId() == null) {
                r.profiles.remove(e.getKey());
                r.setDirty();
                continue;
            }
            try {
                ClonePlayer clone = new ClonePlayer(server, server.overworld(), profile, brainFor(profile.getId()));
                clone.setCloneTeam(r.teams.get(profile.getId()));
                login(clone);
                if (clone.isDeadOrDying()) {
                    onCloneDied(clone);
                }
            } catch (RuntimeException ex) {
                RLClones.LOGGER.error("Could not restore clone {}", profile.getName(), ex);
            }
        }
    }

    // ------------------------------------------------------------------ X / P switches

    public void setLinked(boolean on) {
        CloneRoster r = roster();
        if (r.linked == on) {
            return;
        }
        if (on) {
            List<Brain> brains = new ArrayList<>();
            for (ClonePlayer c : clones.values()) {
                brains.add(c.getCloneBrain());
            }
            shared = Brain.merge(brains);
            for (ClonePlayer c : clones.values()) {
                c.setCloneBrain(shared);
            }
            r.linked = true;
        } else {
            Brain base = sharedBrain();
            for (ClonePlayer c : clones.values()) {
                Brain copy = base.copy();
                c.setCloneBrain(copy);
                saveBrain(c.getUUID().toString(), copy);
            }
            saveBrain("shared", base);
            r.linked = false;
        }
        r.setDirty();
    }

    public void setRespawn(boolean on) {
        CloneRoster r = roster();
        r.respawn = on;
        r.setDirty();
    }

    /** Handles the Z / X / P key packets. */
    public void handleAction(ServerPlayer sender, ClientAction action) {
        if (!mayControl(sender)) {
            sender.displayClientMessage(Component.translatable("rlclones.msg.no_permission").withStyle(ChatFormatting.RED), true);
            return;
        }
        switch (action) {
            case SUMMON -> {
                Vec3 look = sender.getLookAngle();
                Vec3 front = sender.position().add(new Vec3(look.x, 0, look.z).normalize().scale(2.0));
                ClonePlayer c = summon(sender, sender.serverLevel(), front, sender.getYRot() + 180f);
                if (c == null) {
                    sender.displayClientMessage(Component.translatable("rlclones.msg.limit", Config.cloneLimitLabel()).withStyle(ChatFormatting.RED), true);
                } else {
                    sender.displayClientMessage(Component.translatable("rlclones.msg.summoned", c.getGameProfile().getName(), clones.size(), Config.cloneLimitLabel()).withStyle(ChatFormatting.AQUA), true);
                }
            }
            case TOGGLE_LINK -> {
                setLinked(!isLinked());
                broadcast(isLinked()
                        ? Component.translatable("rlclones.msg.link_on", clones.size()).withStyle(ChatFormatting.LIGHT_PURPLE)
                        : Component.translatable("rlclones.msg.link_off").withStyle(ChatFormatting.GRAY));
            }
            case TOGGLE_RESPAWN -> {
                setRespawn(!isRespawnEnabled());
                broadcast(isRespawnEnabled()
                        ? Component.translatable("rlclones.msg.respawn_on").withStyle(ChatFormatting.GREEN)
                        : Component.translatable("rlclones.msg.respawn_off").withStyle(ChatFormatting.GRAY));
            }
            case TEACH_HARMFUL -> teachHarmful(sender);
            case CLONE_MOB -> CloneMobs.toggleArmed(sender);
            case OPEN_SETTINGS -> sendSettings(sender);
            case TOGGLE_BREEDING -> {
                setBreeding(!isBreeding());
                broadcast(isBreeding()
                        ? Component.translatable("rlclones.msg.breeding_on").withStyle(ChatFormatting.LIGHT_PURPLE)
                        : Component.translatable("rlclones.msg.breeding_off").withStyle(ChatFormatting.GRAY));
            }
            case BATTLE_ROYALE -> {
                setBattleRoyale(!isBattleRoyale());
                broadcast(isBattleRoyale()
                        ? Component.translatable("rlclones.msg.br_on", clones.size()).withStyle(ChatFormatting.RED)
                        : Component.translatable("rlclones.msg.br_off").withStyle(ChatFormatting.GRAY));
            }
        }
    }

    /** L key: every clone learns that the block in the player's hand is harmful. Returns how many brains learned it. */
    public int teachHarmful(ServerPlayer sender) {
        if (!(sender.getMainHandItem().getItem() instanceof net.minecraft.world.item.BlockItem bi)) {
            sender.displayClientMessage(Component.translatable("rlclones.msg.teach_need_block").withStyle(ChatFormatting.RED), true);
            return 0;
        }
        String id = com.rlclones.ai.Perception.blockId(bi.getBlock().defaultBlockState());
        java.util.Set<com.rlclones.ai.brain.Brain> taught = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        for (ClonePlayer c : clones.values()) {
            com.rlclones.ai.brain.Brain b = c.getCloneBrain();
            if (b != null && taught.add(b)) {
                for (int i = 0; i < 3; i++) {
                    b.learnHarmful(id); // a player's word counts like several painful experiences
                }
            }
        }
        broadcast(Component.translatable("rlclones.msg.taught_harmful", sender.getDisplayName(), bi.getBlock().getName(), clones.size())
                .withStyle(ChatFormatting.GOLD));
        return taught.size();
    }

    private void broadcast(Component msg) {
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (!(p instanceof ClonePlayer)) {
                p.displayClientMessage(msg, true);
                p.sendSystemMessage(msg);
            }
        }
    }

    // ------------------------------------------------------------------ death / respawn / removal

    public void onCloneDied(ClonePlayer clone) {
        deadSince.putIfAbsent(clone.getUUID(), ticks);
    }

    public void onLoggedOut(ServerPlayer player) {
        if (player instanceof ClonePlayer c && clones.get(c.getUUID()) == c) {
            clones.remove(c.getUUID());
            deadSince.remove(c.getUUID());
            updatePlayerSlots();
        }
    }

    /** Same steps as {@code PlayerList.respawn}, but the new player object is again a clone. */
    public ClonePlayer respawn(ClonePlayer old) {
        PlayerList list = server.getPlayerList();
        list.players.remove(old);
        old.serverLevel().removePlayerImmediately(old, Entity.RemovalReason.DISCARDED);
        BlockPos respawnPos = old.getRespawnPosition();
        float angle = old.getRespawnAngle();
        boolean forced = old.isRespawnForced();
        ServerLevel respawnLevel = server.getLevel(old.getRespawnDimension());
        Optional<Vec3> spot = respawnLevel != null && respawnPos != null
                ? Player.findRespawnPositionAndUseSpawnBlock(respawnLevel, respawnPos, angle, forced, false)
                : Optional.empty();
        ServerLevel level = respawnLevel != null && spot.isPresent() ? respawnLevel : server.overworld();

        ClonePlayer fresh = new ClonePlayer(server, level, old.getGameProfile(), old.getCloneBrain());
        fresh.connection = old.connection;
        CloneConnection ears = connections.get(old.getUUID());
        if (ears != null) {
            ears.setOwner(fresh);
        }
        fresh.connection.player = fresh;
        fresh.restoreFrom(old, false);
        fresh.setCloneTeam(old.cloneTeam());
        fresh.setId(old.getId());
        fresh.setMainArm(old.getMainArm());
        for (String tag : old.getTags()) {
            fresh.addTag(tag);
        }
        if (spot.isPresent()) {
            BlockState st = level.getBlockState(respawnPos);
            Vec3 v = spot.get();
            float yaw = angle;
            if (st.is(BlockTags.BEDS) || st.is(Blocks.RESPAWN_ANCHOR)) {
                Vec3 d = Vec3.atBottomCenterOf(respawnPos).subtract(v).normalize();
                yaw = (float) Mth.wrapDegrees(Mth.atan2(d.z, d.x) * (180F / Math.PI) - 90.0D);
            }
            fresh.moveTo(v.x, v.y, v.z, yaw, 0.0F);
            fresh.setRespawnPosition(level.dimension(), respawnPos, angle, forced, false);
        }
        while (!level.noCollision(fresh) && fresh.getY() < level.getMaxBuildHeight()) {
            fresh.setPos(fresh.getX(), fresh.getY() + 1.0D, fresh.getZ());
        }
        level.addRespawnedPlayer(fresh);
        list.players.add(fresh);
        list.playersByUUID.put(fresh.getUUID(), fresh);
        fresh.initInventoryMenu();
        fresh.setHealth(fresh.getHealth());
        fresh.showAllSkinLayers();
        ForgeEventFactory.firePlayerRespawnEvent(fresh, false);
        clones.put(fresh.getUUID(), fresh);
        deadSince.remove(fresh.getUUID());
        return fresh;
    }

    /**
     * Log a clone out.
     *
     * @param forever also forget it: roster entry, brain file (unless linked) and player data are deleted
     */
    public void remove(ClonePlayer clone, boolean forever, Component reason) {
        UUID id = clone.getUUID();
        clones.remove(id);
        deadSince.remove(id);
        if (forever) {
            CloneRoster r = roster();
            r.profiles.remove(id);
            r.summoners.remove(id);
            r.setDirty();
            if (!isLinked()) {
                deleteBrain(id.toString());
            } else if (shared != null) {
                shared.members = Math.max(1, shared.members - 1);
            }
        } else if (!isLinked()) {
            saveBrain(id.toString(), clone.getCloneBrain());
        }
        CloneConnection ears = connections.remove(id);
        if (ears != null) {
            ears.setOwner(null);
        }
        clone.connection.onDisconnect(reason);
        updatePlayerSlots();
        if (forever) {
            Path dir = server.getWorldPath(LevelResource.PLAYER_DATA_DIR);
            try {
                Files.deleteIfExists(dir.resolve(id + ".dat"));
                Files.deleteIfExists(dir.resolve(id + ".dat_old"));
            } catch (IOException ignored) {
                // leftover file is harmless
            }
        }
    }

    public int removeAll() {
        List<ClonePlayer> all = new ArrayList<>(clones.values());
        for (ClonePlayer c : all) {
            remove(c, true, Component.literal("removed"));
        }
        return all.size();
    }

    // ------------------------------------------------------------------ ticking

    private static final net.minecraft.world.entity.EntityType<?>[] WILDLIFE = {net.minecraft.world.entity.EntityType.COW, net.minecraft.world.entity.EntityType.PIG,
            net.minecraft.world.entity.EntityType.SHEEP, net.minecraft.world.entity.EntityType.CHICKEN, net.minecraft.world.entity.EntityType.SHEEP};

    /**
     * Two hundred players keep the wild herds from being made good (animals are laid down with the land and come back slowly): every 400 ticks up to
     * eight clones with fewer than 8 animals about get one more, grazing 24-48 blocks off on grass. ponytail: no biome check beyond "grass"; a ceiling of
     * 8 within 64 blocks, so hunting still thins them and never floods.
     */
    private java.lang.reflect.Field creatureCapField;
    private boolean creatureCapSearched;

    /**
     * The animal cap is MobCategory.CREATURE's max (10) times the loaded chunks / 289: with two hundred players in one place the chunks are few and
     * the animals stay few. Raised by animalCapPerClone for every clone (the field is found by its value, mapping independent). ponytail: the vanilla
     * cap of 10 is put back by setting the option to 0; a clone count that changes shifts the cap every 400 ticks only.
     */
    private void raiseAnimalCap() {
        if (!creatureCapSearched) {
            creatureCapSearched = true;
            for (java.lang.reflect.Field f : net.minecraft.world.entity.MobCategory.class.getDeclaredFields()) {
                try {
                    if (f.getType() == int.class && !java.lang.reflect.Modifier.isStatic(f.getModifiers())) {
                        f.setAccessible(true);
                        if (f.getInt(net.minecraft.world.entity.MobCategory.CREATURE) == 10) {
                            creatureCapField = f;
                            break;
                        }
                    }
                } catch (ReflectiveOperationException | RuntimeException ignored) {
                }
            }
        }
        if (creatureCapField != null && ticks % 400 == 0) {
            try {
                creatureCapField.setInt(net.minecraft.world.entity.MobCategory.CREATURE, (int) Math.round(10 + 4 * clones.size() * Config.get(Config.ANIMAL_CAP_PER_CLONE, 1.0)));
            } catch (ReflectiveOperationException | RuntimeException ignored) {
            }
        }
    }

    private void topUpWildlife() {
        if (!Config.get(Config.WILDLIFE_TOPUP, true) || ticks % 400 != 0 || clones.isEmpty()) {
            return;
        }
        java.util.List<ClonePlayer> live = new ArrayList<>();
        for (ClonePlayer c : clones.values()) {
            if (c.isAlive() && !c.isRemoved() && !c.isCreative() && c.serverLevel().getGameRules().getBoolean(net.minecraft.world.level.GameRules.RULE_DOMOBSPAWNING)) {
                live.add(c);
            }
        }
        java.util.Collections.shuffle(live);
        for (ClonePlayer c : live.subList(0, Math.min(8, live.size()))) {
            net.minecraft.server.level.ServerLevel level = c.serverLevel();
            if (level.getEntitiesOfClass(net.minecraft.world.entity.animal.Animal.class, c.getBoundingBox().inflate(64, 32, 64)).size() >= 8) {
                continue;
            }
            var rnd = level.getRandom();
            for (int tries = 0; tries < 12; tries++) {
                double a = rnd.nextDouble() * Math.PI * 2;
                double d = 24 + rnd.nextDouble() * 24;
                int x = c.getBlockX() + (int) (Math.cos(a) * d);
                int z = c.getBlockZ() + (int) (Math.sin(a) * d);
                if (level.getChunkSource().getChunkNow(x >> 4, z >> 4) == null) {
                    continue;
                }
                var pos = new net.minecraft.core.BlockPos(x, level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z), z);
                if (level.getBlockState(pos.below()).is(net.minecraft.world.level.block.Blocks.GRASS_BLOCK) && level.getBlockState(pos).isAir()) {
                    WILDLIFE[rnd.nextInt(WILDLIFE.length)].spawn(level, pos, net.minecraft.world.entity.MobSpawnType.NATURAL);
                    break;
                }
            }
        }
    }

    private final java.util.ArrayDeque<Brain> replayQueue = new java.util.ArrayDeque<>();
    private final java.util.Set<Brain> replayQueued = Collections.newSetFromMap(new java.util.IdentityHashMap<>());
    public void scheduleReplay(Brain brain) {
        if(brain.pendingReplay()>0 && replayQueued.add(brain))replayQueue.addLast(brain);
    }
    private final java.util.Set<Brain> activeReplayBrains = Collections.newSetFromMap(new java.util.IdentityHashMap<>());
    private void replayTick() {
        activeReplayBrains.clear();
        for(var clone:clones.values())activeReplayBrains.add(clone.getCloneBrain());
        replayQueue.removeIf(brain -> !activeReplayBrains.contains(brain));
        replayQueued.retainAll(activeReplayBrains);
        // Round robin: shared brains enter once, quiet brains still finish their backlog.
        for(var clone:clones.values())scheduleReplay(clone.getCloneBrain());
        int budget=256;
        while(!replayQueue.isEmpty() && budget>0) {
            Brain brain=replayQueue.removeFirst(); replayQueued.remove(brain);
            int done=brain.replaySome(Math.min(8,budget));
            budget-=done;
            if(done>0)scheduleReplay(brain); // no spinning on an empty/corrupt replay buffer
        }
    }

    public void tick() {
        ticks++;
        watchLoad();
        if (ticks % 100 == 0) {
            ClonePlayer.recountTeams(server.getPlayerList().getPlayers());
        }
        replayTick();
        topUpWildlife();
        raiseAnimalCap();
        if (ticks % 2400 == 0) {
            com.rlclones.ai.Structures.saveWorld(server);
        }
        // the chunks around a human follow its movement packets; a clone has none, so its chunk tickets are moved here
        // (if they only moved when the clone itself is ticked, walking into a chunk that is not loaded yet would stop it for good)
        for (ClonePlayer c : clones.values()) {
            if (c.isAlive() && !c.isRemoved()) {
                c.serverLevel().getChunkSource().move(c);
            }
        }
        if (!deadSince.isEmpty()) {
            boolean respawn = isRespawnEnabled();
            for (Map.Entry<UUID, Long> e : new ArrayList<>(deadSince.entrySet())) {
                ClonePlayer c = clones.get(e.getKey());
                if (c == null) {
                    deadSince.remove(e.getKey());
                    continue;
                }
                long since = ticks - e.getValue();
                if (respawn && since >= Config.get(Config.RESPAWN_DELAY, 40)) {
                    deadSince.remove(e.getKey());
                    try {
                        respawn(c);
                    } catch (RuntimeException ex) {
                        RLClones.LOGGER.error("Failed to respawn clone {}", c.getGameProfile().getName(), ex);
                    }
                } else if (!respawn && since >= Config.get(Config.DESPAWN_DELAY, 60)) {
                    deadSince.remove(e.getKey());
                    Component msg = Component.translatable("rlclones.msg.perished", c.getGameProfile().getName()).withStyle(ChatFormatting.DARK_GRAY);
                    remove(c, true, msg);
                    broadcast(msg);
                }
            }
        }
        if (ticks % 200 == 0) {
            AgentEvents.prune(server.overworld().getGameTime());
        }
        saveSome();
        if (!clones.isEmpty() && !Config.get(Config.CLONES_BLOCK_NIGHT_SKIP, false)) {
            for (ServerLevel level : server.getAllLevels()) {
                skipNightIfRealPlayersSleep(level);
            }
        }
    }

    /** Vanilla counts clones as players for sleeping; by default only real players have to sleep. */
    private void skipNightIfRealPlayersSleep(ServerLevel level) {
        List<ServerPlayer> real = new ArrayList<>();
        boolean anyClone = false;
        for (ServerPlayer p : level.players()) {
            if (p instanceof ClonePlayer) {
                anyClone = true;
            } else if (!p.isSpectator()) {
                real.add(p);
            }
        }
        if (!anyClone || real.isEmpty()) {
            return;
        }
        int percent = level.getGameRules().getInt(GameRules.RULE_PLAYERS_SLEEPING_PERCENTAGE);
        int needed = Math.max(1, Mth.ceil(real.size() * percent / 100.0F));
        int sleeping = 0;
        int deep = 0;
        for (ServerPlayer p : real) {
            if (p.isSleeping()) {
                sleeping++;
            }
            if (p.isSleepingLongEnough()) {
                deep++;
            }
        }
        if (sleeping < needed || deep < needed) {
            return;
        }
        if (level.getGameRules().getBoolean(GameRules.RULE_DAYLIGHT)) {
            long time = level.getDayTime() + 24000L;
            level.setDayTime(ForgeEventFactory.onSleepFinished(level, time - time % 24000L, level.getDayTime()));
        }
        for (ServerPlayer p : level.players()) {
            if (p.isSleeping()) {
                p.stopSleepInBed(false, false);
            }
        }
        if (level.getGameRules().getBoolean(GameRules.RULE_WEATHER_CYCLE) && level.isRaining()) {
            level.setWeatherParameters(0, 0, false, false);
        }
    }

    public String describe(ClonePlayer c) {
        return String.format(Locale.ROOT, "%s hp=%.1f food=%d at %d,%d,%d (%s) - %s",
                c.getGameProfile().getName(), c.getHealth(), c.getFoodData().getFoodLevel(),
                c.getBlockX(), c.getBlockY(), c.getBlockZ(), c.level().dimension().location(),
                c.isAlive() ? c.controller().describe() : "dead");
    }
}
