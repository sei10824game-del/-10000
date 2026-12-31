package com.rlclones.ai;

import com.rlclones.Config;
import net.minecraft.core.Direction;
import com.rlclones.ai.brain.Brain;
import com.rlclones.ai.brain.EnemyKnowledge;
import com.rlclones.ai.combat.CombatAction;
import com.rlclones.ai.observe.AgentWatcher;
import com.rlclones.ai.strategy.Option;
import com.rlclones.clone.CloneManager;
import com.rlclones.clone.ClonePlayer;
import it.unimi.dsi.fastutil.ints.Int2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.FireworkRocketItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.level.ClipContext;

import javax.annotation.Nullable;
import net.minecraft.world.entity.player.Player;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * The clone's mind loop: perceive -> learn from watching others -> pick a high-level option (strategy Q-table)
 * -> in fights pick low-level actions from the Q-table of that enemy type -> drive the {@link Motor}.
 */
public final class CloneController {
    private static final long UNKNOWN = Long.MAX_VALUE / 4;

    private final ClonePlayer self;
    private final Perception perception;
    private final Motor motor;
    private final AgentWatcher watcher;
    private final Crafting crafting;
    private final Escape escape;
    private boolean escaping;
    private long escapeFailedAt = -100000;
    private final List<Chat.Request> requests = new java.util.ArrayList<>();
    private final it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap<Alarm> alarmTimes = new it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap<>();
    private long lastAlarm = -100000;
    private Chat.Request answering;
    /** Who said they are on their way, per requester name (read from "OMW name" in chat). */
    private final java.util.Map<String, java.util.Set<java.util.UUID>> responders = new java.util.HashMap<>();
    /** The emergency this clone called for help about and has not declared resolved yet. */
    private Alarm openAlarm;
    private BlockPos openAlarmPos;
    private int clearChecks;
    public int resolvedSent;
    public int lastNeed;
    private final Storage storage;
    private final Farming farming;
    private final Expedition expedition;
    private final Discovery discovery;
    private final Consumables consumables;
    private final Brewing brewing;
    private final Animals animals;
    private final Fishing fishing;
    private final Explosives explosives;
    private final SizeTactics sizeTactics;
    private final TunnelBarricade tunnelBarricade;
    private final BridgeRetreat bridgeRetreat;
    private final AnchorAttack anchorAttack;
    private final AnvilWork anvilWork;
    private final EnchantingWork enchantingWork;
    private final Endgame endgame;
    private final Travel travel;
    private final Perch perch;
    private final BoatTrap boatTrap;
    private final Lighting lighting;
    private final DoorBreath doorBreath;
    private final Structures structures;
    private final Pits pits;
    private final Trading trading;
    private final Spawners spawners;
    private final Bedding bedding;
    private final LavaScoop lavaScoop;
    private final Campfire campfire;
    private final StairGuard stairGuard;
    private final WaterPlug waterPlug;
    private final Persona persona;
    private final Portals portals;
    private final AttackLearning attacks = new AttackLearning(this::brain);
    private boolean lookedAround;
    private final FoodAid foodAid;
    private final ItemAid itemAid;
    private final WaterSource water;
    private boolean farmWater;
    private boolean wantWater;
    private final EffectSense effects;
    private final Breeding breeding;
    private final Shade shade;
    /** The next STAIRS start is a walk up (already prepared by beginAscent); when to look again for a way up. */
    private boolean ascendBegun;
    private long ascentRetryAt;
    /** Since when the clone has been far underground with no digging to do (-1 = not). */
    private long deepSince = -1;
    /** How many times a clone mob's own attack was used (diagnostics, tests). */
    public int specialUses;
    public int extraSpecialUses;
    private final Achievements achievements;
    private final StairMining stairs;
    private final AttackTells tells;
    private final ShaftMining shafts;
    private final CreativeHelper creative;
    /** What can be done riding a horse (anything else: get off first). */
    private static final java.util.Set<Option> ON_HORSEBACK = java.util.EnumSet.of(Option.EXPLORE, Option.EXPEDITION, Option.JOIN, Option.FOLLOW,
            Option.FLEE, Option.HELP, Option.REST, Option.FIGHT, Option.HUNT, Option.ANIMALS);

    /** Test hook: always pick this option when it is possible. */
    public Option forcedOption;
    /** Cornered while fleeing: fight it out until then. */
    private long forceFightUntil = Long.MIN_VALUE;
    private boolean weaknessRetreat;
    private Vec3 weaknessGoal;
    private long weaknessRecheck;
    private final CorneredStand corneredStand=new CorneredStand();
    private boolean reachableRetreat;
    private long corneredRecheck;
    private final com.rlclones.ai.util.UnreachableMemory corneredTerrain=new com.rlclones.ai.util.UnreachableMemory();
    public int corneredFights;
    /** Recent time spent swimming (decays); lots of it makes a boat worth crafting. */
    private int swimTicks;
    private long lastThreatSeen = -100000;
    // looking around: the clone picks its own turning speed per situation and learns which works best
    private int lookArm = -1;
    private int lookCtx;
    private long lookStart;
    private int lookBase;
    public final java.util.List<Float> lookHistory = new java.util.ArrayList<>();
    // harmful blocks (magma, infection blocks from mods...): learned from damage, removed, shared
    private final it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap<String> suspects = new it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap<>();
    private final it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap<String> safeGround = new it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap<>();
    private int unknownHurts;
    private long lastEnvHurt = -100000;
    private BlockPos cleanTarget;
    /** Harmful blocks it could not get at (soak: found again twenty ticks after giving up, for 25000 ticks, and nothing else got done). */
    private final java.util.Set<BlockPos> notToClean = new java.util.HashSet<>();
    private int cleanTicks;
    private long cleanWindowStart;
    private int cleanedInWindow;
    public int hazardsLearned;
    public int hazardsCleaned;
    public int hazardsShared;
    public int hazardsReceived;
    private final Int2LongOpenHashMap enemyLastAttack = new Int2LongOpenHashMap();
    private final Int2LongOpenHashMap enemyLastShot = new Int2LongOpenHashMap();
    private final LongOpenHashSet visitedChunks = new LongOpenHashSet();
    /** Chunks any clone has stood in (overworld): fresh ground for the animals (they are placed when a chunk is made) and for finds. */
    private static final LongOpenHashSet WORLD_VISITED = new LongOpenHashSet();
    private final Random random = new Random();

    // strategy
    private Option option;
    private int optionState = -1;
    private int optionTicks;

    public int optionTicks() {
        return optionTicks;
    }

    private float optionReward;

    // combat
    private Entity target;
    private String targetType;
    private int combatState = -1;
    private CombatAction action;
    private int actionTicks;
    private boolean actionDone;
    private float stepReward;
    private BlockPos pillarBase;
    private boolean pillarPlaced;

    // task scratch
    private Vec3 goal;
    private int goalTimer;
    private int calmTicks;
    private BlockPos blockTarget;
    private int blockTicks;
    private int blocksDone;
    /** Best Progression.score the clone has had (-1 = not looked at yet) and how many times it rose (diagnostics). */
    private float bestProgress = -1f;
    public int progressRewards;
    private boolean eatStarted;
    private boolean eatConsumed, eatFromOffhand;
    private int closeTicks;

    private final OreWorkLearning oreWorkLearning;
    private final DevelopmentLearning development;
    private final Survival survival;
    private final RangedBow rangedBow;
    private final CombatGround ground;
    private final TeamDefense defense;
    private final Ledge ledge;
    private final Pack pack;
    private final ArmorCoop armorCoop;
    public ArmorCoop armorCoop(){return armorCoop;}
    public void queueArmorCraft(net.minecraft.world.item.Item result){if(option!=null&&option!=Option.FIGHT&&option!=Option.FLEE&&!motor.miningCommitted())finishOption(false);crafting.forcedTarget=result;armorCoop.commission(result);nextOption=Option.CRAFT;}
    public TeamDefense defense(){return defense;}
    public Ledge ledge() {
        return ledge;
    }
    public Pack pack() {
        return pack;
    }
    public CombatGround ground(){return ground;}
    public RangedBow rangedBow(){return rangedBow;}
    public Survival survival(){return survival;}
    public void prepareMiningReturn(String reason){
        if(reason.contains("lighting")){itemAid.need(Items.TORCH,8);if(Crafting.torchMakeable(self)){crafting.forcedTarget=Items.TORCH;nextOption=Option.CRAFT;}}
        if(reason.contains("material"))itemAid.need(Items.COBBLESTONE,8);
        if(reason.contains("food"))itemAid.need(Items.BREAD,4);
    }
    private final SafeItemTrials safeTrials;

    // reward tracking
    private float lastHealth = -1;
    private int lastFood = -1;
    private Vec3 lookBack;
    private int lookBackTicks;

    public CloneController(ClonePlayer self) {
        this.self = self;
        this.perception = new Perception(self);
        this.motor = new Motor(self);
        this.oreWorkLearning = new OreWorkLearning(self, perception);
        this.watcher = new AgentWatcher(self, perception, self::getCloneBrain, this::sinceEnemyAttack);
        this.crafting = new Crafting(self, motor, perception);
        this.escape = new Escape(self, motor);
        this.storage = new Storage(self, motor, perception, crafting);
        this.civicWork = new com.rlclones.ai.civilization.CivicWork(self, motor, perception, crafting);
        this.migration = new com.rlclones.ai.civilization.SettlementMigration(self,motor,perception);
        this.founding = new com.rlclones.ai.civilization.SettlementFounding(self,motor,perception);
        this.farming = new Farming(self, motor);
        this.expedition = new Expedition(self, motor);
        this.discovery = new Discovery(self, motor, perception);
        this.consumables = new Consumables(self, motor, perception);
        this.brewing = new Brewing(self, motor, perception);
        this.animals = new Animals(self, motor, perception);
        this.fishing = new Fishing(self, motor);
        this.explosives = new Explosives(self, motor, perception);
        this.sizeTactics = new SizeTactics(self, motor);
        this.tunnelBarricade = new TunnelBarricade(self, motor);
        this.bridgeRetreat = new BridgeRetreat(self, motor);
        this.anchorAttack = new AnchorAttack(self, motor, explosives);
        this.anvilWork = new AnvilWork(self, motor);
        this.enchantingWork = new EnchantingWork(self, motor);
        this.endgame = new Endgame(self, motor);
        this.travel = new Travel(self, motor, consumables);
        this.perch = new Perch(self, motor, perception);
        this.boatTrap = new BoatTrap(self, motor);
        this.lighting = new Lighting(self, motor);
        this.doorBreath = new DoorBreath(self, motor);
        this.structures = new Structures(self);
        this.pits = new Pits(self, motor);
        this.trading = new Trading(self, motor);
        this.spawners = new Spawners(self, motor);
        this.bedding = new Bedding(self, motor);
        this.lavaScoop = new LavaScoop(self, motor);
        this.campfire = new Campfire(self, motor);
        this.stairGuard = new StairGuard(self, motor);
        this.waterPlug = new WaterPlug(self, motor);
        this.persona = new Persona(self, motor);
        this.portals = new Portals(self, motor);
        this.explosives.setBrain(this::brain);
        this.foodAid = new FoodAid(self, motor);
        this.itemAid = new ItemAid(self, motor);
        this.water = new WaterSource(self, motor);
        this.effects = new EffectSense(self, motor, perception);
        this.breeding = new Breeding(self, motor);
        this.shade = new Shade(self, motor);
        this.achievements = new Achievements(self, motor, perception, this::brain, crafting);
        this.stairs = new StairMining(self, motor);
        this.tells = new AttackTells(self);
        this.shafts = new ShaftMining(self, motor, crafting);
        this.creative = new CreativeHelper(self, motor, perception);
        expedition.foesNear = p -> {
            long t = now();
            for (Perception.Seen s : perception.remembered()) {
                // (what we hunt, or what we see: some zombie heard in a cave below must not keep the party there for minutes)
                if (s.alive() && (s.visible || s.typeId.equals(expedition.foe())) && t - s.lastSeen < 200 && Senses.isHostileTo(s.entity, self) && s.pos.distanceTo(Vec3.atCenterOf(p)) < 24) {
                    return true;
                }
            }
            return false;
        };
        perception.setUnknown(discovery::isUnknownObtainable);
        perception.setDiggable(p -> p.getY() <= self.getBlockY() + 3 && safeToDig(p)); // not up a cliff out of reach
        perception.setHarmful(id -> {
            Brain b = self.getCloneBrain();
            return b != null && b.isHarmful(id);
        });
        safeTrials = new SafeItemTrials(self,perception);
        survival = new Survival(self);
        rangedBow = new RangedBow(self,motor);
        ground = new CombatGround(self,motor);
        defense = new TeamDefense(self,perception,motor);
        ledge = new Ledge(self, perception, motor);
        pack = new Pack(self, perception, motor);
        armorCoop = new ArmorCoop(self,motor);
        development = new DevelopmentLearning(self,perception,crafting,storage,lighting,civicWork);
        enemyLastAttack.defaultReturnValue(Long.MIN_VALUE);
        enemyLastShot.defaultReturnValue(Long.MIN_VALUE);
    }

    private Brain brain() {
        return self.getCloneBrain();
    }

    public Perception perception() {
        return perception;
    }

    public Motor motor() {
        return motor;
    }

    public Escape escape() {
        return escape;
    }

    public boolean isEscaping() {
        return escaping;
    }

    public Crafting crafting() {
        return crafting;
    }

    public AgentWatcher watcher() {
        return watcher;
    }

    public Storage storage() {
        return storage;
    }

    public Farming farming() {
        return farming;
    }

    public Expedition expedition() {
        return expedition;
    }

    public Discovery discovery() {
        return discovery;
    }

    public Consumables consumables() {
        return consumables;
    }

    public Brewing brewing() {
        return brewing;
    }

    public Animals animals() {
        return animals;
    }

    public Fishing fishing() {
        return fishing;
    }

    public Explosives explosives() {
        return explosives;
    }

    public FoodAid foodAid() {
        return foodAid;
    }

    public ItemAid itemAid() {
        return itemAid;
    }

    public WaterSource water() {
        return water;
    }

    public EffectSense effects() {
        return effects;
    }

    public Breeding breeding() {
        return breeding;
    }

    public Achievements achievements() {
        return achievements;
    }

    public ShaftMining shafts() {
        return shafts;
    }

    public AttackTells tells() {
        return tells;
    }

    public StairMining stairs() {
        return stairs;
    }

    public Perch perch() {
        return perch;
    }

    public BoatTrap boatTrap() {
        return boatTrap;
    }

    public Persona persona() {
        return persona;
    }

    public Spawners spawners() {
        return spawners;
    }

    public WaterPlug waterPlug() {
        return waterPlug;
    }

    public StairGuard stairGuard() {
        return stairGuard;
    }

    public Campfire campfire() {
        return campfire;
    }

    public LavaScoop lavaScoop() {
        return lavaScoop;
    }

    public Bedding bedding() {
        return bedding;
    }

    public Trading trading() {
        return trading;
    }

    public Pits pits() {
        return pits;
    }

    public Structures structures() {
        return structures;
    }

    public DoorBreath doorBreath() {
        return doorBreath;
    }

    public Lighting lighting() {
        return lighting;
    }

    public Portals portals() {
        return portals;
    }

    public CreativeHelper creative() {
        return creative;
    }

    /** Just went through a portal (called by the clone itself). */
    public void onDimensionChanged(net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> from) {
        if (option != null) {
            finishOption(false);
        }
        target = null;
        motor.resetStuck();
        motor.clearPath();
        sizeTactics.reset(); tunnelBarricade.reset(); bridgeRetreat.reset(); anchorAttack.reset();
        portals.onArrived(from, now());
        endgame.onDimensionChanged();
    }

    public SizeTactics sizeTactics(){return sizeTactics;}
    public TunnelBarricade tunnelBarricade(){return tunnelBarricade;}
    public BridgeRetreat bridgeRetreat(){return bridgeRetreat;}
    public AnchorAttack anchorAttack(){return anchorAttack;}
    public AnvilWork anvilWork(){return anvilWork;}
    public EnchantingWork enchantingWork(){return enchantingWork;}
    public Endgame endgame() { return endgame; }

    public Travel travel() {
        return travel;
    }

    /**
     * A distant enemy worth a hunting party: a boss-like monster (60+ health) or a crowd of 5+ monsters, seen far away.
     * Returns {entity, need} or null.
     */
    @Nullable
    public Object[] huntTarget(long now) {
        Perception.Seen boss = null;
        java.util.List<Perception.Seen> foes = new java.util.ArrayList<>();
        for (Perception.Seen s : perception.remembered()) {
            if (!s.alive() || now - s.lastSeen > 400 || !Senses.isHostileTo(s.entity, self) || !(s.entity instanceof LivingEntity)) {
                continue;
            }
            foes.add(s);
            if (((LivingEntity) s.entity).getMaxHealth() >= 60 && s.pos.distanceTo(self.position()) >= 12 && boss == null) {
                boss = s;
            }
        }
        Perception.Seen pick = boss;
        if (pick == null) {
            for (Perception.Seen s : foes) {
                long crowd = foes.stream().filter(o -> o.pos.distanceTo(s.pos) < 8).count();
                if (crowd >= 5 && s.pos.distanceTo(self.position()) >= 16) {
                    pick = s;
                    break;
                }
            }
        }
        if (pick == null) {
            return null;
        }
        double total = 0;
        for (Perception.Seen s : foes) {
            if (s.pos.distanceTo(pick.pos) < 12) {
                total += ((LivingEntity) s.entity).getHealth();
            }
        }
        double mine = self.getMaxHealth() + Equipment.attackDamage(self.getMainHandItem()) * 5;
        int need = Mth.clamp((int) Math.ceil(total / Math.max(1, mine)), 1, 6);
        return new Object[]{pick.entity, need};
    }

    public boolean swamALot() {
        return swimTicks > 200;
    }

    /** Test hook: pretend the clone has been swimming for a while. */
    public void noteSwimming(int ticks) {
        swimTicks = Math.min(3000, swimTicks + ticks);
    }

    public java.util.Set<java.util.UUID> responders(String requester) {
        return responders.getOrDefault(requester, java.util.Set.of());
    }

    public Alarm openAlarm() {
        return openAlarm;
    }

    public BlockPos cleanTarget() {
        return cleanTarget;
    }

    /** Debug / test hook: always pick this combat action when it is available. */
    public CombatAction forcedAction;

    public Option option() {
        return option;
    }

    /** Why there is no option running (soak diagnostics): what the last controller tick was busy with, and when. */
    public String idleWhy = "";
    private String itemBy = "item";
    /** How long the reflexes have had the hands on this spot, and until when the ones that can wait keep still. */
    private int heldTicks;
    private long reflexRestUntil;
    private Vec3 reflexAt;

    /** Notes which reflex has the hands ("item:..." in the traces). */
    private boolean by(String what, boolean busy) {
        if (busy) {
            itemBy = "item:" + what;
        }
        return busy;
    }
    public long idleWhyTick;
    /** The option that ended last and how many ticks it ran (an option that starts and ends in the same tick over and over is churn). */
    public String endedOption = "";
    public int endedAfter;
    /** Digging for iron / diamonds (plan.md P-03): when the next dig may start, how often in a row one got nowhere, where the last began. */
    private long digBackoffUntil;
    private long lastDigEnd = Long.MIN_VALUE / 2;
    private int digFails;
    private int digStartY;
    private int digStartShort;
    private int digStartTunnel;
    public int digDrives;
    /** Falls into holes (soak diagnostics): how often the escape began and what it began on. */
    public int escapeStarts;
    public String escapeWhy = "";
    /** Why escapes started (block under the feet, height band, the option running): counted for the soak. */
    public final java.util.Map<String, Integer> escapeReasons = new java.util.TreeMap<>();
    /** Where the last escape began, when, and how many in a row began within 3 blocks of it (a pit we keep going back to). */
    private BlockPos lastEscapeAt;
    private long lastEscapeTick = Long.MIN_VALUE / 2;
    private int escapeRepeat;
    /** Options that started and ended in the same tick with nothing to show for it, in a row (plan.md D-4). */
    private static final java.util.Set<Option> CHURN_OPTIONS = java.util.EnumSet.of(Option.MINE, Option.CRAFT, Option.QUARRY, Option.GATHER_WOOD,
            Option.STAIRS, Option.SHAFT, Option.FARM, Option.STORE, Option.FETCH, Option.LOOT, Option.DISCOVER, Option.ACHIEVE, Option.SALVAGE,
            Option.BREW, Option.ANIMALS, Option.FISH, Option.PORTAL, Option.QUEST);
    private static final java.util.Set<Option> IDLE_WORK = java.util.EnumSet.of(Option.FARM, Option.CRAFT, Option.STORE, Option.FETCH, Option.LOOT, Option.ACHIEVE, Option.SALVAGE, Option.ANIMALS);
    @Nullable
    private Option idleWork;
    private final long[] optionCooldown = new long[Option.COUNT];
    @Nullable
    private Option churnOption;
    private int churnRun;
    public int churnCooldowns;

    public CombatAction action() {
        return action;
    }

    public Entity target() {
        return target;
    }

    private long now() {
        return self.level().getGameTime();
    }

    public long sinceEnemyAttack(Entity enemy) {
        long last = enemyLastAttack.get(enemy.getId());
        return last == Long.MIN_VALUE ? UNKNOWN : now() - last;
    }

    // ------------------------------------------------------------------ main loop

    public void tick() {
        long p0 = Prof.t();
        safeTrials.tick();
        if (goesOn(now())) {
            ticksLived++;
            optionTicks++;
            optionReward -= 0.005f;
            passed++;
            wentOn++;
            lookBackTicks = Math.max(0, lookBackTicks - 1);
            motor.goOn();
        } else {
            lastThought = now();
            tickInner();
            passed = 1;
        }
        if (Prof.on) {
            Prof.add(Prof.TOTAL, p0);
            Prof.cloneTicks++;
        }
    }

    /** Ticks this clone's mind has run (since it was summoned / respawned). */
    private long ticksLived;

    public long ticksLived() {
        return ticksLived;
    }

    private long lastThought = Long.MIN_VALUE;
    /** Ticks this thought answers for: 1, and one more for each it went on without. */
    private int passed = 1;
    /** Ticks gone on without a thought (tests). */
    public int wentOn;
    /** A foe was heard out of sight: no going on without a thought until then. */
    private long alarmUntil = Long.MIN_VALUE;
    private long lastLook = Long.MIN_VALUE / 2;

    /**
     * When the server cannot keep up with a crowd (CloneManager.pace() over 1), a clone at peace goes on with its walk or its digging for a few ticks between two thoughts.
     */
    private boolean goesOn(long now) {
        int pace = com.rlclones.clone.CloneManager.pace();
        if (pace < 2 || lastThought == Long.MIN_VALUE) {
            return false;
        }
        return !com.rlclones.clone.Pace.thinks(now + self.getId(), pace)
                && calm && !escaping && CAN_WAIT.contains(idleWhy) && now - lastThreatSeen > 40 && now > alarmUntil
                && option != null && option != Option.FIGHT && option != Option.FLEE
                && (option != Option.HUNT || target != null && target.distanceToSqr(self) > 14) // (on the way to the prey; the kill is for the mind)
                && self.hurtTime == 0 && self.isAlive() && !self.isOnFire()
                && (self.onGround() || self.fallDistance < 1 && motor.walks()) // (half a walk is hops)
                && (!self.isInWater() || motor.walks() && self.getAirSupply() > 100) && !self.isInLava()
                && !self.isPassenger() && !self.isUsingItem() && !self.isCreative() && !ClonePlayer.playersFight()
                && motor.steady(option == Option.REST || option == Option.FARM); // (those two count waiting in ticks, not in thoughts)
    }

    /** What a clone may be busy with and go on without a thought: its plan, and the walk to a thing dropped or a block left over. */
    private static final java.util.Set<String> CAN_WAIT = java.util.Set.of("strategy", "mining-commit", "item:dropReflex", "item:scaffoldCleanup", "item:strayBlockReflex");

    /** No enemy near, and none after us, at the last look. */
    private boolean calm;

    private void tickInner() {
        ticksLived++;
        long now = now();
        trackRewards();
        attacks.tick(now);
        rangedBow.tick(now);
        // a look every 4 ticks; in a big crowd (over 24 players and clones) a clone with no enemy in sight and unhurt looks every 8: half the cost
        // of seeing, and a quarter of a second later at worst in noticing something new (in a fight or hurt it is every 4 as ever)
        boolean calmCrowd = calm && self.level().players().size() > 24 && option != Option.FIGHT && option != Option.FLEE && self.hurtTime == 0;
        int pace = com.rlclones.clone.CloneManager.pace();
        // (one that does not think every tick could miss its turn again and again: it goes by the time since the last look)
        boolean due = calm && pace > 1 ? now - lastLook >= (!calmCrowd ? 4 : pace > 2 ? 16 : 8) : ((now + self.getId()) & (calmCrowd ? 7 : 3)) == 0;
        if (due || !lookedAround) {
            lookedAround = true; // a first look around before the very first decision
            lastLook = now;
            long p = Prof.t();
            perception.update(now);
            calm = true;
            for (Perception.Seen seen : perception.visibleOthers()) {
                if (seen.entity instanceof Mob m && (m.distanceToSqr(self) < 32 * 32 || m.getTarget() == self) && Senses.isHostileTo(m, self)) {
                    calm = false; // (what is further off is no reason to fight or flee yet)
                    break;
                }
            }
            observeWorld(now);
            Prof.add(Prof.PERCEPTION, p);
            p = Prof.t();
            watcher.update(now);
            Prof.add(Prof.WATCHER, p);
        }
        if (self.isCreative()) {
            // creative: nothing to play for any more - only helping the others
            if (option != null) {
                finishOption(false);
            }
            creative.tick(now);
            motor.tick();
            return;
        }
        if (self.getVehicle() instanceof net.minecraft.world.entity.animal.horse.AbstractHorse && option != null && !ON_HORSEBACK.contains(option)) {
            self.stopRiding(); // this needs both feet on the ground
        }
        if ((now + self.getId()) % 40 == 0 && !self.isUsingItem() && option != Option.GATHER_WOOD && option != Option.MINE
                && option != Option.CRAFT && option != Option.STORE && option != Option.FETCH && option != Option.LOOT && option != Option.FARM
                && option != Option.QUARRY && option != Option.DISCOVER && option != Option.BREW
                && option != Option.ANIMALS && option != Option.FISH && option != Option.SALVAGE && option != Option.PORTAL
                && option != Option.STAIRS && option != Option.ACHIEVE && option != Option.SHAFT
                && !explosives.busy() && !travel.busy() && !perch.busy() && !boatTrap.busy() && !portals.busy()
                && cleanTarget == null && !consumables.busy() && self.containerMenu == self.inventoryMenu && !motor.isFlying()
                && (action == null || action == CombatAction.APPROACH || action == CombatAction.HOLD)) {
            Equipment.manage(self, true);
        }
        if (((now + self.getId()) % 10) == 0) {
            checkAlarms(now);
        }
        waterMoves();
        structures.tick(now, perception);
        if (self.isInWater() && !self.isPassenger()) {
            swimTicks = Math.min(3000, swimTicks + 1);
        } else if (swimTicks > 0 && (now & 7) == 0) {
            swimTicks--;
        }
        if (((now + self.getId()) % 20) == 0) {
            discovery.watchInventory();
            if (hungryNoFood()) {
                persona.wantPantry(); // the base chest may hold food
            }
            if (farming.needDirt) {
                farming.needDirt = false;
                itemAid.need(Items.DIRT, 4); // water to farm by, nothing to make soil from
            }
            if (brain() != null && !brain().hasFlag("had_bucket") && Crafting.hasBucket(self)) {
                brain().setFlag("had_bucket"); // the first bucket: from now on one is enough
            }
        }
        if (((now + self.getId()) % 100) == 50) {
            discovery.share(now);
        }
        if (((now + self.getId()) % 20) == 7) {
            foodAid.tick(now);
        }
        boolean threatened = defense.engage(now)||!Senses.threats(perception, self, now, 12).isEmpty();
        if(defense.engage(now)&&option!=null&&!endgame.holdsGround()&&option!=Option.FIGHT&&option!=Option.FLEE&&!escaping&&!self.isInLava()
                &&!(self.isInWater()&&self.getAirSupply()<60)&&!(option==Option.EAT&&self.getHealth()<self.getMaxHealth()*.35f))finishOption(false);
        if(survival.active())survival.tick(now,threatened||!Senses.threats(perception,self,now,24).isEmpty());
        if (threatened) {
            lastThreatSeen = now;
        }
        // Once a strategy has really started breaking a block, ordinary chores must wait.
        // Retain all emergency escape paths and the normal strategy bookkeeping.
        // The same for one that holds its ground against blazes, endermen or the dragon: one tidied up under fire, with six rods in the bag, and died of it.
        boolean holding = option == Option.QUEST && endgame.holdsGround() && !self.isInWater() && !self.isInLava();
        if (holding || option != null && ("strategy".equals(idleWhy) || "mining-commit".equals(idleWhy))
                && motor.miningCommitted() && !miningEmergency(now)) {
            long ps = Prof.t();
            idleWhyTick = now;
            if (holding) {
                idleWhy = "strategy";
                runStrategy(now);
            }
            else if (fireStepReflex()) idleWhy = "fire-step";
            else if (blastReflex(now)) idleWhy = "blast";
            else if (scatterReflex(now)) idleWhy = "scatter";
            else {
                watchTells(now);
                idleWhy = "mining-commit";
                runStrategy(now);
            }
            Prof.add(Prof.STRATEGY, ps);
            long pm = Prof.t();
            motor.tick();
            Prof.add(Prof.MOTOR, pm);
            return;
        }
        long pr = Prof.t();
        watchTells(now);
        // Do not let optional work switch equipment during an uninterrupted meal.
        // Threats and the emergency reflexes below still take precedence.
        boolean quietMeal = option == Option.EAT && self.isUsingItem() && self.getUseItem().isEdible()
                && !threatened && !escaping;
        boolean cloudBusy = !escaping && effects.tick(now, threatened); // effects on us learned; bad lingering clouds left
        boolean itemBusy = by("blast", blastReflex(now)) /* (first: a boat, a perch or a clean-up while the fuse burnt was half of the deaths by creeper) */
                || by("buriedReflex", buriedReflex(now) || webReflex(now) || doorBreath.tick(now) || pits.tick(now, option) || (!quietMeal && persona.tick(now, option, threatened)) || cloudBusy || tellReflex(now) || consumables.tick(now, threatened, option == Option.FIGHT ? target : null));
        if (!itemBusy && !escaping && option != Option.FIGHT) itemBusy = by("sizeTactics", sizeTactics.recover(now));
        if (!itemBusy && !escaping && option != Option.FIGHT && option != Option.FLEE && !threatened) itemBusy = by("tunnelBarricade", tunnelBarricade.recover(now));
        if (!itemBusy && !escaping && option == Option.FIGHT) itemBusy = by("anchorAttack", anchorAttack.tick(target, now));
        if (!itemBusy && !escaping && option != Option.ANIMALS) {
            itemBusy = by("explosives", explosives.tick(now, option == Option.FIGHT ? target : null));
        }
        if (!itemBusy && option == Option.FIGHT && (target != null || boatTrap.busy())) {
            itemBusy = by("boatTrap", boatTrap.tick(target, now)); // a boat at its feet: most mobs sit down in it
        }
        if (!itemBusy && perch.busy()) {
            itemBusy = by("perch", perch.tick(now)); // up on a little pillar out of the chasers' reach
        }
        if (!itemBusy) {
            itemBusy = by("portals", portals.travelTick(now, threatened)); // out of the portal we came through / home from the Nether
        }
        if (!itemBusy && !escaping && !threatened && option != Option.FIGHT && option != Option.FLEE && option != Option.PORTAL) {
            itemBusy = by("anvilWork", anvilWork.tick(now));
            if (!itemBusy) itemBusy = by("enchantingWork", enchantingWork.tick(now));
        }
        if (!itemBusy && now >= reflexRestUntil && !escaping && !quietMeal && option != Option.FIGHT && option != Option.FISH) {
            travel.threatened = threatened;
            itemBusy = by("travel", travel.tick(now)); // bridging a gap / pearling across
        }
        if (now >= reflexRestUntil) {
            if (!itemBusy && !escaping && option != Option.FIGHT && option != Option.FLEE && (option != Option.QUEST || endgame.digs()) && ((now + self.getId()) % 20) == 7 && !self.isUsingItem()) {
                itemBusy = by("lighting", lighting.tick()); // a torch where monsters could spawn
            }
            if (!itemBusy && option == Option.REST && !escaping) {
                itemBusy = by("lighting", lighting.proofTick(now)); // R-26: spare torches go round the base
            }
            if (!itemBusy && !quietMeal && !scaffold.isEmpty() && option != Option.GATHER_WOOD && option != Option.FIGHT && option != Option.FLEE && !escaping && !threatened) {
                itemBusy = by("scaffoldCleanup", scaffoldCleanup()); // a pillar of dirt left beside a tree: taken down, as a tidy player does
            }
            if (!itemBusy && !quietMeal && (option == Option.REST || tradeTrip) && !escaping) {
                itemBusy = by("trading", trading.tick(now)); // R-50: a villager near: sell the surplus, buy food / gear
            }
            if (!itemBusy && !endgame.wantsSpawner() && !escaping && option != Option.FIGHT && option != Option.FLEE) {
                itemBusy = by("spawners", spawners.tick(now, threatened)); // a spawner in a cave: torches on it, broken if it keeps on spawning
            }
            if(!itemBusy&&!escaping&&!threatened&&option!=Option.FIGHT&&option!=Option.FLEE)itemBusy = by("armorCoop", armorCoop.tick(now));
            if (!itemBusy && !escaping && !threatened && (option == Option.REST || option == Option.EXPLORE || option == Option.GATHER_WOOD || option == Option.FOLLOW)) {
                itemBusy = by("strayBlockReflex", strayBlockReflex(now)); // a lone plank left standing on the ground (scaffold, a tower that was never used): taken up again
            }
            if (!itemBusy && !escaping && !threatened && (option == Option.REST || option == Option.EXPLORE || option == Option.HUNT || option == Option.MINE
                    || option == Option.QUARRY || option == Option.STAIRS || option == Option.SHAFT || option == Option.GATHER_WOOD || option == Option.FOLLOW || option == Option.QUEST)) {
                itemBusy = by("dropReflex", dropReflex(now)); // something lying close by (a kill's drops, a broken ore): picked up before the next thing, as a player would
            }
            if (!itemBusy && !escaping) {
                itemBusy = by("waterPlug", waterPlug.tick(now, threatened)); // water running down a staircase / tunnel: blocks into it where it comes from
            }
            if (!itemBusy && !escaping) {
                itemBusy = by("stairGuard", stairGuard.tick(now)); // monsters coming down the staircase: a block makes the step one high, the fight hits their feet; taken out when it is quiet
            }
            if (!itemBusy && !escaping && !threatened && option != Option.SHAFT && option != Option.FIGHT && option != Option.FLEE
                    && (now + self.getId()) % 10 == 0) {
                itemBusy = by("shafts", shafts.repairKnownRoute());
            }
            if (!itemBusy && !escaping && !quietMeal && option != Option.FIGHT && option != Option.FLEE) {
                itemBusy = by("campfire", campfire.tick(now, threatened)); // raw food in the bag: laid on a campfire (one is put down if it is in the bag)
            }
            if (!itemBusy && !escaping && !quietMeal && option != Option.FIGHT && option != Option.FLEE) {
                itemBusy = by("lavaScoop", lavaScoop.tick(now, threatened)); // an empty bucket and a lava pool near: a bucket of lava (fuel, weapon)
            }
            if (!itemBusy && option == Option.REST && !escaping) {
                itemBusy = by("bedding", bedding.tick(now, threatened)); // respawn on: the respawn point is set at a bed near the base
            }
        }
        Prof.add(Prof.REFLEXES, pr);
        long pt = Prof.t();
        // look once a second, but only while standing (a hop out of a stuck walk must not hide the hole we are in)
        boolean trapCheck = !escaping && !itemBusy && now - lastTrapCheck >= 20 && self.onGround();
        if (trapCheck) {
            lastTrapCheck = now;
            endgame.remember();
        }
        if (trapCheck && !endgame.holdsGround() && now - escapeFailedAt > 600 && !motor.isFlying() && !hostileWithin(3.5, now) && option != Option.SHAFT && option != Option.STAIRS && option != Option.QUEST
                && forcedOption != Option.SHAFT && forcedOption != Option.STAIRS && escape.isTrapped()
                // (a new pickaxe is the way out, if one can be made: soak, 40 blocks up by hand with wood and stone in the bag)
                && !(option == Option.CRAFT || Progression.pickLevel(self) < 0 && Crafting.pickaxeUpgrade(self) != null && Crafting.plan(self) != null)) {
            // reflex, like a player who notices he fell into a hole: get out before doing anything else
            if (option != null) {
                finishOption(false);
            }
            if (Equipment.pillarBlockSlot(self) < 0 && wallsHard() && (consumables.pearlJustThrown() || consumables.pearlOutOfPit())) {
                // nothing to build with and walls we cannot dig through: an ender pearl over the edge
            } else {
                escaping = true;
                escapeStarts++;
                escapeWhy = self.level().getBlockState(self.blockPosition().below()).getBlock() + " y=" + self.getBlockY();
                escapeReasons.merge(self.level().getBlockState(self.blockPosition().below()).getBlock().getDescriptionId().replace("block.minecraft.", "") + " y" + Math.floorDiv(self.getBlockY(), 16) * 16 + " in:"
                        + (option == null ? "none" : option.name()), 1, Integer::sum);
                escape.start(motor.recentGoal(), onEscapeStart(now));
            }
        }
        Prof.add(Prof.TRAP, pt);
        long ph = Prof.t();
        hazardTick(now);
        Prof.add(Prof.HAZARD, ph);
        long ps = Prof.t();
        idleWhyTick = now;
        if (escaping && self.hurtTime > 0 && !self.isInWall() && self.getLastHurtByMob() != null && self.getLastHurtByMob().isAlive() && Senses.gap(self, self.getLastHurtByMob()) <= 16) {
            escaping = false; // whoever hits us comes first (soak: from full health to none by one zombie, digging at the mud all the while; and by a skeleton nine blocks off)
            lastTrapCheck = now + 100;
        }
        if (endgame.leavesLava()) {
            idleWhy = "lava";
        } else if (fireStepReflex()) {
            idleWhy = "fire-step"; // first of all: FIRE-HIT showed clones hurt ten times beside a campfire while the item branch (idle=item) held the tick
        } else if (itemBusy) {
            // drinking / scooping water / waiting for a pearl: nothing else this tick
            idleWhy = itemBy;
            if (reflexAt == null || self.position().distanceToSqr(reflexAt) > 4) {
                reflexAt = self.position();
                heldTicks = 0;
            } else if ((heldTicks += passed) > 400) {
                heldTicks = 0;
                reflexRestUntil = now + 600; // it gets nowhere: the plan has its turn (two clones of a soak were held for twenty minutes by a drop behind ore)
            }
            if (blockTarget != null) {
                BlockClaims.claim(self.level(), blockTarget, self.getUUID(), now); // (picking up what fell can take a while: the block we come back to stays ours)
            }
        } else if (escaping) {
            idleWhy = "escape";
            Escape.Status st = escape.tick();
            if (st != Escape.Status.WORKING) {
                escaping = false;
                if (st == Escape.Status.FAILED) {
                    escapeFailedAt = now;
                    consumables.pearlOutOfPit();
                }
            }
        } else if (scatterReflex(now)) {
            idleWhy = "scatter";
        } else if (repairTreads(now)) {
            idleWhy = "repair";
        } else if (shade.tick(now)) {
            idleWhy = "shade";
        } else if (cleanTarget != null) {
            idleWhy = "clean";
            cleanUp();
        } else {
            idleWhy = "strategy";
            runStrategy(now);
        }
        Prof.add(Prof.STRATEGY, ps);
        if (lookBackTicks > 0) {
            lookBackTicks--;
            if (!motor.hasLookIntent() && lookBack != null) {
                motor.lookAt(lookBack);
            }
        }
        long pm = Prof.t();
        motor.tick();
        Prof.add(Prof.MOTOR, pm);
    }

    /**
     * Hearing. Receives exactly the sounds a human client would get. Creature sounds are matched to the creature
     * making them (its voice identifies the kind); the clone then knows something is there even out of sight,
     * remembers it and turns towards the noise like a player would.
     */
    public void hear(SoundEvent sound, double x, double y, double z, int entityId) {
        ServerLevel level = self.serverLevel();
        String path = sound.getLocation().getPath();
        fishing.onSound(path, x, y, z);
        Entity source;
        Vec3 pos;
        if (entityId >= 0) {
            source = level.getEntity(entityId);
            if (source == null) {
                return;
            }
            pos = source.position();
        } else {
            if (!path.startsWith("entity.")) {
                return;
            }
            pos = new Vec3(x, y, z);
            // every clone in earshot gets this same packet: who made the sound is worked out once a tick and shared (the answer does not depend on the listener)
            long gt = level.getGameTime();
            if (gt != soundSourceTick) {
                SOUND_SOURCES.clear();
                soundSourceTick = gt;
            }
            SoundKey key = new SoundKey(level.dimension(), path, x, y, z);
            source = SOUND_SOURCES.get(key);
            if (source == null || !source.isAlive()) {
                String kind = SOUND_KINDS.computeIfAbsent(path, pa -> {
                    String[] parts = pa.split("\\.");
                    return parts.length > 1 ? parts[1] : "";
                });
                source = null;
                double best = Double.MAX_VALUE;
                for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new net.minecraft.world.phys.AABB(pos, pos).inflate(2.5), LivingEntity::isAlive)) {
                    double d = e.position().distanceToSqr(pos) - (Perception.typeId(e).endsWith(":" + kind) ? 100 : 0);
                    if (d < best) {
                        best = d;
                        source = e;
                    }
                }
                if (source != null) {
                    SOUND_SOURCES.put(key, source);
                }
            }
        }
        if (source == null || source == self || perception.isVisible(source)) {
            return;
        }
        long now = now();
        Perception.Seen s = perception.hear(source, pos, now);
        heardSounds++;
        if (source instanceof Creeper && path.contains("primed") && s.swellStart < 0) {
            s.swellStart = now;
        }
        boolean hostile = Senses.isHostileTo(source, self) || source instanceof net.minecraft.world.entity.monster.Enemy;
        if (hostile) {
            alarmUntil = now + 40;
        }
        if (hostile || Senses.isAgent(source)) {
            if (hostile || lookBackTicks <= 0) {
                lookBack = pos.add(0, source.getBbHeight() * 0.8, 0);
                lookBackTicks = 12;
            }
        }
    }

    public long heardSounds;
    private static final java.util.HashMap<String, String> SOUND_KINDS = new java.util.HashMap<>(); // sound name -> the creature part of it
    private static long soundSourceTick = Long.MIN_VALUE;
    private record SoundKey(net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dimension, String path, double x, double y, double z) {
    }

    private static final java.util.HashMap<SoundKey, Entity> SOUND_SOURCES = new java.util.HashMap<>();
    public int quarried;
    public String harvestDebug = "";

    /** The block this clone is going for or breaking in the harvest (tests). */
    public BlockPos harvestTarget() {
        return blockTarget;
    }
    /** Not skipped for now, and - for planks / logs of buildings - not part of somebody's base. */
    private boolean harvestable(Perception.BlockKind kind, BlockPos p) {
        return !skipBlocks.containsKey(p) && !persona.avoids(Vec3.atCenterOf(p)) && !BlockClaims.takenByOther(self.level(), p, self.getUUID(), now())
                && (kind == Perception.BlockKind.ORE || !com.rlclones.clone.Bases.get(self.getServer()).isStairTread(self.level().dimension(), p)) && (kind != Perception.BlockKind.WOOD
                || com.rlclones.clone.Bases.get(self.getServer()).nearest(self.level().dimension(), Vec3.atCenterOf(p), 12) == null);
    }

    /** Blocks found not to be taken (a base's, unsafe, out of reach): left alone for a minute even though seen again. */
    private final java.util.Map<BlockPos, Long> skipBlocks = new java.util.HashMap<>();
    /** Recent harvest events (diagnostics, tests). */
    public final StringBuilder harvestTrace = new StringBuilder();

    private void traceHarvest(String what) {
        if (harvestTrace.length() < 1500) {
            harvestTrace.append(' ').append(what).append('@').append(optionTicks);
        }
    }

    /**
     * Safe to dig out like a careful player: never the block right under our own feet with a drop below it, nothing
     * deeper than one below the feet, and nothing touching lava (or opening into a drop).
     */
    public boolean safeToDig(BlockPos p) {
        if(BlockClaims.takenByOther(self.level(),p,self.getUUID(),now()))return false;
        ServerLevel level = self.serverLevel();
        BlockPos feet = self.blockPosition();
        if (p.getY() < feet.getY() - 1) {
            return false;
        }
        // the ground we walk on: only take it where it leaves a shallow dip, never a hole into the dark (or under our feet)
        BlockPos below = p.below();
        if (p.getY() < feet.getY() && (level.getBlockState(below).getCollisionShape(level, below).isEmpty() || !level.getFluidState(below).isEmpty())) {
            return false;
        }
        for (net.minecraft.core.Direction d : net.minecraft.core.Direction.values()) {
            if (level.getFluidState(p.relative(d)).is(net.minecraft.tags.FluidTags.LAVA)) {
                return false;
            }
        }
        return true;
    }
    public final java.util.List<String> optionLog = new java.util.ArrayList<>();

    /** The walls around the feet cannot be dug through quickly (obsidian, bedrock, no fitting tool...). */
    private boolean wallsHard() {
        ServerLevel level = self.serverLevel();
        BlockPos head = self.blockPosition().above();
        for (net.minecraft.core.Direction d : net.minecraft.core.Direction.Plane.HORIZONTAL) {
            BlockPos p = head.relative(d);
            BlockState st = level.getBlockState(p);
            if (st.getCollisionShape(level, p).isEmpty()) {
                continue;
            }
            float hardness = st.getDestroySpeed(level, p);
            if (hardness >= 0 && hardness < 20 && (!st.requiresCorrectToolForDrops() || Equipment.canHarvest(self, st))) {
                return false;
            }
        }
        return true;
    }

    // ------------------------------------------------------------------ looking around

    private void beginLook() {
        long now = now();
        lookCtx = (Senses.isDark(self) ? 1 : 0) + (now - lastThreatSeen < 200 ? 2 : 0);
        lookArm = brain().chooseLook(lookCtx, Config.get(Config.EXPLORATION, 0.35));
        lookStart = now;
        lookBase = perception.discoveries;
        lookHistory.add(Brain.LOOK_SPEEDS[lookArm]);
        if (lookHistory.size() > 50) {
            lookHistory.remove(0);
        }
    }

    /** Turn at the speed chosen for this look-around, glancing up and down a little. */
    private void lookTick() {
        if (lookArm < 0) {
            beginLook();
        }
        float speed = Brain.LOOK_SPEEDS[lookArm];
        float pitch = (float) (Math.sin((now() - lookStart) * 0.08) * 25.0);
        motor.lookAngles(self.getYRot() + speed, pitch);
    }

    /** Score the look-around by how much was newly noticed per second, and learn from it. */
    private void endLook() {
        if (lookArm < 0) {
            return;
        }
        long ticks = now() - lookStart;
        if (ticks >= 10) {
            brain().learnLook(lookCtx, lookArm, (perception.discoveries - lookBase) * 20f / ticks);
        }
        lookArm = -1;
    }

    // ------------------------------------------------------------------ chat: emergencies and calls for help

    public enum Alarm {
        LAVA("lava", true), FIRE("fire", true), DROWNING("drowning", true), EXPLOSION("explosion", true),
        LOW_HEALTH("low_health", true), TRAPPED("trapped", true), OUTNUMBERED("outnumbered", false),
        OUTMATCHED("outmatched", false), STARVING("starving", false);

        public final String key;
        public final boolean urgent;

        Alarm(String key, boolean urgent) {
            this.key = key;
            this.urgent = urgent;
        }
    }

    private boolean hostileWithin(double radius, long now) {
        for (Perception.Seen s : Senses.threats(perception, self, now, radius + 2)) {
            if (Senses.gap(self, s.entity) <= radius) {
                return true;
            }
        }
        return false;
    }

    /** Look at the own situation; if it is an emergency / we are outnumbered, say where, why and how many should come. */
    private void checkAlarms(long now) {
        float hp = self.getHealth() / Math.max(1f, self.getMaxHealth());
        List<Perception.Seen> threats = Senses.threats(perception, self, now, 12);
        Alarm alarm = null;
        Component detail = Component.empty();
        String plainDetail = "";
        int need = 1;
        com.rlclones.clone.BodyTraits traits = com.rlclones.clone.BodyTraits.of(self);
        if (self.isInLava() && !traits.fire()) {
            alarm = Alarm.LAVA;
        } else if (self.isOnFire() && hp < 0.6f && !traits.fire()) {
            alarm = Alarm.FIRE;
        } else if (self.isInWater() && !traits.breathes() && self.getAirSupply() < self.getMaxAirSupply() * Caution.airUp(now)) {
            alarm = Alarm.DROWNING;
        } else if (threats.stream().anyMatch(s -> s.entity instanceof Creeper c && c.getSwellDir() > 0 && s.entity.distanceTo(self) < 5)) {
            alarm = Alarm.EXPLOSION;
        } else if (threats.size() >= 3 || (!threats.isEmpty() && Senses.threatLevel(perception, self, self.getCloneBrain(), now) == 2 && hp > 0.3f)) {
            alarm = threats.size() >= 3 ? Alarm.OUTNUMBERED : Alarm.OUTMATCHED;
            it.unimi.dsi.fastutil.objects.Object2IntLinkedOpenHashMap<net.minecraft.world.entity.EntityType<?>> counts = new it.unimi.dsi.fastutil.objects.Object2IntLinkedOpenHashMap<>();
            float enemyHealth = 0;
            for (Perception.Seen s : threats) {
                counts.mergeInt(s.entity.getType(), 1, Integer::sum);
                if (s.entity instanceof LivingEntity le) {
                    enemyHealth += le.getHealth();
                }
            }
            net.minecraft.network.chat.MutableComponent list = Component.empty();
            StringBuilder plain = new StringBuilder();
            boolean first = true;
            for (var e : counts.object2IntEntrySet()) {
                if (!first) {
                    list.append(", ");
                    plain.append(',');
                }
                first = false;
                list.append(e.getKey().getDescription()).append("×" + e.getIntValue());
                plain.append(net.minecraft.world.entity.EntityType.getKey(e.getKey())).append('=').append(e.getIntValue());
            }
            detail = list;
            plainDetail = plain.toString();
            // one helper per extra enemy (more when hurt), or by how much stronger the enemy is than us
            need = alarm == Alarm.OUTNUMBERED ? Mth.clamp(threats.size() - 1 + (hp < 0.5f ? 1 : 0), 1, 6)
                    : Mth.clamp(Math.round(enemyHealth / Math.max(10f, self.getHealth() + (float) Equipment.attackDamage(self.getMainHandItem()) * 2)), 1, 4);
        } else if (hp <= 0.3f && !threats.isEmpty()) {
            alarm = Alarm.LOW_HEALTH;
            detail = threats.get(0).entity.getType().getDescription();
            plainDetail = threats.get(0).typeId;
            need = threats.size() >= 2 ? 2 : 1;
        } else if (now - escapeFailedAt < 200) {
            alarm = Alarm.TRAPPED;
        } else if (self.getFoodData().getFoodLevel() == 0 && Equipment.bestFoodSlot(self) < 0) {
            alarm = Alarm.STARVING;
        }
        if (alarm == Alarm.OUTNUMBERED || alarm == Alarm.OUTMATCHED || alarm == Alarm.LOW_HEALTH) {
            need = Math.min(10, need + HELP_BONUS); // what the deaths of callers / helpers have taught: ask for more
        }
        if (alarm != null && need > 1) {
            // friends already standing next to us count
            int allies = 0;
            for (Perception.Seen s : perception.visible()) {
                if (s.entity != self && Senses.isAllyOf(s.entity, self) && s.entity.distanceTo(self) < 12) {
                    allies++;
                }
            }
            need = Math.max(1, need - allies);
        }
        // the emergency we called about is over: say so, so nobody comes for nothing
        if (openAlarm != null) {
            if (alarm == null) {
                if (++clearChecks >= 3) {
                    resolve(false);
                }
            } else {
                clearChecks = 0;
            }
        }
        if (alarm == null || now - lastAlarm < 100) {
            return;
        }
        // the same call again only after a while - unless it got worse (more enemies turned up: ask for more)
        boolean worse = alarm == lastAlarmSent && openAlarm != null && need > lastNeed;
        if (now - alarmTimes.getOrDefault(alarm, -100000L) < 600 && !worse) {
            return;
        }
        alarmTimes.put(alarm, now);
        lastAlarm = now;
        boolean urgent = alarm.urgent || (alarm == Alarm.OUTNUMBERED && hp < 0.5f);
        BlockPos p = self.blockPosition();
        String plain = (urgent ? "SOS " : "HELP ") + p.getX() + " " + p.getY() + " " + p.getZ() + " " + alarm.key
                + (plainDetail.isEmpty() ? "" : " " + plainDetail) + " need=" + need;
        Component reason = Component.translatable("rlclones.reason." + alarm.key, detail);
        Chat.say(self, Component.translatable(urgent ? "rlclones.chat.sos" : "rlclones.chat.help", p.getX(), p.getY(), p.getZ(), reason, need), plain);
        lastAlarmSent = alarm;
        lastNeed = need;
        openAlarm = alarm;
        openAlarmPos = p;
        clearChecks = 0;
    }

    public Alarm lastAlarmSent;

    /** Tell everyone the call for help is over (solved, or this clone died) and nobody needs to come any more. */
    private void resolve(boolean died) {
        if (openAlarm == null) {
            return;
        }
        if (!died && ++helpWon >= 3) {
            helpWon = 0;
            helpBonus(-1); // calls that ended well three times over: perhaps fewer would do again
        }
        BlockPos p = openAlarmPos;
        Chat.say(self, Component.translatable(died ? "rlclones.chat.cancel" : "rlclones.chat.resolved", p.getX(), p.getY(), p.getZ()),
                "RESOLVED " + p.getX() + " " + p.getY() + " " + p.getZ() + (died ? " died" : ""));
        alarmTimes.removeLong(openAlarm);
        openAlarm = null;
        clearChecks = 0;
        resolvedSent++;
    }

    /** Read a chat line (from a clone or a real player). */
    public void onChat(net.minecraft.server.level.ServerPlayer sender, String text) {
        onChat(sender,new Chat.Delivery(text));
    }

    void onChat(net.minecraft.server.level.ServerPlayer sender, Chat.Delivery delivery) {
        if (sender.getUUID().equals(self.getUUID()) || Senses.rivals(sender, self)) {
            return; // the other side's calls and news are not for us
        }
        long now = now();
        String t = delivery.text;
        String name = sender.getGameProfile().getName();
        if (t.startsWith("OMW ")) {
            responders.computeIfAbsent(t.substring(4).trim(), k -> new java.util.HashSet<>()).add(sender.getUUID());
            return;
        }
        if (t.startsWith("HAZARD ")) {
            String[] parts = t.split(" ");
            if (parts.length >= 3 && parts[2].startsWith("to=")
                    && java.util.Arrays.asList(parts[2].substring(3).split(",")).contains(self.getGameProfile().getName())) {
                if (!brain().isHarmful(parts[1]) && !brain().provenSafe(parts[1])) {
                    brain().learnHarmful(parts[1]);
                    hazardsReceived++;
                }
            }
            return;
        }
        if (t.startsWith("SAFE ")) {
            String id = t.substring(5).trim();
            if (brain().isHarmful(id)) {
                correctHarmful(id, false); // a friend stood on it for a long time unhurt
            }
            return;
        }
        if (expedition.onChat(sender, t, now)) {
            return;
        }
        if (itemAid.onChat(sender, t, now) || structures.onChat(t) || persona.onChat(sender, t, now)) {
            return;
        }
        if (foodAid.onChat(sender, t, now)) {
            return;
        }
        if (discovery.onChat(t)) {
            return;
        }
        if (delivery.resolved()) {
            requests.removeIf(q -> q.from().equals(sender.getUUID()));
            responders.remove(name);
            if (answering != null && answering.from().equals(sender.getUUID())) {
                answering = null;
                cancelledHelp++;
            }
            return;
        }
        Chat.Request r = delivery.request(sender, now);
        if (r == null) {
            return;
        }
        requests.removeIf(q -> q.from().equals(r.from()));
        requests.add(r);
        while (requests.size() > 6) {
            requests.remove(0);
        }
    }

    public int cancelledHelp;

    /** Helpers asked for on top of the estimate: up by one when a caller / a helper dies in the fight, down by one after three calls that ended well (all clones share it). */
    private static volatile int HELP_BONUS;
    private int helpWon;

    private static synchronized void helpBonus(int d) {
        HELP_BONUS = Mth.clamp(HELP_BONUS + d, 0, 6);
    }

    public static int helpBonus() {
        return HELP_BONUS;
    }

    public List<Chat.Request> requests() {
        return requests;
    }

    /** The call for help this clone should answer: nearest / most urgent one that does not have enough helpers yet. */
    public Chat.Request activeRequest() {
        long now = now();
        requests.removeIf(r -> now - r.tick() > 1200);
        Chat.Request best = null;
        double bestScore = Double.MAX_VALUE;
        for (Chat.Request r : requests) {
            if (r.dimension() != self.level().dimension()) {
                continue;
            }
            double d = r.pos().distanceTo(self.position());
            if (d > 160) {
                continue;
            }
            java.util.Set<java.util.UUID> coming = responders(r.fromName());
            if (!coming.contains(self.getUUID()) && coming.size() >= r.need()) {
                continue; // enough people are already on their way
            }
            double score = d - (r.urgent() ? 32 : 0);
            if (score < bestScore) {
                bestScore = score;
                best = r;
            }
        }
        return best;
    }

    public boolean hasHelpRequest() {
        return activeRequest() != null;
    }

    private boolean runHelp() {
        Chat.Request r = activeRequest();
        if (r == null) {
            answering = null;
            return true; // resolved (or enough others went): stop, do not show up for nothing
        }
        if (answering != r) {
            answering = r;
            java.util.Set<java.util.UUID> coming = responders.computeIfAbsent(r.fromName(), k -> new java.util.HashSet<>());
            if (coming.add(self.getUUID())) {
                Chat.say(self, Component.translatable("rlclones.chat.coming", r.fromName()), "OMW " + r.fromName());
            }
        }
        if (self.position().distanceTo(r.pos()) <= 5 && Math.abs(self.getY()-r.pos().y) <= 2.0) {
            optionReward += 1.0f; // arrived to help: team reward
            requests.remove(r);
            answering = null;
            return true;
        }
        if (defense.navigateHelp(r.pos(),now())) return false;
        motor.navigate(r.pos(), 1.5, true);
        if(motor.stuckCount()>4){responders(r.fromName()).remove(self.getUUID());answering=null;return true;}
        return false;
    }

    // ------------------------------------------------------------------ harmful blocks

    private static final java.util.Set<net.minecraft.resources.ResourceKey<net.minecraft.world.damagesource.DamageType>> NOT_FROM_BLOCKS = java.util.Set.of(
            net.minecraft.world.damagesource.DamageTypes.FALL, net.minecraft.world.damagesource.DamageTypes.DROWN,
            net.minecraft.world.damagesource.DamageTypes.STARVE, net.minecraft.world.damagesource.DamageTypes.IN_WALL,
            net.minecraft.world.damagesource.DamageTypes.OUTSIDE_BORDER, net.minecraft.world.damagesource.DamageTypes.FELL_OUT_OF_WORLD,
            net.minecraft.world.damagesource.DamageTypes.GENERIC_KILL, net.minecraft.world.damagesource.DamageTypes.CRAMMING,
            net.minecraft.world.damagesource.DamageTypes.FLY_INTO_WALL, net.minecraft.world.damagesource.DamageTypes.WITHER,
            net.minecraft.world.damagesource.DamageTypes.DRY_OUT, net.minecraft.world.damagesource.DamageTypes.LIGHTNING_BOLT,
            net.minecraft.world.damagesource.DamageTypes.ON_FIRE, net.minecraft.world.damagesource.DamageTypes.LAVA,
            net.minecraft.world.damagesource.DamageTypes.EXPLOSION, net.minecraft.world.damagesource.DamageTypes.PLAYER_EXPLOSION,
            net.minecraft.world.damagesource.DamageTypes.FIREWORKS, net.minecraft.world.damagesource.DamageTypes.SONIC_BOOM,
            net.minecraft.world.damagesource.DamageTypes.INDIRECT_MAGIC, net.minecraft.world.damagesource.DamageTypes.THORNS,
            net.minecraft.world.damagesource.DamageTypes.BAD_RESPAWN_POINT, net.minecraft.world.damagesource.DamageTypes.FALLING_BLOCK,
            net.minecraft.world.damagesource.DamageTypes.FALLING_ANVIL, net.minecraft.world.damagesource.DamageTypes.FALLING_STALACTITE);

    /** Blocks the clone is standing on or touching right now. */
    private java.util.Set<BlockPos> touching() {
        java.util.Set<BlockPos> out = new java.util.LinkedHashSet<>();
        out.add(self.getOnPos().immutable());
        net.minecraft.world.phys.AABB box = self.getBoundingBox().inflate(0.05);
        BlockPos.betweenClosedStream(box).forEach(p -> {
            if (!self.level().getBlockState(p).isAir()) {
                out.add(p.immutable());
            }
        });
        return out;
    }

    /**
     * Took damage without an attacker. Known block damage (magma = hot floor, cactus, berry bush, campfire...) is pinned
     * on the block that caused it right away; unknown damage (e.g. infection blocks from mods) on the block that was
     * touched every time it happened and never while standing around unhurt.
     */
    public void onEnvironmentDamage(DamageSource source) {
        long now = now();
        lastEnvHurt = now;
        ServerLevel level = self.serverLevel();
        if (source.is(net.minecraft.world.damagesource.DamageTypes.IN_FIRE)) {
            lastFireHurt = now;
        }
        if (source.is(net.minecraft.world.damagesource.DamageTypes.IN_FIRE) && now - lastFireLog > 40) {
            lastFireLog = now;
            StringBuilder hot = new StringBuilder();
            for (BlockPos p : BlockPos.betweenClosed(self.blockPosition().offset(-2, -1, -2), self.blockPosition().offset(2, 2, 2))) {
                if (burning(level, p)) {
                    hot.append(p.subtract(self.blockPosition()).toShortString()).append(' ').append(level.getBlockState(p).getBlock().getDescriptionId().replace("block.minecraft.", "")).append("; ");
                }
            }
            com.rlclones.RLClones.LOGGER.info("FIRE-HIT {} at {} box={} option={} hp={} onFire={} hot=[{}] idle={}", self.getGameProfile().getName(), self.blockPosition().toShortString(),
                    self.getBoundingBox().toString(), option, (int) self.getHealth(), self.isOnFire(), hot, idleWhy);
        }
        if (NOT_FROM_BLOCKS.stream().anyMatch(source::is)) {
            return;
        }
        java.util.Set<BlockPos> culprits = new java.util.LinkedHashSet<>();
        if (source.is(net.minecraft.world.damagesource.DamageTypes.HOT_FLOOR)) {
            culprits.add(self.getOnPos());
        } else if (source.is(net.minecraft.world.damagesource.DamageTypes.CACTUS) || source.is(net.minecraft.world.damagesource.DamageTypes.SWEET_BERRY_BUSH)
                || source.is(net.minecraft.world.damagesource.DamageTypes.IN_FIRE) || source.is(net.minecraft.world.damagesource.DamageTypes.FREEZE)
                || source.is(net.minecraft.world.damagesource.DamageTypes.STALAGMITE)) {
            for (BlockPos p : touching()) {
                BlockState st = level.getBlockState(p);
                boolean match = source.is(net.minecraft.world.damagesource.DamageTypes.CACTUS) ? st.getBlock() instanceof net.minecraft.world.level.block.CactusBlock
                        : source.is(net.minecraft.world.damagesource.DamageTypes.SWEET_BERRY_BUSH) ? st.getBlock() instanceof net.minecraft.world.level.block.SweetBerryBushBlock
                        : source.is(net.minecraft.world.damagesource.DamageTypes.FREEZE) ? st.is(net.minecraft.world.level.block.Blocks.POWDER_SNOW)
                        : source.is(net.minecraft.world.damagesource.DamageTypes.STALAGMITE) ? st.getBlock() instanceof net.minecraft.world.level.block.PointedDripstoneBlock
                        : st.is(net.minecraft.tags.BlockTags.FIRE) || st.is(net.minecraft.tags.BlockTags.CAMPFIRES);
                if (match) {
                    culprits.add(p);
                }
            }
        } else {
            if ((source.is(net.minecraft.world.damagesource.DamageTypes.MAGIC) || source.is(net.minecraft.world.damagesource.DamageTypes.GENERIC))
                    && (self.hasEffect(net.minecraft.world.effect.MobEffects.POISON) || self.hasEffect(net.minecraft.world.effect.MobEffects.HARM))) {
                return;
            }
            unknownHurts++;
            java.util.Set<String> seen = new java.util.HashSet<>();
            for (BlockPos p : touching()) {
                String id = Perception.blockId(level.getBlockState(p));
                if (seen.add(id)) {
                    suspects.addTo(id, 1);
                }
            }
            for (var e : suspects.object2IntEntrySet()) {
                // present every time it hurt (at least 3 times) and hardly ever stood on safely
                if (e.getIntValue() >= 3 && e.getIntValue() >= unknownHurts - 1 && safeGround.getInt(e.getKey()) < 3) {
                    for (BlockPos p : touching()) {
                        if (Perception.blockId(level.getBlockState(p)).equals(e.getKey())) {
                            culprits.add(p);
                        }
                    }
                }
            }
        }
        for (BlockPos p : culprits) {
            BlockState st = level.getBlockState(p);
            if (st.isAir()) {
                continue;
            }
            String id = Perception.blockId(st);
            boolean known = brain().isHarmful(id);
            brain().learnHarmful(id);
            perception.noteBlock(p);
            if (!known) {
                hazardsLearned++;
                Chat.say(self, Component.translatable("rlclones.chat.hazard_learned", st.getBlock().getName()), "HAZARD_LEARNED " + id);
            }
        }
    }

    private boolean safeToRemove(BlockPos p) {
        ServerLevel level = self.serverLevel();
        for (net.minecraft.core.Direction d : net.minecraft.core.Direction.values()) {
            if (level.getFluidState(p.relative(d)).is(net.minecraft.tags.FluidTags.LAVA)) {
                return false;
            }
        }
        BlockState st = level.getBlockState(p);
        if (st.getDestroySpeed(level, p) < 0 || !self.mayInteract(level, p)) {
            return false;
        }
        // do not dig the floor away above a drop or lava
        BlockPos below = p.below();
        return !level.getBlockState(below).isAir() || !self.getBoundingBox().inflate(0.3, 1, 0.3).intersects(new net.minecraft.world.phys.AABB(p));
    }

    /** Seconds of touching a block believed harmful without getting hurt (block id -> samples). */
    private final it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap<String> harmlessContact = new it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap<>();
    /** Harmful-block beliefs corrected after long harmless contact (diagnostics, tests). */
    public int hazardsCorrected;

    /** Diagnostics: the harmless-contact samples so far for {@code id}. */
    public int harmlessSamples(String id) {
        return harmlessContact.getInt(id);
    }
    private static final int HARMLESS_SAMPLES = 6;

    /**
     * A block thought harmful that the clone keeps standing on / touching without ever getting hurt was a mistake:
     * after a few seconds of harmless contact the belief is dropped (and the others are told).
     */
    private void judgeHarmfulContact(long now) {
        if (ticksLived < 100 || self.isCreative() || self.isSpectator() || self.hasEffect(net.minecraft.world.effect.MobEffects.FIRE_RESISTANCE)
                || self.hasEffect(net.minecraft.world.effect.MobEffects.DAMAGE_RESISTANCE) && self.getEffect(net.minecraft.world.effect.MobEffects.DAMAGE_RESISTANCE).getAmplifier() >= 4) {
            return; // protected: no harm proves nothing
        }
        if (now - lastEnvHurt <= 40) {
            harmlessContact.clear(); // it did hurt
            return;
        }
        ServerLevel level = self.serverLevel();
        java.util.Set<String> touched = new java.util.HashSet<>();
        BlockPos floor = self.getOnPos();
        for (BlockPos p : touching()) {
            if (p.equals(floor) && (self.isSteppingCarefully() || !self.onGround())) {
                continue; // sneaking over it (magma does nothing then) / not really on it
            }
            String id = Perception.blockId(level.getBlockState(p));
            if (brain().isHarmful(id)) {
                touched.add(id);
            }
        }
        for (String id : touched) {
            if (harmlessContact.addTo(id, 1) + 1 >= HARMLESS_SAMPLES) {
                harmlessContact.removeInt(id);
                correctHarmful(id, true);
            }
        }
    }

    private void correctHarmful(String id, boolean tell) {
        brain().unlearnHarmful(id);
        hazardsCorrected++;
        java.util.List<BlockPos> stale = new java.util.ArrayList<>();
        for (var e : perception.blocks().entrySet()) {
            if (e.getValue() == Perception.BlockKind.HARMFUL && Perception.blockId(self.level().getBlockState(e.getKey())).equals(id)) {
                stale.add(e.getKey());
            }
        }
        stale.forEach(perception::forgetBlock);
        if (cleanTarget != null && Perception.blockId(self.level().getBlockState(cleanTarget)).equals(id)) {
            cleanTarget = null;
        }
        if (tell) {
            net.minecraft.world.level.block.Block block = net.minecraftforge.registries.ForgeRegistries.BLOCKS.getValue(new net.minecraft.resources.ResourceLocation(id));
            Chat.say(self, Component.translatable("rlclones.chat.hazard_safe", block == null ? Component.literal(id) : block.getName()), "SAFE " + id);
        }
    }

    /** Harmful-block housekeeping: remember safe ground, remove hazards in sight, tell nearby clones what hurts. */
    private void hazardTick(long now) {
        long phase = now + self.getId();
        if (phase % 20 == 10 && !brain().harmfulBlocks().isEmpty()) {
            judgeHarmfulContact(now);
        }
        if (phase % 20 == 0 && self.onGround() && now - lastEnvHurt > 60 && safeGround.size() < 512) {
            safeGround.addTo(Perception.blockId(self.level().getBlockState(self.getOnPos())), 1);
        }
        if (phase % 100 == 0) {
            shareHazards();
        }
        if (phase % 20 == 0 && !brain().harmfulBlocks().isEmpty()) {
            perception.scanForHarmful(8);
        }
        if (now - cleanWindowStart > 1200) {
            cleanWindowStart = now;
            cleanedInWindow = 0;
        }
        if (cleanTarget != null || escaping || phase % 20 != 0 || cleanedInWindow >= 16 || !Config.get(Config.ALLOW_BLOCK_BREAKING, true)
                || self.containerMenu != self.inventoryMenu || option == Option.FIGHT || option == Option.FLEE || motor.isFlying()
                || self.level().dimensionType().ultraWarm() // (the Nether is full of magma, with lava behind it: soak, one dug itself into that)
                || self.isInLava() || hostileWithin(8, now) || brain().harmfulBlocks().isEmpty()) {
            return;
        }
        BlockPos best = null;
        double bestD = 10 * 10;
        for (var e : perception.blocks().entrySet()) {
            if (e.getValue() != Perception.BlockKind.HARMFUL) {
                continue;
            }
            double d = e.getKey().distToCenterSqr(self.position());
            if (d < bestD && !notToClean.contains(e.getKey()) && !self.level().getBlockState(e.getKey()).is(net.minecraft.tags.BlockTags.CAMPFIRES) // (a campfire is a tool: left standing, like a furnace)
                    && brain().isHarmful(Perception.blockId(self.level().getBlockState(e.getKey()))) && safeToRemove(e.getKey())) {
                bestD = d;
                best = e.getKey();
            }
        }
        if (best != null) {
            cleanTarget = best;
            cleanTicks = 0;
            motor.resetStuck();
            cleanLog("start" + best.toShortString());
        }
    }

    private final StringBuilder cleanLog = new StringBuilder();

    private void cleanLog(String event) {
        if (cleanLog.length() < 600) {
            cleanLog.append(now()).append(':').append(event).append(' ');
        }
    }

    /** Diagnostics of the harmful-block clean-up (for tests). */
    public String hazardDebug() {
        return "clean=" + cleanTarget + " ticks=" + cleanTicks + " escaping=" + escaping + " option=" + option + " log=" + cleanLog
                + " seen=" + perception.blocks().entrySet().stream().filter(e -> e.getValue() == Perception.BlockKind.HARMFUL)
                .map(e -> e.getKey().toShortString()).toList() + " pos=" + self.position() + " pitch=" + self.getXRot();
    }

    private void cleanUp() {
        if(BlockClaims.takenByOther(self.level(),cleanTarget,self.getUUID(),now())){cleanTarget=null;motor.resetMining();return;}
        ServerLevel level = self.serverLevel();
        BlockState st = level.getBlockState(cleanTarget);
        if (st.isAir() || !brain().isHarmful(Perception.blockId(st))) {
            cleanLog("gone");
            perception.forgetBlock(cleanTarget);
            cleanTarget = null;
            return;
        }
        if (++cleanTicks > 400 || hostileWithin(6, now())) {
            cleanLog(cleanTicks > 400 ? "timeout" : "hostile");
            if (cleanTicks > 400) {
                notToClean.add(cleanTarget);
                cleanedInWindow = 16; // (a cave full of dripstone: not one after the other)
            }
            perception.forgetBlock(cleanTarget);
            cleanTarget = null;
            motor.resetMining();
            return;
        }
        Vec3 c = Vec3.atCenterOf(cleanTarget);
        if (self.getEyePosition().distanceTo(c) > Motor.BLOCK_REACH - 0.5) {
            // walk to where one can stand next to / on it (a path into the solid block itself does not exist)
            motor.navigate(motor.approachPoint(cleanTarget), 1.5, false);
            if (motor.stuckCount() > 6) {
                cleanLog("stuck");
                notToClean.add(cleanTarget);
                perception.forgetBlock(cleanTarget);
                cleanTarget = null;
            }
            return;
        }
        motor.stop();
        Equipment.select(self, Equipment.bestToolSlot(self, st));
        if (motor.mine(cleanTarget)) {
            hazardsCleaned++;
            cleanedInWindow++;
            stepReward += 0.5f;
            perception.forgetBlock(cleanTarget);
            cleanTarget = null;
        }
    }

    /** Clones standing nearby that do not know a block is harmful get told (in chat, by name). */
    private void shareHazards() {
        Brain mine = brain();
        if (mine.harmfulBlocks().isEmpty()) {
            return;
        }
        java.util.Map<String, List<String>> lacking = new java.util.LinkedHashMap<>();
        long now = self.level().getGameTime();
        for (Perception.Seen s : perception.remembered()) {
            // seen in the last few seconds: still around even if we just looked away
            if (now - s.lastSeen > 200 || !(s.entity instanceof ClonePlayer other) || other == self || !other.isAlive() || other.distanceTo(self) > 16
                    || other.getCloneBrain() == null || other.getCloneBrain() == mine) {
                continue;
            }
            for (String id : mine.harmfulBlocks()) {
                if (!other.getCloneBrain().isHarmful(id)) {
                    lacking.computeIfAbsent(id, k -> new java.util.ArrayList<>()).add(other.getGameProfile().getName());
                }
            }
        }
        lacking.forEach((id, names) -> {
            net.minecraft.world.level.block.Block block = net.minecraftforge.registries.ForgeRegistries.BLOCKS.getValue(new net.minecraft.resources.ResourceLocation(id));
            Component blockName = block == null ? Component.literal(id) : block.getName();
            Chat.say(self, Component.translatable("rlclones.chat.hazard", blockName, String.join(", ", names)), "HAZARD " + id + " to=" + String.join(",", names));
            hazardsShared += names.size();
        });
    }

    // ------------------------------------------------------------------ extra options (chests, farming, expeditions)

    /**
     * An escape from a pit begins here. Begun three times within 3 blocks in 2400 ticks it is a loop (out, back for the ore
     * or the stairs, in again): the ores about are left alone for a while, the stairs here are given up, and getting out now
     * means getting well away. Returns how far away (0 = out of the cell is enough).
     */
    public int onEscapeStart(long now) {
        BlockPos at = self.blockPosition();
        if (lastEscapeAt != null && lastEscapeAt.distManhattan(at) <= 3 && now - lastEscapeTick < 2400) {
            escapeRepeat++;
        } else {
            escapeRepeat = 1;
        }
        lastEscapeAt = at;
        lastEscapeTick = now;
        if (escapeRepeat < 3) {
            return 0;
        }
        stairs.avoidNear(at, 10, now + 6000);
        for (java.util.Map.Entry<BlockPos, Perception.BlockKind> e : perception.blocks().entrySet()) {
            if (e.getValue() == Perception.BlockKind.ORE && e.getKey().distManhattan(at) <= 8) {
                skipBlocks.put(e.getKey().immutable(), now + 1200); // (forgotten after 1200 more ticks)
            }
        }
        return 6;
    }

    public boolean skipped(BlockPos p) {
        return skipBlocks.containsKey(p);
    }

    /** An option has ended (D-4): three in a row that came to nothing in a tick are left out for 600 ticks. */
    public void noteOptionEnd(Option o, int ticks, float reward, boolean died, long now) {
        if (!CHURN_OPTIONS.contains(o)) {
            return;
        }
        if (!died && ticks >= o.maxTicks && reward < 0 && IDLE_WORK.contains(o)) {
            if (idleWork == o) { // all the time it had, twice running, and nothing whatever came of it (soak: 16000 ticks of field work on one spot, starving)
                optionCooldown[o.ordinal()] = now + 6000;
                churnCooldowns++;
            }
            idleWork = idleWork == o ? null : o;
        } else if (reward > 0) {
            idleWork = null;
        }
        if (!died && ticks <= 1 && Math.abs(reward) < 0.01f) {
            if (churnOption == o) {
                churnRun++;
            } else {
                churnOption = o;
                churnRun = 1;
            }
            if (churnRun >= 3) {
                optionCooldown[o.ordinal()] = now + 600;
                churnRun = 0;
                churnCooldowns++;
            }
        } else if (ticks > 5) {
            churnOption = null;
            churnRun = 0;
        }
    }

    public boolean cooledDown(Option o, long now) {
        return now < optionCooldown[o.ordinal()];
    }

    /** Hungry and nothing to eat: no trips, no digging, food first. */
    private long scoutAfter = 3000;
    private int scouts;

    /** Early on, a clone with a pickaxe and some food that knows of no village goes to look for one alone (up to 3 tries, 9000 ticks apart). */
    private boolean villageScoutWanted(long now) {
        return scouts < 3 && persona.mayScout() && now >= scoutAfter && !expedition.isLeading() && !expedition.villageKnown && !structures.villageKnown && !trading.met
                && Progression.need(self) != Progression.Need.WOOD && !hungryNoFood() && FoodAid.foodItems(self) >= 2
                && self.getHealth() >= self.getMaxHealth() * 0.9f && ticksLived < 60000 && !deepDown();
    }

    /** Seven of the ten blocks above us are solid ground: no place to set out on a trip from. */
    private boolean deepDown() {
        int solid = 0;
        for (int i = 2; i < 12; i++) {
            BlockPos p = self.blockPosition().above(i);
            solid += self.level().getBlockState(p).isCollisionShapeFullBlock(self.level(), p) ? 1 : 0;
        }
        return solid >= 7;
    }

    /** Under three food items and not full: the next dig or trip would start hungry. */
    private boolean leanOnFood() {
        return !self.isCreative() && FoodAid.foodItems(self) < 2 && self.getFoodData().getFoodLevel() < 10;
    }

    boolean hungryNoFood() {
        return !self.isCreative() && self.getFoodData().getFoodLevel() < (wounded(0.5f) ? 18 : Caution.level(Caution.HUNGER, now()) >= 1 ? 11 : 8) && FoodAid.foodItems(self) == 0 && !Senses.hasFood(self);
    }

    /** Iron / diamonds are still to be found, there is depth left to dig for them, and the last digs did not all get nowhere. */
    /** Only a wooden pickaxe and no stone in sight: a staircase down through the dirt gets to it (and the cobblestone comes of the digging). */
    /** Not to break off a dig for a better pickaxe again before this (there may be no room for the table). */
    private long upgradeStop;

    /** Out of doors, or nearly. */
    private boolean depth0() {
        return self.level().canSeeSky(self.blockPosition()) || self.level().getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, self.getBlockX(), self.getBlockZ()) - self.getBlockY() <= 3;
    }

    private boolean stoneDig(int mask) {
        return Progression.need(self) == Progression.Need.STONE && (mask & Option.QUARRY.bit()) == 0 && Config.get(Config.ALLOW_BLOCK_BREAKING, true);
    }

    private boolean digPending(long now) {
        // (soak: nine of twelve starved deep down with food 0: no diving, and no going on, on an empty stomach with no food in the bag; 14 / 2 was too strict: no iron at all)
        return now >= digBackoffUntil && Progression.digWanted(self) && (self.getFoodData().getFoodLevel() >= 10 || FoodAid.foodItems(self) >= 1) && stairs.pending();
    }

    private void markDigStart() {
        digStartY = self.getBlockY();
        digStartShort = Progression.ironShort(self) + Progression.diamondShort(self);
        digStartTunnel = stairs.tunnelDug;
    }

    private void noteDigEnd(long now, boolean died) {
        lastDigEnd = now;
        if (died) {
            return;
        }
        boolean progress = digStartY - self.getBlockY() >= 4 || stairs.tunnelDug - digStartTunnel >= 8
                || digStartShort - (Progression.ironShort(self) + Progression.diamondShort(self)) > 0;
        if (progress) {
            digFails = 0;
        } else if (++digFails >= 3) {
            digFails = 0;
            digBackoffUntil = now + 6000; // three digs in a row got nowhere: other things for a while
        }
    }

    /**
     * Iron or diamonds are what is missing and there is depth left: go and dig (a staircase, or a shaft), unless it is
     * not the time (hurt, hungry, no wood for a table): then what is missing first. Null = nothing to pull.
     */
    @Nullable
    private Option digDrive(long now, int mask) {
        boolean stairsOk = (mask & Option.STAIRS.bit()) != 0;
        boolean shaftOk = (mask & Option.SHAFT.bit()) != 0;
        if (!(stairsOk || shaftOk)) {
            return null;
        }
        if (!digPending(now)) {
            if (Progression.digWanted(self)) {
                digGate.merge(now < digBackoffUntil ? "backoff" : stairs.pending() ? "notPending" : "noDepthLeft", 1, Integer::sum);
            }
            return null;
        }
        if (now - lastDigEnd < (digFails == 0 ? 60 : 300)) { // (1200 before: the soak asked 7 times for every time it went; three digs that get nowhere already bring a 6000-tick backoff)
            digGate.merge("cooldown", 1, Integer::sum);
            return null;
        }
        if (self.getHealth() < self.getMaxHealth() * 0.7f) {
            digGate.merge("health", 1, Integer::sum);
            return null;
        }
        if (self.getFoodData().getFoodLevel() < 10 && FoodAid.foodItems(self) < 2 || self.getFoodData().getFoodLevel() < 15 && FoodAid.foodItems(self) == 0) { // enough for a long way down (nothing in the bag: the gauge alone is not, 6 of 7 soak deaths were deep down with no food at all): food first (the clone eats on its own when hungry)
            digGate.merge("food", 1, Integer::sum);
            if ((mask & Option.HUNT.bit()) != 0) {
                return Option.HUNT;
            }
            return (mask & Option.FARM.bit()) != 0 ? Option.FARM : null;
        }
        if (Crafting.woodUnits(self) < 8 && (mask & Option.GATHER_WOOD.bit()) != 0) { // a spare pickaxe's worth and a table
            digGate.merge("wood", 1, Integer::sum);
            return Option.GATHER_WOOD; // a table, sticks, ladders: from wood
        }
        if ((mask & Option.GATHER_WOOD.bit()) != 0 && crafting.lightFirst()) {
            digGate.merge("light", 1, Integer::sum);
            return Option.GATHER_WOOD; // charcoal for torches: without a light every dig turned back twelve steps down (half of all digs of the soak)
        }
        digGate.merge("go", 1, Integer::sum);
        digDrives++;
        return stairsOk ? Option.STAIRS : Option.SHAFT;
    }

    /** Why the dig drive did (go) or did not (the rest) send the clone digging, each time it was asked while iron / diamonds were wanted (soak). */
    public final java.util.Map<String, Integer> digGate = new java.util.TreeMap<>();

    private boolean othersOnline() {
        for (net.minecraft.server.level.ServerPlayer p : self.getServer().getPlayerList().getPlayers()) {
            if (p != self && p.isAlive() && p.level() == self.level() && !p.isSpectator()) {
                return true;
            }
        }
        return false;
    }

    /** Real work: while any of these is possible, the clone is not "out of things to do". */
    private static final int BUSY_OPTIONS = Option.HELP.bit() | Option.STORE.bit() | Option.FETCH.bit() | Option.LOOT.bit() | Option.FARM.bit()
            | Option.EXPEDITION.bit() | Option.JOIN.bit() | Option.QUARRY.bit() | Option.BREW.bit() | Option.ANIMALS.bit() | Option.SALVAGE.bit()
            | Option.PORTAL.bit() | Option.QUEST.bit() | Option.FEED.bit() | Option.BREED.bit() | Option.FIGHT.bit() | Option.FLEE.bit() | Option.EAT.bit()
            | Option.GATHER_WOOD.bit() | Option.MINE.bit() | Option.CRAFT.bit();

    /** Options only a clone knows about itself (read from chat / its own plans). */
    private long extraTick = Long.MIN_VALUE;
    private int extraInv = -1;
    private long extraSeen = Long.MIN_VALUE;
    private int extraCached;

    /**
     * Options only this clone knows about. Asked by the clone itself and by every clone watching it (imitation), so
     * the answer is kept for the rest of the tick unless the bag or what it sees changed meanwhile.
     */
    public int extraOptions(long now) {
        int inv = self.getInventory().getTimesChanged();
        if (now == extraTick && inv == extraInv && perception.lastUpdate() == extraSeen) {
            return extraCached;
        }
        extraCached = computeExtraOptions(now);
        extraTick = now;
        extraInv = inv;
        extraSeen = perception.lastUpdate();
        return extraCached;
    }

    /** For the clones that watch this one: they ask at any moment, several of them, and what it could have done a second ago will do. */
    public int extraOptionsSeen(long now) {
        return extraTick > 0 && now - extraTick < 20 ? extraCached : extraOptions(now);
    }

    private int computeExtraOptions(long now) {
        int mask = 0;
        if (hasHelpRequest()) {
            mask |= Option.HELP.bit();
        }
        if (self.containerMenu == self.inventoryMenu) {
            if (storage.canStore() && !hungryNoFood()) { // (a starving clone looks for food first: the soak deaths were all STORE with food 0)
                mask |= Option.STORE.bit();
            }
            if (storage.canFetch()) {
                mask |= Option.FETCH.bit();
            }
            if (storage.canLoot()) {
                mask |= Option.LOOT.bit();
            }
        }
        if (farming.hasWork() || water.hasWork()) {
            mask |= Option.FARM.bit(); // a field to work, or water to bring home for one
        }
        // iron / diamonds to dig for, a stone pickaxe still to make, or no food for a trip: no new trips
        boolean homeBody = digPending(now) || hungryNoFood() || leanOnFood() || Progression.need(self) == Progression.Need.STONE;
        if ((expedition.isLeading() && !hungryNoFood()) || (!homeBody && persona.mayScout() && expedition.canLead(now) && othersOnline() && !deepDown()) || villageScoutWanted(now)) {
            mask |= Option.EXPEDITION.bit();
        }
        if ((expedition.joinedOffer() != null && !hungryNoFood()) || (!homeBody && expedition.canJoin(now))) { // (soak: trips went on with food 0 and the party starved)
            mask |= Option.JOIN.bit();
        }
        if (Config.get(Config.ALLOW_BLOCK_BREAKING, true) && Crafting.stoneNeeded(self) > 0
                && Senses.hasKnownResource(perception, self, Perception.BlockKind.STONE, Progression.need(self) == Progression.Need.STONE ? 40 : 16)) {
            mask |= Option.QUARRY.bit();
        }
        if (discovery.canDiscover()) {
            mask |= Option.DISCOVER.bit();
        }
        if (self.containerMenu == self.inventoryMenu && brewing.hasWork(now)) {
            mask |= Option.BREW.bit();
        }
        if (self.onGround() && animals.hasWork()) {
            mask |= Option.ANIMALS.bit();
        }
        if (fishing.canFish()) {
            mask |= Option.FISH.bit();
        }
        if (needWood() && Senses.nearestBlock(perception, self, Perception.BlockKind.WOOD, 24, p -> harvestable(Perception.BlockKind.WOOD, p)) != null) {
            mask |= Option.SALVAGE.bit();
        }
        if (self.onGround() && portals.hasWork()) {
            mask |= Option.PORTAL.bit();
        }
        if (endgame.hasWork(now)) {
            mask |= Option.QUEST.bit();
        }
        if (civicWork.canHelp() || foodAid.canHelp() || itemAid.canHelp()) {
            mask |= Option.FEED.bit(); // food for the starving, or what a friend asked for
        }
        if (breeding.canStart()) {
            mask |= Option.BREED.bit();
        }
        if (!hungryNoFood() && stairs.wanted() && !(endgame.shortOfFood() && depth0()) /* (no game down there: food first, and then down for good) */ && (option == Option.STAIRS || diggersNear(24) < MAX_DIGGERS)) {
            mask |= Option.STAIRS.bit(); // (when idle, or while iron / diamonds are to be had: see startOption)
        }
        if (!hungryNoFood() && shafts.wanted() && !(endgame.shortOfFood() && depth0())) {
            mask |= Option.SHAFT.bit(); // the other way down (same)
        }
        if (achievements.hasGoal(now)) {
            mask |= Option.ACHIEVE.bit();
        }
        Player fav = foodAid.favourite(64);
        if (fav != null && fav.distanceTo(self) > 5) {
            mask |= Option.FOLLOW.bit();
        }
        return mask;
    }

    /** No wood at all, and no tree in sight. */
    private boolean needWood() {
        int wood = 0;
        for (ItemStack s : self.getInventory().items) {
            if (s.is(net.minecraft.tags.ItemTags.PLANKS) || s.is(net.minecraft.tags.ItemTags.LOGS)) {
                wood += s.getCount();
            }
        }
        return wood == 0 && Config.get(Config.ALLOW_BLOCK_BREAKING, true) && !Senses.hasKnownResource(perception, self, Perception.BlockKind.LOG, 32);
    }

    private boolean runStorage() {
        int before = storage.deposits + storage.withdrawals + storage.lootings;
        Storage.Status st = storage.tick();
        optionReward += (storage.deposits + storage.withdrawals + storage.lootings - before) * 1.5f;
        return st != Storage.Status.WORKING;
    }

    private boolean runFarm() {
        if (farmWater) {
            WaterSource.Status ws = water.tick();
            if (ws == WaterSource.Status.DONE) {
                optionReward += 5f; // water by the base for good
            }
            return ws != WaterSource.Status.WORKING;
        }
        int before = farming.tilled + farming.planted + farming.harvested + farming.soilMade + farming.torchesPlaced;
        Farming.Status st = farming.tick(passed);
        optionReward += (farming.tilled + farming.planted + farming.harvested + farming.soilMade + farming.torchesPlaced - before) * 0.5f;
        if (farming.needTorch) {
            farming.needTorch = false;
            if (Crafting.torchMakeable(self)) {
                crafting.forcedTarget = Items.TORCH; // too dark for crops: a torch first
                nextOption = Option.CRAFT;
                return true;
            }
            itemAid.need(Items.TORCH, 4);
        }
        return st != Farming.Status.WORKING;
    }

    /** Only perceive and learn from others (used when the clone's own AI is switched off). */
    public void passiveTick() {
        survival.cancel();
        safeTrials.stop();
        long now = now();
        if (option != null) {
            finishOption(false);
        }
        if (((now + self.getId()) & 3) == 0) {
            perception.update(now);
            observeWorld(now);
            watcher.update(now);
        }
    }

    private void trackRewards() {
        float hp = self.getHealth();
        if (lastHealth >= 0) {
            float dh = hp - lastHealth;
            if (dh < 0) {
                stepReward += dh * 1.5f;
                optionReward += dh;
                if (action == CombatAction.PILLAR && self.getLastDamageSource() != null && self.getLastDamageSource().is(net.minecraft.tags.DamageTypeTags.IS_PROJECTILE)) {
                    stepReward += dh * 3f; // building up in a shooter's line of sight: each arrow taken there teaches that it is a poor answer
                }
                LivingEntity attacker = self.getLastHurtByMob();
                if (attacker instanceof net.minecraft.world.entity.animal.Animal) {
                    hurtByAnimal.add(Perception.typeId(attacker)); // (a pig that bit: the full fighting from then on)
                }
                if (attacker != null && !perception.isVisible(attacker) && attacker.distanceTo(self) < 32) {
                    // feel where the hit came from and turn around, like a player reacting to the damage tilt
                    lookBack = attacker.getEyePosition();
                    lookBackTicks = 10;
                }
            } else if (dh > 0) {
                optionReward += dh * 0.3f;
            }
        }
        lastHealth = hp;
        LivingEntity unseen = self.getLastHurtByMob();
        if (unseen != null && unseen.isAlive() && self.tickCount - self.getLastHurtByMobTimestamp() < 100 && unseen.distanceTo(self) < 12
                && !perception.isVisible(unseen) && Senses.isHostileTo(unseen, self)) {
            perception.hear(unseen, unseen.position(), now()); // hit by something it cannot see (an invisible one): it is where the blow came from, and fought
        }
        int food = self.getFoodData().getFoodLevel();
        if (lastFood >= 0 && food > lastFood) {
            optionReward += (food - lastFood) * (lastFood <= 14 ? 1.0f : 0.2f);
        }
        lastFood = food;
        long chunk = ChunkPos.asLong(self.getBlockX() >> 4, self.getBlockZ() >> 4);
        if (self.level().dimension() == net.minecraft.world.level.Level.OVERWORLD && WORLD_VISITED.size() < 200000) {
            WORLD_VISITED.add(chunk);
        }
        if (visitedChunks.size() < 4096 && visitedChunks.add(chunk)) {
            optionReward += 0.3f;
        }
    }

    // ------------------------------------------------------------------ learning from sightings

    private void observeWorld(long now) {
        ServerLevel level = self.serverLevel();
        for (Perception.Seen s : perception.visible()) {
            if (!(s.entity instanceof Mob mob)) {
                continue;
            }
            EnemyKnowledge k = brain().knowledge(s.typeId);
            if (s.firstSeen == now) {
                k.sightings++;
            }
            double v = s.horizontalSpeed();
            if (v > 0.02 && v < 2.0 && mob.getTarget() != null) {
                k.speed.add(v);
            }
            long dt = s.lastSeen - s.prevSeen;
            if (dt > 0 && dt <= 8 && s.pos.distanceTo(s.prevPos) > 6.0) {
                k.trait(EnemyKnowledge.TELEPORTS);
            }
            if (!s.flaggedBurn && mob.isOnFire() && level.isDay() && level.canSeeSky(mob.blockPosition()) && !mob.isInLava()) {
                s.flaggedBurn = true;
                k.trait(EnemyKnowledge.BURNS_IN_DAYLIGHT);
            }
            if (!s.flaggedClimb && mob.onClimbable() && !mob.onGround() && mob.horizontalCollision) {
                s.flaggedClimb = true;
                k.trait(EnemyKnowledge.CLIMBS);
            }
            if (!mob.onGround() && !mob.isInWater() && !mob.onClimbable() && Math.abs(mob.getDeltaMovement().y) < 0.03) {
                if (++s.airborneStreak == 5) {
                    k.trait(EnemyKnowledge.FLIES);
                }
            } else {
                s.airborneStreak = 0;
            }
            if (mob instanceof Creeper c) {
                if ((c.getSwellDir() > 0 || c.isIgnited()) && s.swellStart < 0) {
                    s.swellStart = now;
                } else if (c.getSwellDir() < 0 && !c.isIgnited()) {
                    s.swellStart = -1;
                }
            }
        }
    }

    /** A visible mob hit someone in melee. */
    public void observeMelee(Mob attacker, LivingEntity victim, float amount) {
        long now = now();
        EnemyKnowledge k = brain().knowledge(Perception.typeId(attacker));
        k.meleeRange.add(Senses.gap(attacker, victim));
        k.meleeDamage.add(amount);
        k.trait(EnemyKnowledge.MELEE);
        long last = enemyLastAttack.get(attacker.getId());
        // (a swing at one who cannot be hurt again yet comes from an attack begun anew: no measure of how often it can hurt)
        if (last != Long.MIN_VALUE && now - last > 2 && now - last <= 200 && victim.invulnerableTime <= 10) {
            k.meleeCooldown.add(now - last);
        }
        enemyLastAttack.put(attacker.getId(), now);
        if (Senses.isAgent(victim) && attacker.getLastHurtByMob() == null) {
            k.trait(EnemyKnowledge.AGGRESSIVE);
        }
    }

    /** A visible mob's projectile hit someone. */
    public void observeProjectileHit(Mob owner, LivingEntity victim, float amount) {
        EnemyKnowledge k = brain().knowledge(Perception.typeId(owner));
        k.rangedRange.add(Senses.gap(owner, victim));
        k.rangedDamage.add(amount);
        k.trait(EnemyKnowledge.RANGED);
    }

    /** A visible mob fired a projectile. */
    public void observeShot(Mob shooter) {
        long now = now();
        EnemyKnowledge k = brain().knowledge(Perception.typeId(shooter));
        k.trait(EnemyKnowledge.RANGED);
        long last = enemyLastShot.get(shooter.getId());
        if (last != Long.MIN_VALUE && now - last > 2 && now - last <= 300) {
            k.rangedCooldown.add(now - last);
        }
        enemyLastShot.put(shooter.getId(), now);
        enemyLastAttack.put(shooter.getId(), now);
        LivingEntity t = shooter.getTarget();
        if (t != null) {
            k.rangedRange.add(Senses.gap(shooter, t));
        }
    }

    /** A visible entity exploded; {@code center} is the blast centre. */
    public void observeExplosion(Entity exploder) {
        EnemyKnowledge k = brain().knowledge(Perception.typeId(exploder));
        k.trait(EnemyKnowledge.EXPLOSIVE);
        Perception.Seen s = perception.get(exploder);
        if (s != null && s.swellStart >= 0) {
            k.fuseTicks.add(now() - s.swellStart);
        }
    }

    public void observeExplosionDamage(Entity exploder, double distance, float amount) {
        EnemyKnowledge k = brain().knowledge(Perception.typeId(exploder));
        k.trait(EnemyKnowledge.EXPLOSIVE);
        k.blastRadius.add(distance);
        k.explosionDamage.add(amount);
    }

    public void observeTargeting(Mob mob, LivingEntity target) {
        EnemyKnowledge k = brain().knowledge(Perception.typeId(mob));
        k.aggroRange.add(Senses.gap(mob, target));
        if (Senses.isAgent(target) && mob.getLastHurtByMob() != target) {
            k.trait(EnemyKnowledge.AGGRESSIVE);
        }
    }

    public void observeEffect(Entity source, String effectId) {
        brain().knowledge(Perception.typeId(source)).effects.mergeInt(effectId, 1, Integer::sum);
    }

    public void observeDeath(LivingEntity victim, float damageTaken, boolean killedByAgent) {
        EnemyKnowledge k = brain().knowledge(Perception.typeId(victim));
        if (damageTaken > 0) {
            k.health.add(damageTaken);
        }
        if (killedByAgent) {
            k.killedByClones++;
        }
    }

    public void observeAgentKilled(Entity killer) {
        brain().knowledge(Perception.typeId(killer)).agentsKilled++;
    }

    public void observeShieldDisabled(Entity attacker) {
        brain().knowledge(Perception.typeId(attacker)).trait(EnemyKnowledge.DISABLES_SHIELD);
    }

    // ------------------------------------------------------------------ own reward signals

    public void onDealtDamage(LivingEntity victim, float amount) {
        ground.dealt(victim,amount);
        if(Senses.isHostileTo(victim,self))survival.dealt(amount,now());
        attacks.onDealt(victim, amount);
        if (victim != self && !Senses.isHostileTo(victim, self) && !Senses.isFoodAnimal(victim) && victim instanceof Player) {
            stepReward -= amount; // an explosion / fireball / arrow into a friend or a player
            return;
        }
        if (victim == target || Senses.isHostileTo(victim, self) || Senses.isFoodAnimal(victim)) {
            safeTrials.used();
            stepReward += amount;
            if (Senses.isHostileTo(victim, self)) {
                optionReward += amount * 0.2f;
            }
        }
    }

    public void onKill(LivingEntity victim, boolean hostile) {
        if (hostile) {
            stepReward += 8f;
            optionReward += 6f;
            brain().kills++;
        } else if (Senses.isFoodAnimal(victim)) {
            development.food();
            stepReward += 4f;
            optionReward += 2f;
        }
    }

    public void onPickup(int count) {
        optionReward += Math.min(count, 5) * 0.2f;
    }

    public void onFoodConsumed(net.minecraft.world.item.ItemStack stack) {
        safeTrials.consumed(stack);
        if (option == Option.EAT && eatStarted && !eatConsumed) {
            eatConsumed = true;
            if (eatFromOffhand) offhandMeals++;
        }
    }

    public void onConfirmedMining(BlockState state, BlockPos pos) {
        safeTrials.used();
        oreWorkLearning.onBroken(state, pos);
        var kind=Perception.classify(state);
        if(kind==Perception.BlockKind.ORE||kind==Perception.BlockKind.LOG)development.resource();
        if(state.getBlock() instanceof net.minecraft.world.level.block.CropBlock crop&&crop.isMaxAge(state))development.food();
    }

    public void onBlockBroken(BlockState state, BlockPos pos) {
        discovery.onBroken(state, pos);
        brain().learnBlock(Perception.blockId(state));
        Perception.BlockKind kind = Perception.classify(state);
        if (kind == Perception.BlockKind.LOG) {
            endgame.felled(pos);
            optionReward += 0.5f;
        } else if (kind == Perception.BlockKind.ORE) {
            optionReward += 0.8f;
        }
    }

    public void onCrafted(net.minecraft.world.item.ItemStack stack) {
        development.crafted();
        net.minecraft.world.item.Item item = stack.getItem();
        boolean gear = item instanceof net.minecraft.world.item.TieredItem || item instanceof net.minecraft.world.item.ArmorItem
                || item instanceof net.minecraft.world.item.ShieldItem;
        optionReward += gear ? 1.5f : 0.2f;
    }

    public void onSmelted() {
        optionReward += 0.5f;
    }

    public void onShieldBlock(float blocked) {
        stepReward += blocked * 0.5f;
        if (tells.blocking()) {
            tells.tellBlocks++; // raised because we saw it coming
        }
    }

    private double waterEnterY = Double.NaN;
    private long lastInWater = Long.MIN_VALUE / 2;
    private double airborneFromY = Double.NaN;
    private boolean wasInWater;

    /**
     * Water used to change height: up a waterfall / water column (in at the bottom, out on the ground 2.5+ blocks
     * higher), or a jump from a height that ended in water instead of on the ground.
     */
    private void waterMoves() {
        boolean inWater = self.isInWater();
        long now = now();
        // up: the lowest point of a swim (in the water, or just out of it) and later on the ground 2.5+ blocks higher
        if (inWater) {
            lastInWater = now;
            if (Double.isNaN(waterEnterY) || self.getY() < waterEnterY) {
                waterEnterY = self.getY();
            }
        } else if (now - lastInWater > 20) {
            waterEnterY = Double.NaN;
        }
        if (!Double.isNaN(waterEnterY) && self.onGround() && self.getY() - waterEnterY >= 2.5) {
            travel.waterClimbs++;
            waterEnterY = inWater ? self.getY() : Double.NaN;
        }
        // down: a jump from a height that ended in the water
        if (self.onGround() && !inWater) {
            airborneFromY = Double.NaN;
        } else if (!self.onGround() && !inWater && Double.isNaN(airborneFromY)) {
            airborneFromY = self.getY();
        }
        if (inWater && !wasInWater) {
            if (!Double.isNaN(airborneFromY) && airborneFromY - self.getY() >= 3.0) {
                travel.waterDrops++;
            }
            airborneFromY = Double.NaN;
        }
        wasInWater = inWater;
    }

    /** Watch the enemies in view for the cues that announce their attacks (every other tick). */
    private void watchTells(long now) {
        if ((now & 1) != 0 || brain() == null) {
            return;
        }
        for (Perception.Seen s : perception.visible()) {
            Entity e = s.entity;
            if (e instanceof ClonePlayer && !ClonePlayer.playersFight()) {
                continue; // (one of us: no blow to expect)
            }
            boolean harmless = e instanceof net.minecraft.world.entity.animal.Animal && !(e instanceof net.minecraft.world.entity.NeutralMob)
                    || e instanceof net.minecraft.world.entity.npc.AbstractVillager;
            if ((e instanceof Mob || e instanceof Player) && !harmless && e.isAlive() && e.distanceTo(self) < 32) {
                tells.watch(e, now, brain(), Senses.isHostileTo(e, self));
            }
        }
        if (now % 400 == 0) {
            tells.prune();
        }
    }

    /** A known tell is showing and the blow is due: shield up, facing it (a reflex, like a player who sees the bow drawn). */
    /** Times the clone got itself out after being buried by falling gravel / sand (tests). */
    public int digOuts;
    private boolean buried;
    private int buriedTicks;

    private boolean suffocates(BlockPos p) {
        ServerLevel level = self.serverLevel();
        BlockState st = level.getBlockState(p);
        return !st.isAir() && st.isSuffocating(level, p) && st.isCollisionShapeFullBlock(level, p);
    }

    /** Flat on the belly in a gap one block high: the block that keeps us from standing up, or null. (Nothing else gets anywhere like that: paths are made for one who stands.) */
    @javax.annotation.Nullable
    private BlockPos lowCeiling() {
        net.minecraft.world.phys.AABB up = self.getDimensions(net.minecraft.world.entity.Pose.STANDING).makeBoundingBox(self.position()).deflate(1.0E-3);
        ServerLevel level = self.serverLevel();
        for (BlockPos p : BlockPos.betweenClosed(BlockPos.containing(up.minX, self.getY() + 0.7, up.minZ), BlockPos.containing(up.maxX, up.maxY, up.maxZ))) {
            var shape = level.getBlockState(p).getCollisionShape(level, p);
            if (!shape.isEmpty() && shape.bounds().move(p).intersects(up)) {
                return p.immutable();
            }
        }
        return null;
    }

    /**
     * Buried (gravel or sand came down on us): like a player - step out sideways where there is room, otherwise dig
     * the block out of the face, then the one at the feet, again as more comes down, until the head is free.
     */
    /** Webs cut from inside (tests, soak). */
    public int websCut;

    /** Caught in a web: with a sword or shears it is gone in half a second. (By hand it takes twenty: then rather on through it, three seconds.) */
    public boolean webReflex(long now) {
        if (!self.caught() || self.isCreative() || self.isPassenger() || !Config.get(Config.ALLOW_BLOCK_BREAKING, true)) {
            return false;
        }
        ServerLevel level = self.serverLevel();
        BlockPos web = null;
        for (BlockPos p : BlockPos.betweenClosed(BlockPos.containing(self.getX() - 0.29, self.getY() + 0.01, self.getZ() - 0.29), BlockPos.containing(self.getX() + 0.29, self.getY() + self.getBbHeight(), self.getZ() + 0.29))) {
            if (com.rlclones.ai.util.Sticky.is(level.getBlockState(p).getBlock()) && self.mayInteract(level, p)
                    && (web == null || p.distToCenterSqr(self.getEyePosition()) < web.distToCenterSqr(self.getEyePosition()))) {
                web = p.immutable();
            }
        }
        if (web == null || option == Option.FIGHT && target != null && self.getAttackStrengthScale(0.5f) >= 0.9f && motor.withinReach(target) && !Motor.red(target)) {
            return false; // (first the blow that is ready)
        }
        BlockState st = level.getBlockState(web);
        int tool = Equipment.bestToolSlot(self, st);
        float speed = tool < 0 ? 1 : self.getInventory().items.get(tool).getDestroySpeed(st);
        if (st.getDestroySpeed(level, web) < 0 || st.getDestroySpeed(level, web) * 30 / speed > 40 || tool < 0 && st.requiresCorrectToolForDrops()) {
            return false;
        }
        Equipment.select(self, tool);
        motor.stop();
        if (motor.mine(web)) {
            websCut++;
        }
        return true;
    }

    private boolean buriedReflex(long now) {
        if (self.isCreative() || self.isSpectator() || self.isPassenger()) {
            return false;
        }
        BlockPos feet = self.blockPosition();
        BlockPos low = self.getPose() == net.minecraft.world.entity.Pose.SWIMMING && !self.isUnderWater() ? lowCeiling() : null;
        BlockPos head = low != null ? low : BlockPos.containing(self.getEyePosition());
        boolean inHead = low != null || suffocates(head);
        boolean inFeet = !head.equals(feet) && suffocates(feet);
        if (!inHead && !inFeet) {
            if (self.isInWall()) {
                // not in the block, only with the shoulder in the one beside us (gravel came down there, a tree grew): that chokes just as well. Back to the middle of our own cell
                motor.moveToward(Vec3.atBottomCenterOf(feet));
                return true;
            }
            if (buried) {
                buried = false;
                digOuts++;
                motor.resetMining();
            }
            return false;
        }
        if (!buried) {
            buried = true;
            buriedTicks = 0;
            if (option != null) {
                finishOption(false);
            }
        }
        buriedTicks++;
        ServerLevel level = self.serverLevel();
        // room beside us (both blocks free, something to stand on): just walk out
        for (net.minecraft.core.Direction d : net.minecraft.core.Direction.Plane.HORIZONTAL) {
            BlockPos f = feet.relative(d);
            if (level.getBlockState(f).getCollisionShape(level, f).isEmpty() && level.getBlockState(f.above()).getCollisionShape(level, f.above()).isEmpty()
                    && !(level.getBlockState(f.below()).getCollisionShape(level, f.below()).isEmpty() && level.getBlockState(f.below(2)).getCollisionShape(level, f.below(2)).isEmpty()
                    && level.getBlockState(f.below(3)).getCollisionShape(level, f.below(3)).isEmpty())) { // (a drop of two does no harm)
                motor.moveToward(Vec3.atBottomCenterOf(f));
                return true;
            }
        }
        if (!inHead && self.isInWater() && level.getBlockState(feet.above()).getCollisionShape(level, feet.above()).isEmpty() && level.getBlockState(feet.above(2)).getCollisionShape(level, feet.above(2)).isEmpty()) {
            motor.stop();
            motor.jump(); // only the feet are in it: swims up and out (soak: water poured on lava turned to obsidian round them, drowned digging at that)
            return true;
        }
        BlockPos dig = inHead ? head : feet;
        if (!Config.get(Config.ALLOW_BLOCK_BREAKING, true) || level.getBlockState(dig).getDestroySpeed(level, dig) < 0) {
            return false;
        }
        if ((buriedTicks & 7) == 1) {
            Equipment.select(self, Equipment.bestToolSlot(self, level.getBlockState(dig)));
        }
        motor.stop();
        motor.mine(dig);
        return true;
    }

    private BlockPos strayBlock;
    private int strayTicks;
    private final java.util.Set<BlockPos> strayIgnored = new java.util.HashSet<>();
    /** Lone planks taken up again (tests, soak). */
    public int strayRemoved;

    /**
     * A single plank block standing on the ground with no other plank / fence / door / base near it is nobody's wall: scaffold left from cutting a tree,
     * a pillar from a fight. It is broken and picked up (the drop reflex does that). ponytail: planks only (a dirt or cobble block cannot be told from
     * the land), 5 blocks round, looked at every 40 ticks; bridges (air or water under them) and anything near a base, pen or other planks stay.
     */
    private boolean strayBlockReflex(long now) {
        ServerLevel level = self.serverLevel();
        if (strayBlock == null) {
            if (((now + self.getId()) % 40) != 0 || !Config.get(Config.ALLOW_BLOCK_BREAKING, true) || !self.onGround()) {
                return false;
            }
            BlockPos c = self.blockPosition();
            for (BlockPos p : BlockPos.betweenClosed(c.offset(-5, -1, -5), c.offset(5, 3, 5))) {
                if (!level.getBlockState(p).is(net.minecraft.tags.BlockTags.PLANKS) || strayIgnored.contains(p)) {
                    continue;
                }
                if (isStray(level, p)) {
                    strayBlock = p.immutable();
                    strayTicks = 0;
                    break;
                }
            }
            if (strayBlock == null) {
                return false;
            }
        }
        if ((strayTicks += passed) > 300 || !level.getBlockState(strayBlock).is(net.minecraft.tags.BlockTags.PLANKS)) {
            if (strayTicks > 300) {
                strayIgnored.add(strayBlock);
            }
            strayBlock = null;
            return false;
        }
        if (self.getEyePosition().distanceTo(Vec3.atCenterOf(strayBlock)) > Motor.BLOCK_REACH - 0.7) {
            motor.navigate(motor.approachPoint(strayBlock), 1.0, false);
            if (motor.stuckCount() > 5) {
                strayIgnored.add(strayBlock);
                strayBlock = null;
                return false;
            }
            return true;
        }
        Equipment.select(self, Equipment.bestToolSlot(self, level.getBlockState(strayBlock)));
        motor.stop();
        if (motor.mine(strayBlock)) {
            strayRemoved++;
            strayBlock = null;
        }
        return true;
    }

    private boolean isStray(ServerLevel level, BlockPos p) {
        if (!level.getBlockState(p.below()).isFaceSturdy(level, p.below(), net.minecraft.core.Direction.UP) || level.getBlockState(p.below()).is(net.minecraft.tags.BlockTags.PLANKS)) {
            return false; // over a gap (a bridge), or stacked on planks
        }
        if (com.rlclones.clone.Bases.get(self.getServer()).nearest(level.dimension(), Vec3.atCenterOf(p), 24) != null) {
            return false;
        }
        for (BlockPos q : BlockPos.betweenClosed(p.offset(-2, -1, -2), p.offset(2, 2, 2))) {
            if (q.equals(p)) {
                continue;
            }
            var st = level.getBlockState(q);
            if (st.is(net.minecraft.tags.BlockTags.PLANKS) || st.is(net.minecraft.tags.BlockTags.FENCES) || st.is(net.minecraft.tags.BlockTags.DOORS)
                    || st.is(net.minecraft.tags.BlockTags.FENCE_GATES) || st.is(net.minecraft.tags.BlockTags.BEDS) || st.hasBlockEntity()
                    || st.is(net.minecraft.world.level.block.Blocks.CRAFTING_TABLE) || st.is(net.minecraft.tags.BlockTags.STAIRS) || st.is(net.minecraft.tags.BlockTags.SLABS)) {
                return false; // part of something built
            }
        }
        return true;
    }

    private final it.unimi.dsi.fastutil.ints.Int2LongOpenHashMap dropIgnored = new it.unimi.dsi.fastutil.ints.Int2LongOpenHashMap();
    private int dropWalkTicks;
    private int dropTarget = -1;
    /** Pickups done by walking up to a lying item (tests, soak). */
    public int dropPickups;

    /** True while walking to an item within six blocks (up to three seconds each; one that cannot be reached is left for ten seconds). */
    /** (Every 8 and every 4 ticks, or with the first thought after that.) */
    private long oresLookedAt;
    private long dropsLookedAt;

    private boolean dropReflex(long now) {
        if (((now + self.getId()) & 3) != 0 && now - dropsLookedAt < 4 && dropTarget < 0) {
            return false;
        }
        dropsLookedAt = now;
        if (self.getInventory().getFreeSlot() < 0 || self.isUsingItem() || !self.onGround()) {
            dropTarget = -1;
            return false;
        }
        Entity item = Senses.nearestItem(perception, self, now, 6);
        if (item == null || dropIgnored.get(item.getId()) > now || item.getY() < self.getY() - 3.2 /* (gone down a hole: soak, straight after a piece of coal, 48 blocks) */) {
            motor.finishWorkAccess();
            dropTarget = -1;
            dropWalkTicks = 0;
            return false;
        }
        if (item.getId() != dropTarget) {
            dropTarget = item.getId();
            dropWalkTicks = 0;
        }
        if(dropWalkTicks>10 && motor.clearWorkObstruction(item.position().add(0,.2,0),null)) {dropWalkTicks++;return true;}
        if ((dropWalkTicks += passed) > 160 || motor.stuckCount() > 4) {
            dropIgnored.put(item.getId(), now + 2400);
            dropTarget = -1;
            return false;
        }
        if (self.distanceTo(item) < 1.2) {
            motor.moveToward(item.position());
        } else {
            motor.navigate(item.position(), 0.5, false);
        }
        dropPickups++;
        return true;
    }

    private boolean tellReflex(long now) {
        Entity due = Equipment.hasShield(self) ? tells.blockNow(now) : null;
        if (due != null) {
            motor.lookAt(due);
            boolean shieldUp = self.isUsingItem() && self.getUseItem().getItem() instanceof net.minecraft.world.item.ShieldItem;
            if (!shieldUp) {
                if (self.isUsingItem()) {
                    self.stopUsingItem();
                }
                motor.useHeldItem(InteractionHand.OFF_HAND);
            }
            tells.setBlocking(true);
            return true;
        }
        if (tells.blocking()) {
            tells.setBlocking(false);
            if (action != CombatAction.BLOCK && self.isUsingItem() && self.getUseItem().getItem() instanceof net.minecraft.world.item.ShieldItem) {
                self.stopUsingItem();
            }
        }
        return false;
    }

    private long lastTrapCheck = Long.MIN_VALUE / 2;

    /** How the clone last died (for diagnostics). */
    public String lastDeath = "";
    /** Deaths of every clone since the server started, by cause ("/rlclone deaths"). */
    public static final java.util.Map<String, Integer> DEATHS = new java.util.concurrent.ConcurrentHashMap<>();

    public String recentOptions() {
        String log = String.valueOf(optionLog);
        return log.length() > 120 ? log.substring(log.length() - 120) : log;
    }

    /** What stands in the cells round the head and feet at death (for suffocation / fire deaths): up, and the four sides at head height, then at the feet. */
    private String deathSurroundings() {
        StringBuilder sb = new StringBuilder();
        BlockPos head = BlockPos.containing(self.getEyePosition());
        BlockPos feet = self.blockPosition();
        sb.append("up=").append(blockName(head.above()));
        for (net.minecraft.core.Direction d : net.minecraft.core.Direction.Plane.HORIZONTAL) {
            sb.append(' ').append(d.getName().charAt(0)).append("h=").append(blockName(head.relative(d))).append(" f=").append(blockName(feet.relative(d)));
        }
        sb.append(" below=").append(blockName(feet.below()));
        return sb.toString();
    }

    private String blockName(BlockPos p) {
        return self.level().getBlockState(p).getBlock().getDescriptionId().replace("block.minecraft.", "");
    }

    public void onDeath(DamageSource source) {
        ground.end(true);
        survival.died();
        if (source.getEntity() != null && (openAlarm != null || answering != null || now() - lastAlarm < 1200)) {
            helpBonus(+1); // died in a fight it had called for help in (or came to help in): the call asked for too few
        }
        lastDeath = source.getMsgId() + "@" + self.blockPosition().toShortString() + " option=" + option + " food=" + self.getFoodData().getFoodLevel() + " foodItems=" + FoodAid.foodItems(self) + " hasFood=" + Senses.hasFood(self)
                + " fall=" + (int) self.fallDistance + " pits=" + pits.busy() + " doorBreath=" + doorBreath.busy() + " lastOpts=" + recentOptions()
                + " attacker=" + (source.getEntity() == null ? "-" : Perception.typeId(source.getEntity()))
                + " feet=" + self.level().getBlockState(self.blockPosition()).getBlock().getDescriptionId().replace("block.minecraft.", "")
                + " head=" + self.level().getBlockState(BlockPos.containing(self.getEyePosition())).getBlock().getDescriptionId().replace("block.minecraft.", "")
                + " scaf=" + scaffold.size() + " box=" + String.format(java.util.Locale.ROOT, "%.2fx%.2f", self.getBbWidth(), self.getBbHeight()) + " around=" + deathSurroundings()
                + (source.is(net.minecraft.world.damagesource.DamageTypes.DROWN) ? " air=" + motor.airLog : "")
                + (source.is(net.minecraft.world.damagesource.DamageTypes.LAVA) && endgame.underWay() ? " trek=" + endgame.trekPath() : "");
        DEATHS.merge(source.getMsgId() + (source.getEntity() == null ? "" : " by " + Perception.typeId(source.getEntity())) + " during " + option, 1, Integer::sum);
        com.rlclones.RLClones.LOGGER.info("CLONE-DEATH {} {} t={}", self.getGameProfile().getName(), lastDeath, self.level().getGameTime());
        if (option != null) {
            finishOption(true);
        }
        resolve(true);
        expedition.abandon();
        storage.reset();
        perch.reset();
        sizeTactics.reset(); tunnelBarricade.reset(); bridgeRetreat.reset(); anchorAttack.reset();
        boatTrap.reset();
        portals.reset();
        cleanTarget = null;
        brain().deaths++;
        Persona.noteDeath(self.blockPosition());
        motor.resetMining();
    }

    // ------------------------------------------------------------------ strategy layer

    /** R-30: until then, no pickaxe in the bag means no digging options (the tool-up route above still runs). */
    private long noPickUntil = Long.MIN_VALUE;

    private void runStrategy(long now) {
        // An active melee/hunt decision must not keep punching after a potion hit.
        if ((option == Option.FIGHT || option == Option.HUNT)
                && Senses.weaknessDisarmed(self) && com.rlclones.clone.CloneManager.fleeAllowed()
                && !Senses.threats(perception, self, now, 24).isEmpty()) {
            finishOption(false);
        }
        if (option == null) {
            long pd = Prof.t();
            startOption(now);
            Prof.add(Prof.DECIDE, pd);
            if (option == null) {
                return;
            }
        }
        if ((option == Option.STAIRS && !stairs.isAscending() || option == Option.SHAFT) && !hasPickFor(null) && toolUp(null)) { // (walking up needs none: called off, it stayed down there without wood for the rest of the soak)
            finishOption(false); // digging down by hand: a pickaxe first
            return;
        }
        if ((option == Option.STAIRS || option == Option.SHAFT || option == Option.MINE || option == Option.QUARRY) && !hasPickFor(null) && !self.isCreative()
                && Config.get(Config.ALLOW_BLOCK_BREAKING, true) && !(option == Option.STAIRS && stairs.isAscending())) {
            // (checked every tick, also while the pickaxe breaks half way down or a "no pickaxe" pause is running)
            if (noPickUntil < now && !toolUp(null)) {
                noPickUntil = now + 1200; // R-30: no pickaxe and none to be made: food and the like for a while, not digging by hand
            }
            finishOption(false); // (toolUp true: it chose crafting / wood as the next option)
            return;
        }
        if ((option == Option.STAIRS || option == Option.SHAFT) && optionTicks % 600 == 1) {
            itemAid.announceDigging(); // R-27
            persona.announceDig(); // R-44
        }
        boolean committed = motor.miningCommitted();
        if (!committed && option==Option.MINE&&development.interruptPreparation(now)){finishOption(false);return;}
        if (!committed && option==Option.MINE&&development.prepareTick()){optionTicks++;return;}
        if (ORE_REFLEX.contains(option) && (!committed || motor.miningCommitted(reflexOre)) && oreReflex(now)) {
            optionTicks++;
            return; // an ore right in front of us comes first
        }
        long popt = Prof.t();
        Option timed = option;
        if ((optionTicks & 7) == 0) {
            gift = option == Option.REST || option == Option.EXPLORE || option == Option.FOLLOW ? itemAid.delivery() : null;
        }
        boolean done = gift != null ? takeGift(now) : switch (option) {
            case FIGHT -> runFight(now, false);
            case HUNT -> runFight(now, true);
            case FLEE -> {
                boolean over = runFlee(now);
                if (!over) {
                    strikesBack(now);
                }
                yield over;
            }
            case EAT -> runEat();
            case COLLECT -> runCollect(now);
            case FOLLOW -> runFollow(now);
            case EXPLORE -> runExplore();
            case GATHER_WOOD -> runHarvest(Perception.BlockKind.LOG);
            case MINE -> runHarvest(Perception.BlockKind.ORE);
            case REST -> runRest();
            case CRAFT -> crafting.tick() == Crafting.Status.DONE;
            case HELP -> runHelp();
            case STORE, FETCH, LOOT -> runStorage();
            case FARM -> runFarm();
            case EXPEDITION -> expedition.leadTick() != Expedition.Status.WORKING;
            case JOIN -> expedition.followTick() != Expedition.Status.WORKING;
            case QUARRY -> runHarvest(Perception.BlockKind.STONE) || Crafting.stoneNeeded(self) == 0;
            case DISCOVER -> discovery.tick();
            case BREW -> brewing.tick(now) != Brewing.Status.WORKING;
            case ANIMALS -> animals.tick() != Animals.Status.WORKING;
            case FISH -> fishing.tick() != Fishing.Status.WORKING;
            case SALVAGE -> runHarvest(Perception.BlockKind.WOOD) || !needWood() && blocksDone >= 2;
            case PORTAL -> portals.tick() != Portals.Status.WORKING;
            case QUEST -> !endgame.tick(now);
            case FEED -> feedingCivic ? !civicWork.tick() : feedingItems ? itemAid.helpTick() != ItemAid.Status.WORKING : foodAid.helpTick() != FoodAid.Status.WORKING;
            case BREED -> breeding.tick() != Breeding.Status.WORKING;
            case ACHIEVE -> achievements.tick() != Achievements.Status.WORKING;
            case STAIRS -> stairs.tick() != StairMining.Status.WORKING;
            case SHAFT -> shafts.tick() != ShaftMining.Status.WORKING;
        };
        Prof.addOption(timed.ordinal(), popt);
        optionTicks++;
        optionReward -= 0.005f;
        // (20 ticks more than the limit: most of what an option runs has the same limit of its own and notes there what it could not reach. Cut off at the very same
        // tick it never got to that, and the same walk to the same furnace was chosen again for hours.)
        if (option != null && (!motor.miningCommitted() || miningEmergency(now))
                && (done || optionTicks >= (option == Option.EXPLORE && founding.active() ? 4200 : option == Option.EXPLORE && migration.active() ? 1000 : option.maxTicks + 20) || shouldInterrupt(now))) {
            finishOption(false,done||optionTicks>=option.maxTicks);
        }
    }

    /**
     * Strong pulls that win over the learned policy most of the time: a friend starving (bring food), an animal
     * that could be tamed, a partner for a child, and - the more they helped us - staying with our helpers.
     */
    @Nullable
    private Option drive(long now, int mask) {
        if (!Senses.threats(perception, self, now, 16).isEmpty()) {
            return null;
        }
        if (hungerReflex() && (mask & Option.EAT.bit()) != 0) {
            return Option.EAT; // the gauge is low and there is food in the bag: eat before anything else (soak: died at food 0 with eleven items, a long dig never stopped to eat)
        }
        if ((mask & Option.CRAFT.bit()) != 0 && crafting.eyesPending()) {
            return Option.CRAFT;
        }
        if ((mask & Option.QUEST.bit()) != 0 && (mask & Option.CRAFT.bit()) != 0 && endgame.stage() != Endgame.Stage.NONE && endgame.toCraft(now)) {
            return Option.CRAFT; // (on the way to the stronghold too)
        }
        if ((mask & Option.QUEST.bit()) != 0 && (self.level().dimension() != net.minecraft.world.level.Level.OVERWORLD || (!hungryNoFood() || endgame.stage() == Endgame.Stage.UP) && endgame.digs())) {
            return Option.QUEST; // in the Nether or the End there is one thing to do, and nothing of the rest (wood, fields, the way up to the sky)
        }
        // hungry with nothing to eat, far under the open sky (a staircase's underground world has nothing to eat): up, to the food above
        // far under the open sky and not on a digging errand (the way back is cut, or it was left down there): up, whatever it was doing; hungry with nothing to eat above all
        boolean onDigErrand = digPending(now) || option == Option.STAIRS || option == Option.SHAFT || option == Option.MINE || option == Option.QUARRY;
        boolean deepNow = !self.level().canSeeSky(self.blockPosition().above())
                && self.level().getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, self.getBlockX(), self.getBlockZ()) - self.getBlockY() > 8;
        if (!deepNow || onDigErrand) {
            deepSince = -1; // (up in the open, or down here on purpose)
        } else if (deepSince < 0) {
            deepSince = now;
        }
        boolean noPickToBeHad = deepSince >= 0 && now - deepSince > 200 && !hasPickFor(null) && Crafting.pickaxeUpgrade(self) == null; // the wood for one is up there
        if ((hungryNoFood() || noPickToBeHad || deepSince >= 0 && now - deepSince > 3000) && now >= ascentRetryAt && !self.level().canSeeSky(self.blockPosition().above())
                && self.level().getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, self.getBlockX(), self.getBlockZ()) - self.getBlockY() > 8) {
            ascentRetryAt = now + 400;
            if (stairs.beginAscent() || stairs.beginDigUp()) { // (a known staircase first; else a way is dug up through the rock)
                ascendBegun = true;
                return Option.STAIRS;
            }
        }
        if (!hungryNoFood() && crafting.furnaceFirst() && random.nextFloat() < 0.85f) {
            if ((mask & Option.CRAFT.bit()) != 0 && Crafting.furnaceWanted(self)) {
                urgentCrafts++;
                return Option.CRAFT; // eight cobblestone and raw meat: the furnace now, the catch is not to be eaten raw
            }
            if ((mask & Option.QUARRY.bit()) != 0) {
                return Option.QUARRY; // raw meat / ore and no furnace: the cobblestone for one
            }
        }
        if (!hungryNoFood() && stoneDig(mask) && (mask & Option.STAIRS.bit()) != 0 && now - lastDigEnd >= 300 && random.nextFloat() < 0.8f) {
            return Option.STAIRS; // the wooden pickaxe and no rock in sight: down to the stone, not wandering about above it
        }
        if ((mask & Option.GATHER_WOOD.bit()) != 0 && !hungryNoFood() && storage.chestWoodShort() && random.nextFloat() < 0.8f) {
            return Option.GATHER_WOOD; // every chest is full and there is no wood for another: wood first
        }
        if ((mask & Option.GATHER_WOOD.bit()) != 0 && !hungryNoFood() && (Crafting.pickaxeWoodShort(self) || Crafting.spareWoodShort(self) || endgame.shortOfWood()) && random.nextFloat() < 0.9f) {
            return Option.GATHER_WOOD; // the ingots / cobblestone for the next pickaxe are in the bag and the sticks are not (the soak: iron in hand, no iron pickaxe)
        }
        if ((mask & Option.CRAFT.bit()) != 0 && !hungryNoFood() && crafting.toolsPending() && random.nextFloat() < 0.9f) {
            urgentCrafts++;
            return Option.CRAFT; // the stone pickaxe / tools can be made now: before the animals, the farm and the rest (the wooden ones are slower at everything)
        }
        if ((mask & Option.HUNT.bit()) != 0 && FoodAid.foodItems(self) < 12 && !hungryNoFood() && random.nextFloat() < 0.6f) {
            return Option.HUNT; // game in sight (not chickens) and the bag short of food: hunted without waiting to be hungry
        }
        if ((mask & Option.EXPLORE.bit()) != 0 && endgame.shortOfFood() && depth0() && random.nextFloat() < 0.5f) {
            return Option.EXPLORE; // none in sight: somewhere else there is some
        }
        if ((mask & Option.FEED.bit()) != 0 && random.nextFloat() < 0.85f) {
            return Option.FEED;
        }
        if ((mask & Option.EAT.bit()) != 0 && breeding.wantsPreparation()) {
            return Option.EAT;
        }
        if ((mask & Option.BREED.bit()) != 0 && random.nextFloat() < breeding.priority()) {
            return Option.BREED;
        }
        if ((mask & Option.ANIMALS.bit()) != 0 && (animals.tameCandidate() != null || animals.sittingPet() != null || animals.livestockPending()) && random.nextFloat() < 0.7f) {
            return Option.ANIMALS; // it could be ours: tame it / pen it; or it is, and was left sitting
        }
        if ((mask & Option.STORE.bit()) != 0 && storage.homeWanted() && structures.villageToVisit() != null && (mask & Option.EXPLORE.bit()) != 0 && random.nextFloat() < 0.7f) {
            return Option.EXPLORE; // a village is known: the home goes up near it (the walk there is the exploring: a village site is a place to visit)
        }
        if ((mask & Option.STORE.bit()) != 0 && storage.homeWanted() && random.nextFloat() < 0.5f) {
            return Option.STORE; // no base and the wood to build one: a house with a chest, as a player makes his first one
        }
        if ((mask & Option.STORE.bit()) != 0 && Storage.bagFull(self) && random.nextFloat() < 0.8f) {
            return Option.STORE; // no free slot: a made pickaxe / mined ore has nowhere to go, the surplus (wooden tools...) goes into a chest
        }
        wantWater = false;
        if ((mask & Option.FARM.bit()) != 0 && water.hasWork() && random.nextFloat() < 0.8f) {
            wantWater = true;
            return Option.FARM; // a bucket and no water at home: make a spring there for the fields
        }
        if ((mask & Option.CRAFT.bit()) != 0 && crafting.urgent()) {
            urgentCrafts++;
            return Option.CRAFT; // a furnace for the raw food / ore, the first bucket
        }
        if ((mask & Option.FETCH.bit()) != 0 && !hungryNoFood() && storage.armorSuppliesAvailable()) {
            return Option.FETCH; // usable armor/materials in a known warehouse should not wait indefinitely.
        }

        if ((mask & Option.QUARRY.bit()) != 0 && !hungryNoFood() && Progression.need(self) == Progression.Need.STONE
                && Senses.nearestBlock(perception, self, Perception.BlockKind.ORE, 24) != null) {
            return Option.QUARRY; // ore in sight but only a wooden pickaxe: cobblestone first (a stone pickaxe is two sticks and three of it), then the ore
        }
        if (!hungryNoFood() && (mask & Option.MINE.bit()) != 0 && Config.get(Config.ALLOW_BLOCK_BREAKING, true)
                && Senses.nearestBlock(perception, self, Perception.BlockKind.ORE, 24, p -> harvestable(Perception.BlockKind.ORE, p)
                && (hasPickFor(self.level().getBlockState(p)) || pickMakeableFor(self.level().getBlockState(p)))) != null) {
            orePulls++;
            return Option.MINE; // ore in sight: nothing else comes close (a pickaxe is made first if need be)
        }
        if (hungryNoFood()) { // a village's food store (chests, hay bales, ripe crops) within sight comes before the hunt
            if ((mask & Option.LOOT.bit()) != 0) {
                return Option.LOOT;
            }
            if ((mask & Option.FARM.bit()) != 0) {
                return Option.FARM;
            }
        }
        if (persona.isProvider() && FoodAid.foodItems(self) < 6 && !hungryNoFood()) { // the crowd's provider: fields, animals and the hunt fill the larder
            if ((mask & Option.FARM.bit()) != 0) {
                return Option.FARM;
            }
            if ((mask & Option.ANIMALS.bit()) != 0) {
                return Option.ANIMALS;
            }
        }
        if ((mask & Option.QUARRY.bit()) != 0 && !hungryNoFood() && Crafting.furnaceShort(self) && Crafting.stoneNeeded(self) > 0) {
            return Option.QUARRY; // a bag of raw food / ore, the furnace taken up, the cobblestone for another not there yet: to the stone
        }
        if (leanOnFood() && !hungryNoFood()) { // low on food but not starving: topped up now, before a dig or a trip makes it a problem
            if ((mask & Option.HUNT.bit()) != 0) {
                return Option.HUNT;
            }
            if ((mask & Option.FARM.bit()) != 0) {
                return Option.FARM;
            }
        }
        if (hungryNoFood() && (mask & Option.FISH.bit()) != 0) {
            return Option.FISH; // fish do not run out
        }
        if (hungryNoFood()) { // starving: hunt first (any time, not only in a famine); in a famine the animals round here are gone, spread out to find some
            if ((mask & Option.HUNT.bit()) != 0) {
                return Option.HUNT;
            }
            if ((mask & Option.EXPLORE.bit()) != 0 && foodAid.favourite(64) == null) { // nothing to hunt in sight (a helper who fed us is followed instead, below): out to fresh ground (spread by crowdAt)
                return Option.EXPLORE;
            }
        }
        if ((mask & Option.FARM.bit()) != 0 && FoodAid.foodItems(self) < 6) {
            if (hungryNoFood()) {
                // starving and the field gives nothing (soak: twenty FARMs in a row at food 0 and dead): three fruitless rounds and it goes looking elsewhere
                farmFruitless = FoodAid.foodItems(self) > farmItemsBefore ? 0 : farmFruitless + 1;
                farmItemsBefore = FoodAid.foodItems(self);
                if (farmFruitless >= 3 && (mask & Option.EXPLORE.bit()) != 0) {
                    farmFruitless = 0;
                    return Option.EXPLORE;
                }
            }
            return Option.FARM; // food to be had close by (ripe crops, berries, melons, hay): take it before it is needed
        }
        if ((mask & Option.QUEST.bit()) != 0 && !hungryNoFood() && !leanOnFood()) {
            return Option.QUEST; // fit for the Nether and a portal known, eyes to throw, a way to the End open
        }
        if ((mask & Option.PORTAL.bit()) != 0 && Progression.tier(self) >= 3 && !hungryNoFood() && !leanOnFood() && random.nextFloat() < 0.4f) {
            return Option.PORTAL; // an iron pickaxe or better and the makings of a portal (or one known): on to the Nether
        }
        if (!tradeTrip && (mask & Option.EXPLORE.bit()) != 0 && now >= tradeTripAfter && trading.tripWanted() && !hungryNoFood() && !leanOnFood()) {
            Vec3 v = structures.villageSpot();
            if (v != null && Motor.horizontalDistance(self.position(), v) > 24 && Motor.horizontalDistance(self.position(), v) < 300) {
                tradeTrip = true;
                tradeTripUntil = now + 4000;
                tradeTripAfter = now + 9000;
                return Option.EXPLORE; // a village to sell the surplus in / spend the emeralds in
            }
        }
        if (tradeTrip && (mask & Option.EXPLORE.bit()) != 0) {
            return Option.EXPLORE;
        }
        if ((mask & Option.EXPLORE.bit()) != 0 && homewardGoal() != null) {
            return Option.EXPLORE; // back to the base after a trip
        }
        if ((mask & Option.EXPEDITION.bit()) != 0 && villageScoutWanted(now)) {
            return Option.EXPEDITION; // R-20: find a village early (trading, a base, beds)
        }
        if ((mask & Option.QUARRY.bit()) != 0 && !hungryNoFood() && Progression.need(self) == Progression.Need.STONE && random.nextFloat() < 0.9f) {
            return Option.QUARRY; // the wooden pickaxe is in hand: stone first and the stone tools with it (they are quicker at everything than the wooden ones), then the rest
        }
        Option dig = digDrive(now, mask);
        if (dig != null) {
            return dig;
        }
        Option liking = persona.pull(mask, random.nextFloat(), random.nextFloat(), structures.target() != null, ticksLived < 6000);
        if (liking != null) {
            return liking; // R-34..R-36: its goal / favourite
        }
        if ((mask & Option.QUARRY.bit()) != 0 && Progression.need(self) == Progression.Need.STONE) {
            return Option.QUARRY; // a wooden pickaxe and stone in sight: the stone pickaxe is next
        }
        if ((mask & Option.HUNT.bit()) != 0 && FoodAid.foodItems(self) < 16 && fishInSight(16) != null && random.nextFloat() < 0.85f) {
            huntFish = true;
            return Option.HUNT; // fish swimming about: food for the taking
        }
        Player fav = foodAid.favourite(64);
        if ((mask & Option.FOLLOW.bit()) != 0 && fav != null && fav.distanceTo(self) > 6
                && random.nextFloat() < Math.min(0.6f, 0.12f * foodAid.gratitude(fav.getUUID()))) {
            followDrives++;
            return Option.FOLLOW;
        }
        return null;
    }

    /** FOLLOW options started because of gratitude (diagnostics, tests). */
    public int followDrives;
    /** Urgent crafting / ore / fish pulls taken (diagnostics, tests). */
    public int urgentCrafts;
    public int orePulls;
    public int fishHunts;
    private boolean huntFish;
    private boolean feedingItems;
    private boolean feedingCivic;
    private final com.rlclones.ai.civilization.CivicWork civicWork;
    private final com.rlclones.ai.civilization.SettlementMigration migration;
    public com.rlclones.ai.civilization.SettlementMigration migration(){return migration;}
    private final com.rlclones.ai.civilization.SettlementFounding founding;
    public com.rlclones.ai.civilization.SettlementFounding founding(){return founding;}
    public com.rlclones.ai.civilization.CivicWork civicWork() { return civicWork; }

    /** The nearest fish we could catch for food, seen lately. */
    @Nullable
    private Entity fishInSight(double radius) {
        long now = now();
        Entity best = null;
        double bestD = radius;
        for (Perception.Seen s : perception.remembered()) {
            if (s.entity instanceof net.minecraft.world.entity.animal.AbstractFish && now - s.lastSeen <= 40 && Senses.isFoodAnimal(s.entity)) {
                double d = s.entity.distanceTo(self);
                if (d < bestD) {
                    bestD = d;
                    best = s.entity;
                }
            }
        }
        return best;
    }
    @Nullable
    private Entity followTarget;
    /** Who the last FOLLOW went after (diagnostics, tests). */
    public String followDebug = "";

    /** Whom to follow: the helper we owe most if one is around, otherwise the nearest friend. */
    @Nullable
    private Entity pickFollowTarget(long now) {
        Player fav = foodAid.favourite(64);
        if (fav != null) {
            followDebug = fav.getGameProfile().getName() + " (helped us)";
            return fav;
        }
        Perception.Seen ally = Senses.nearestAlly(perception, self, self, now, 64);
        followDebug = ally == null ? "" : ally.entity.getName().getString();
        return ally == null ? null : ally.entity;
    }

    private void startOption(long now) {
        var decision = Senses.strategyDecision(perception, self, self, brain(), now);
        int s = decision.state();
        int mask = decision.mask();
        if (now < noPickUntil && !hasPickFor(null) && !self.isCreative()) {
            mask &= ~(Option.MINE.bit() | Option.QUARRY.bit() | Option.STAIRS.bit() | Option.SHAFT.bit());
        }
        if ((defense.rescuePending(now) || defense.battle(now) != null) && !com.rlclones.clone.CloneManager.coward() && forcedOption != Option.FLEE) mask |= Option.FIGHT.bit();
        if ((mask & BUSY_OPTIONS) != 0) {
            int idle = Option.STAIRS.bit() | Option.ACHIEVE.bit() | Option.SHAFT.bit();
            if (digPending(now) || stoneDig(mask)) {
                idle &= ~(Option.STAIRS.bit() | Option.SHAFT.bit()); // iron / diamonds are still to be had: digging is real work
            }
            if (forcedOption != null) {
                idle &= ~forcedOption.bit();
            }
            mask &= ~idle; // those are for when there is nothing else to do
        }
        for (Option co : CHURN_OPTIONS) {
            if (now < optionCooldown[co.ordinal()] && co != forcedOption && !(co==Option.FIGHT && (now<forceFightUntil || defense.rescuePending(now)))) {
                mask &= ~co.bit(); // it keeps ending at once: not now
            }
        }
        int o;
        Option committed = expedition.isLeading() ? Option.EXPEDITION : expedition.joinedOffer() != null ? Option.JOIN : null;
        Option planned = nextOption;
        nextOption = null;
        huntFish = false;
        weaknessRetreat = Senses.weaknessDisarmed(self)
                && com.rlclones.clone.CloneManager.fleeAllowed()
                && !Senses.threats(perception, self, now, 24).isEmpty();
        if (weaknessRetreat) {
            forceFightUntil = now;
            o = Option.FLEE.ordinal();
        } else if (endgame.holdsGround()) {
            o = Option.QUEST.ordinal(); // (in its fort by the blazes: the fight is run from there)
        } else if(now<forceFightUntil && (mask&Option.FIGHT.bit())!=0) {
            o=Option.FIGHT.ordinal();
        } else if ((mask & Option.FLEE.bit())!=0 && now>=forceFightUntil && survival.retreat(now,Senses.threats(perception,self,now,24).size(),Senses.threatLevel(perception,self,brain(),now)==2)) {
            o=Option.FLEE.ordinal();
        } else if ((mask&Option.FIGHT.bit())!=0&&defense.engage(now)&&forcedOption!=Option.FLEE&&!com.rlclones.clone.CloneManager.coward()) {
            o=Option.FIGHT.ordinal();defense.joined();
        } else if (planned != null && (mask & planned.bit()) != 0 && Senses.threats(perception, self, now, 16).isEmpty()) {
            o = planned.ordinal(); // our own plan: the tool before the job
        } else if (forcedOption != null && (mask & forcedOption.bit()) != 0) {
            o = forcedOption.ordinal();
        } else if (now < forceFightUntil && (mask & Option.FIGHT.bit()) != 0) {
            o = Option.FIGHT.ordinal(); // no way out: fight
        } else if (hungerReflex() && (mask & Option.EAT.bit()) != 0 && Senses.threats(perception, self, now, 16).isEmpty()) {
            o = Option.EAT.ordinal(); // before a trip's promise too (soak: starved on an expedition at food 0 with three items in the bag)
        } else if (committed != null && (mask & committed.bit()) != 0 && Senses.threats(perception, self, now, 16).isEmpty()) {
            o = committed.ordinal(); // a promise: keep going with the group until the trip is over
        } else {
            Option pull = drive(now, mask);
            if(pull==null)pull=development.roleChoice(mask,now);
            o = pull != null ? pull.ordinal() : brain().chooseStrategy(s, mask);
        }
        if (o < 0) {
            idleWhy = mask == 0 ? "choose:mask0" : "choose:none";
            return;
        }
        if (o == Option.FLEE.ordinal() && endgame.standsItsGround()) {
            o = (mask & Option.FIGHT.bit()) != 0 ? Option.FIGHT.ordinal() : Option.QUEST.ordinal();
        }
        option = Option.VALUES[o];
        development.start(option);
        String why = "";
        if (option == Option.FIGHT || option == Option.FLEE) {
            List<Perception.Seen> th = Senses.threats(perception, self, now, 16);
            if (!th.isEmpty()) {
                why = ":" + th.get(0).typeId + "@" + (int) th.get(0).pos.distanceTo(self.position());
            }
        } else if (optionLog.size() < 3) {
            why = "(v" + perception.visible().size() + " r" + perception.remembered().size() + ")"; // what it knew when it chose (diagnostics)
        }
        optionLog.add(option.name() + why);
        if (optionLog.size() > 30) {
            optionLog.remove(0);
        }
        optionState = s;
        optionTicks = 0;
        optionReward = 0;
        goal = null;
        fleeStuck = 0;
        if(option==Option.FLEE){corneredStand.reset();reachableRetreat=false;}
        lastFleeStuck = 0;
        fleeTurn = 0;
        lastFleeDist = -1;
        cakeAt = null;
        cakeTicks = 0;
        goalTimer = 0;
        calmTicks = 0;
        blockTarget = null;
        blockTicks = 0;
        blocksDone = 0;
        eatStarted = false;
        eatConsumed = false;
        eatFromOffhand = false;
        closeTicks = 0;
        switch (option) {
            case STORE -> storage.begin(Storage.Mode.STORE);
            case FETCH -> storage.begin(Storage.Mode.FETCH);
            case LOOT -> storage.begin(Storage.Mode.LOOT);
            case FARM -> {
                farming.reset();
                water.reset();
                farmWater = water.hasWork() && (wantWater || !farming.hasWork());
            }
            case DISCOVER -> discovery.begin();
            case QUEST -> endgame.begin();
            case BREW -> brewing.begin();
            case ANIMALS -> animals.begin();
            case FISH -> fishing.begin();
            case PORTAL -> portals.begin();
            case FEED -> {
                feedingCivic = civicWork.begin();
                if (feedingCivic) break;
                feedingItems = !foodAid.canHelp() && itemAid.canHelp();
                if (feedingItems) {
                    itemAid.begin();
                } else {
                    foodAid.begin();
                }
            }
            case BREED -> breeding.begin();
            case ACHIEVE -> achievements.begin();
            case STAIRS -> {
                markDigStart();
                if (ascendBegun) {
                    ascendBegun = false; // (beginAscent has set it up: no begin() to undo it)
                } else {
                    stairs.begin();
                }
            }
            case SHAFT -> {
                markDigStart();
                shafts.begin();
            }
            case FOLLOW -> followTarget = pickFollowTarget(now);
            case EXPEDITION -> {
                if (!expedition.isLeading()) {
                    Object[] hunt = huntTarget(now);
                    if (hunt != null) {
                        Entity foe = (Entity) hunt[0];
                        expedition.leadHunt(foe.blockPosition(), (Integer) hunt[1], net.minecraft.world.entity.EntityType.getKey(foe.getType()).toString());
                    } else {
                        BlockPos t = expedition.pickTarget(c -> visitedChunks.contains(c) || WORLD_VISITED.contains(c));
                        if (t != null && villageScoutWanted(now)) {
                            scouts++;
                            scoutAfter = now + 9000;
                            expedition.leadVillage(t, 0); // early: look for a village alone
                        } else if (t != null && !expedition.villageKnown && !structures.villageKnown && !trading.met && random.nextFloat() < 0.5f) {
                            expedition.leadVillage(t, expedition.companionsNeeded(t, brain())); // no village known yet: look for one
                        } else if (t != null) {
                            expedition.lead(t, expedition.companionsNeeded(t, brain()));
                        }
                    }
                }
            }
            case JOIN -> {
                if (expedition.joinedOffer() == null) {
                    expedition.join();
                }
            }
            default -> {
            }
        }
    }

    private Option lastWork;
    private long lastWorkAt;

    private void finishOption(boolean died) { finishOption(died,false); }
    private void finishOption(boolean died,boolean completed) {
        if (option == null) {
            return;
        }
        if(option==Option.EXPLORE){migration.cancel();founding.cancel();}
        development.finish(died,completed);
        if(option==Option.SHAFT)shafts.pause();
        if(option==Option.FLEE){survival.cancel();bridgeRetreat.reset();weaknessRetreat=false;}
        if(option==Option.FIGHT)ground.end(died);
        if (died) oreWorkLearning.failed(); else oreWorkLearning.cancel();
        if (option == Option.FEED && feedingCivic) { civicWork.cancel(); feedingCivic = false; }
        endedOption = option.name();
        endedAfter = optionTicks;
        if (option == Option.STAIRS || option == Option.SHAFT || option == Option.MINE || option == Option.QUARRY || option == Option.GATHER_WOOD || option == Option.FARM) {
            lastWork = option;
            lastWorkAt = now();
        } else if ((option == Option.FIGHT || option == Option.FLEE || option == Option.EAT || option == Option.HUNT) && lastWork != null && now() - lastWorkAt < 900 && !died) {
            nextOption = lastWork; // the interruption is over: the work that was broken off is gone back to (the planner takes it only if it is still possible and nothing threatens)
            lastWork = null;
        }
        if ((option == Option.EXPEDITION || option == Option.JOIN) && !died && !expedition.villageKnown && !storage.homeWanted()) { // (far from every base with the blocks for a house: build one here instead)
            homewardUntil = now() + 6000; // the trip is over: back to the base
        }
        if (option == Option.FIGHT || option == Option.HUNT) {
            closeCombatStep(died, died);
            target = null;
            dropVantage();
        }
        if (option == Option.SHAFT && (crafting.forcedTarget == Items.LADDER || crafting.forcedTarget == Items.STICK)) {
            crafting.forcedTarget = null;
        }
        long now = now();
        if (option == Option.STAIRS || option == Option.SHAFT) {
            noteDigEnd(now, died);
        }
        if (!died) {
            // the road to iron and diamonds: a new best (raw iron, ingots, the iron pickaxe, diamonds) is rewarded to the option that got there
            float score = Progression.score(self);
            if (bestProgress < 0) {
                bestProgress = score; // (what the clone starts with is not an achievement)
            } else if (score > bestProgress) {
                optionReward += (score - bestProgress) * 3f;
                progressRewards++;
                bestProgress = score;
            }
        }
        noteOptionEnd(option, optionTicks, optionReward, died, now);
        if (died) {
            optionReward -= 30f;
        }
        if (expedition.takeFinished()) {
            optionReward += 5f;
        }
        var decision = died ? null : Senses.strategyDecision(perception, self, self, brain(), now);
        int s2 = died ? 0 : decision.state();
        int mask2 = died ? 0 : decision.mask();
        float gamma = (float) Math.pow(0.995, Math.max(1, optionTicks));
        brain().learn(Brain.STRATEGY, optionState, option.ordinal(), optionReward, s2, died, gamma, mask2, 1f, false);
        if (option == Option.CRAFT) {
            crafting.reset();
            if (crafting.forcedTarget instanceof net.minecraft.world.item.PickaxeItem) {
                crafting.forcedTarget = null; // made (or not: the mining will ask again)
            }
        }
        if (option == Option.STORE || option == Option.FETCH || option == Option.LOOT) {
            storage.reset();
        }
        if (option == Option.FARM) {
            farming.reset();
            water.reset();
        }
        if (option == Option.CRAFT && crafting.forcedTarget == Items.TORCH) {
            crafting.forcedTarget = null;
        }
        if (option == Option.BREW) {
            brewing.reset();
        }
        if (option == Option.FISH) {
            fishing.reset();
        }
        endLook();
        if (self.isUsingItem() && !died) {
            self.stopUsingItem();
        }
        glassBreach = null;
        glassEnemy = null;
        motor.resetMining();
        motor.clearPath();
        motor.finishWorkAccess();
        BlockClaims.releaseOwner(self.level(),self.getUUID());
        blockTarget = null; // (no claim on it any more: anybody may take it now)
        option = null;
    }

    /** In a fire / a lit campfire (two of five soak deaths: a hunt and a tree felled over one): out to a free cell beside it at once. */
    private boolean fireStepReflex() {
        if (com.rlclones.clone.BodyTraits.of(self).fire() || self.fireImmune() || self.hasEffect(net.minecraft.world.effect.MobEffects.FIRE_RESISTANCE)) {
            return false;
        }
        if (now() - lastFireHurt > 15) {
            return false; // only once it has been burned (it stands by its campfire to cook on purpose: pushing it off every tick starved a soak)
        }
        ServerLevel level = self.serverLevel();
        net.minecraft.world.phys.AABB box = self.getBoundingBox().inflate(0.15, 0.05, 0.15);
        BlockPos hot = null;
        for (BlockPos p : BlockPos.betweenClosed(BlockPos.containing(box.minX, box.minY, box.minZ), BlockPos.containing(box.maxX, box.maxY, box.maxZ))) {
            if (burning(level, p)) {
                hot = p.immutable(); // (the box touches it: a lit campfire burns whoever overlaps it, not only who stands in its cell)
                break;
            }
        }
        if (hot == null) {
            return false;
        }
        Vec3 away = new Vec3(self.getX() - (hot.getX() + 0.5), 0, self.getZ() - (hot.getZ() + 0.5));
        if (away.lengthSqr() < 1.0E-4) {
            away = new Vec3(1, 0, 0);
        }
        away = away.normalize();
        motor.moveToward(self.position().add(away.scale(1.6)));
        return true;
    }

    private static boolean burning(ServerLevel level, BlockPos p) {
        BlockState st = level.getBlockState(p);
        return st.is(net.minecraft.tags.BlockTags.FIRE) || st.is(net.minecraft.tags.BlockTags.CAMPFIRES)
                && st.hasProperty(net.minecraft.world.level.block.CampfireBlock.LIT) && st.getValue(net.minecraft.world.level.block.CampfireBlock.LIT);
    }

    private long lastFireLog = -100000;
    private long lastFireHurt = -100000;
    private int farmFruitless;
    private int farmItemsBefore;
    private long scatterUntil;
    private Vec3 scatterGoal;

    /**
     * Packed in with a dozen others in a block or two (the queue in a staircase, the foot of one tree: three hundred clones made "cramming" deaths
     * of it, at 24): walk off a few blocks in a random direction before anything else, and a different one each time.
     */
    private boolean scatterReflex(long now) {
        if (now < scatterUntil && scatterGoal != null) {
            motor.navigate(scatterGoal, 1.0, false);
            return motor.stuckCount() <= 6;
        }
        if ((now + self.getId()) % 20 != 0 || self.isCreative()) {
            return false;
        }
        if (self.level().getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class, self.getBoundingBox().inflate(0.6, 0.3, 0.6), e -> e != self && e.isAlive()).size() < 12) {
            return false;
        }
        double a = self.getRandom().nextDouble() * Math.PI * 2;
        scatterGoal = self.position().add(Math.cos(a) * 5, 0, Math.sin(a) * 5);
        scatterUntil = now + 60;
        return false; // (from the next tick on)
    }

    /** Hungry (6 or less of 20) with something to eat in the bag that is not kept for the furnace. */
    /** At most this many clones dig stairs within 24 blocks of one another: a crowd of three hundred at one site made a cavern of it and nobody got on. */
    private static final int MAX_DIGGERS = 6;

    /** Other clones within {@code r} blocks that are digging stairs or a shaft just now. */
    public int diggersNear(double r) {
        int n = 0;
        int all = 0;
        for (net.minecraft.world.entity.player.Player p : self.level().players()) {
            if (p != self && p instanceof ClonePlayer c && c.controller() != null && p.isAlive() && p.distanceToSqr(self) < r * r) {
                all++;
                if (c.controller().option() == Option.STAIRS || c.controller().option() == Option.SHAFT) {
                    n++;
                }
            }
        }
        return all < 30 ? 0 : n; // (only in a real crowd: with a dozen about nobody is held back from digging - the soak got no iron when they were)
    }

    /** Hurt, and too hungry for wounds to close by themselves (they do from eighteen on). */
    private boolean wounded(float share) {
        return self.getHealth() < self.getMaxHealth() * share && self.getFoodData().getFoodLevel() < 18;
    }

    private boolean hungerReflex() {
        return !self.isCreative() && (self.getFoodData().getFoodLevel() <= 6 || wounded(0.7f) /* (soak: about with two hearts and meat in the bag for 25000 ticks, until the next arrow) */) && !self.isUsingItem()
                && (Equipment.bestFoodSlot(self) >= 0 || FoodAid.goodFood(self.getOffhandItem()) && !Equipment.keepForFurnace(self, self.getOffhandItem())); // (the off hand is where the food at the ready is kept)
    }

    private boolean miningEmergency(long now) {
        return escaping || self.isInWall() || self.isInLava() || self.isOnFire()
                || self.fallDistance > 3f || self.isInWater() && self.getAirSupply() < 60
                || self.getHealth() < self.getMaxHealth() * .35f
                || self.getFoodData().getFoodLevel() <= 2 || self.hurtTime > 0
                || Shade.exposed(self) || hostileWithin(3.5, now)
                || (option != Option.FIGHT && option != Option.FLEE && defense.engage(now));
    }

    private boolean shouldInterrupt(long now) {
        if (optionTicks < 10) {
            return false;
        }
        if (optionTicks > 20 && option != Option.EAT && option != Option.FIGHT && option != Option.FLEE && hungerReflex()
                && Senses.threats(perception, self, now, 16).isEmpty()) {
            return true; // a long dig / trip does not go on at food 0 with a meal in the bag
        }
        if (option == Option.FIGHT && endgame.holdsGround()) {
            return true; // back to its fort by the blazes
        }
        if (option == Option.FIGHT) {
            recheckCorneredExit(now);
            return !endgame.standsItsGround() && com.rlclones.clone.CloneManager.fleeAllowed() && now>=forceFightUntil && survival.retreat(now,Senses.threats(perception,self,now,24).size(),Senses.threatLevel(perception,self,brain(),now)==2);
        }
        if (option == Option.FLEE || option == Option.QUEST && endgame.holdsGround()) {
            return false;
        }
        if (endgame.holdsGround()) {
            return true; // (night has fallen: the wood can wait)
        }
        for (Perception.Seen s : perception.visible()) {
            if (s.entity instanceof Mob m && Senses.isHostileTo(m, self) && Senses.gap(self, m) < 8
                    && (m.getTarget() == self || Senses.isWindingUp(m))) {
                return true;
            }
        }
        if (optionTicks > 100 && self.getFoodData().getFoodLevel() <= 6 && hungryNoFood() && option != Option.HUNT && option != Option.FISH
                && option != Option.FARM && option != Option.EXPLORE && option != Option.FETCH && option != Option.EAT && option != Option.COLLECT
                && option != Option.ANIMALS) {
            return true; // starving with nothing to eat: whatever this is (storing, feeding others, digging) gives way to finding food (soak: 6 of 12 starved in STORE / FEED)
        }
        // a smelt waiting (ore in the bag and a furnace at hand, or iron ready in it): digging and the like give way, or the iron is never taken
        // (the soak left raw iron in the bag and finished batches in the furnace for thousands of ticks)
        if (optionTicks <= 200 || option != Option.STAIRS && option != Option.SHAFT && option != Option.QUARRY && option != Option.MINE && option != Option.EXPLORE) {
            return false;
        }
        // the stone for a better pickaxe is dug up on the way, and the way takes half the time with it (soak: one in five of those on the stairs went on with the wooden one, for 1200 ticks and more)
        if (now >= upgradeStop && Crafting.pickaxeUpgrade(self) != null) {
            upgradeStop = now + 1200;
            return true;
        }
        return crafting.smeltDue();
    }

    // ------------------------------------------------------------------ fighting (per enemy type Q-table)

    /** Jump attacks done with an axe / sweeps done with a sword (diagnostics, tests). */
    public int axeCrits;
    public int swordSweeps;

    /** Hostiles (the target included) standing within {@code radius} of the target. */
    private int enemiesAround(Entity t, double radius) {
        int n = 0;
        long now = now();
        for (Perception.Seen s : perception.remembered()) {
            if (now - s.lastSeen <= 40 && s.alive() && Senses.isHostileTo(s.entity, self) && s.entity.distanceTo(t) <= radius) {
                n++;
            }
        }
        return n;
    }

    private boolean validTarget(Entity e, boolean hunt, long now) {
        if (e == null || !e.isAlive() || e.isRemoved() || e.level() != self.level() || e.distanceTo(self) > 32) {
            return false;
        }
        Perception.Seen s = perception.get(e);
        if (s == null || now - s.lastSeen > (e == target && (vantage != null || vantageBase != null || ground.active()) ? 200 : 60)) {
            return false;
        }
        return hunt ? Senses.isFoodAnimal(e) : Senses.isHostileTo(e, self);
    }

    private Entity nearestPursuer(long now) {
        Entity best=null;double distance=Double.MAX_VALUE;
        for(var seen:Senses.threats(perception,self,now,24))if(seen.entity instanceof Mob mob && mob.getTarget()==self
                && (perception.isVisible(mob)||perception.clearLine(self.getEyePosition(),mob.getEyePosition()))) {
            double gap=Senses.gap(self,mob);if(gap<distance-.01 || Math.abs(gap-distance)<.01&&mob==target){distance=gap;best=mob;}
        }
        return best;
    }
    private void switchCombatTarget(Entity enemy,long now) {
        closeCombatStep(false,false);motor.resetMining();motor.clearPath();dropVantage();
        target=enemy;targetType=Perception.typeId(enemy);combatState=-1;action=null;fightBest=Double.MAX_VALUE;
        fightBestAt=now;fightDigs=fightWalk=fightBlocked=0;fightSecond=null;glassBreach=null;glassEnemy=null;retargets++;
    }

    private Entity pickHostile(long now) {
        Entity pursuer=nearestPursuer(now);if(pursuer!=null)return pursuer;
        Entity best = null;
        double bestScore = Double.MAX_VALUE;
        for (Perception.Seen s : perception.remembered()) {
            if (now - s.lastSeen > 60 || !s.alive() || !Senses.isHostileTo(s.entity, self) || unreachable(s.entity, now)) {
                continue;
            }
            double score = Senses.gap(self, s.entity);
            if (score > 24) {
                continue;
            }
            if (s.entity instanceof Mob m && m.getTarget() == self) {
                score -= 6;
            } else if (s.entity instanceof Mob m && m.getTarget() != null) {
                score -= 2;
            }
            if (s.entity instanceof net.minecraft.world.entity.monster.Creeper && score < 8) {
                score -= 3; // a creeper first: it blows up if left
            }
            if (!s.visible) {
                score += 4;
            }
            if (score < bestScore) {
                bestScore = score;
                best = s.entity;
            }
        }
        return best;
    }

    /** Mobs given up on for a while: heard or remembered behind walls, the clone made no headway towards them (id -> until). */
    private final java.util.Map<Integer, Long> unreachableMobs = new java.util.HashMap<>();
    private double fightBest = Double.MAX_VALUE;
    private long fightBestAt;
    private int fightDigs;
    private int fightWalk;
    private int fightBlocked;
    private BlockPos glassBreach;
    private Entity glassEnemy;
    public int glassBreaches;
    @Nullable
    private BlockPos fightSecond;
    private boolean fightDebugSet, fightDebugVisible;
    private double fightDebugDistance, fightDebugBest;
    private long fightDebugSince;
    private int fightDebugDigs;

    /** Format the last recorded fight state only when a diagnostic consumer asks for it. */
    public String fightDebug() {
        return fightDebugSet ? String.format("d=%.1f best=%.1f since=%d vis=%s digs=%d",
                fightDebugDistance,fightDebugBest,fightDebugSince,fightDebugVisible,fightDebugDigs) : "";
    }
    private int lastFightId = -1;
    private long lastFightAt;
    /** Fights given up because the enemy could not be got at (tests, soak). */
    public int unreachableGiveUps;
    /** Times the clone turned to a nearer enemy in the middle of a fight (tests, soak). */
    public int retargets;

    /** Prey we did not get to lately. Unlike an enemy it stays given up while it is in sight. (Not fish: those are out of sight half the time, and marked for it by the fight.) */
    public boolean preyGivenUp(Entity e, long now) {
        Long until = unreachableMobs.get(e.getId());
        return until != null && now < until && simplePrey(e);
    }

    public boolean unreachable(Entity e, long now) {
        if (defense.rescueFor(e,now)) return false;
        Long t = unreachableMobs.get(e.getId());
        if (t == null) {
            return false;
        }
        if (now >= t || perception.canSee(e) || self.hurtTime>0 && self.getLastHurtByMob()==e) {
            unreachableMobs.remove(e.getId());
            return false;
        }
        return true;
    }

    private final java.util.Map<Integer,Long> heardProbeAfter=new java.util.HashMap<>();
    public boolean ignoreBlockedSound(Perception.Seen seen,long now) {
        if (defense.rescueFor(seen.entity,now)) return false;
        if(unreachable(seen.entity,now))return true;
        if(seen.visible||seen.heardAt<0||self.hurtTime>0||((now+self.getId())%20)!=0||now<heardProbeAfter.getOrDefault(seen.id,0L))return false;
        if(heardProbeAfter.size()>128)heardProbeAfter.clear();heardProbeAfter.put(seen.id,now+40);
        if(perception.clearLine(self.getEyePosition(),seen.entity.getEyePosition()))return false;
        var wall=motor.obstruction(seen.entity.blockPosition().above());
        if(wall!=null&&!motor.canClearWorkBlock(wall)&&motor.pathTo(seen.pos)==null){
            if(unreachableMobs.size()>256)unreachableMobs.clear();unreachableMobs.put(seen.id,now+600);unreachableGiveUps++;return true;
        }
        return false;
    }

    /** Kinds of animal that hurt us once (never walked up to with nothing but the weapon again): by type id. */
    private final java.util.Set<String> hurtByAnimal = new java.util.HashSet<>();

    /** A farm animal that cannot hurt a player (and has not): hunted by walking up and hitting it, none of the fighting tactics (blocks, backing off, strafing). */
    private boolean simplePrey(Entity e) {
        return e instanceof net.minecraft.world.entity.animal.Cow || e instanceof net.minecraft.world.entity.animal.Pig
                || e instanceof net.minecraft.world.entity.animal.Sheep || e instanceof net.minecraft.world.entity.animal.Chicken
                ? !hurtByAnimal.contains(Perception.typeId(e)) : false;
    }

    public int simpleHunts;

    /** All of them at the foot of a drop: hit from the edge, or gone down to together; a strong one: taken on in turns. True: that was this tick's fight. */
    private boolean fromTheLedge(long now) {
        Ledge.Say say = forcedAction != null ? Ledge.Say.NOTHING : ledge.tick(target, now);
        if (say == Ledge.Say.NOTHING && forcedAction == null) {
            say = pack.tick(target, now);
            Entity other = pack.elsewhere();
            if (other != null) {
                switchCombatTarget(other, now);
                return true;
            }
        }
        if (say == Ledge.Say.NOTHING) {
            return false;
        }
        lastFightId = target.getId();
        lastFightAt = fightBestAt = now;
        fightBlocked = 0;
        ground.end(false);
        if (action != null && (say == Ledge.Say.HOLD || action != CombatAction.SHOOT)) {
            closeCombatStep(false, false);
        }
        if (say == Ledge.Say.SHOOT) {
            combatTick();
        }
        return true;
    }

    private boolean runFight(long now, boolean hunt) {
        if (Senses.weaknessDisarmed(self)) {
            if (action != null) closeCombatStep(false, false);
            ground.end(false);
            if (hunt) { motor.stop(); return true; }
            // With the global flee switch off, defend in place or make a short
            // safe tactical retreat, rather than force the FLEE strategy.
            if (com.rlclones.clone.CloneManager.fleeAllowed()
                    && !Senses.threats(perception, self, now, 24).isEmpty()) return true;
            weaknessSpacing(now);
            return false;
        }
        weaknessGoal = null;
        weaknessRecheck = 0;
        if (!hunt && !miningEmergency(now) && !hostileWithin(3.5,now) && defense.rescueTick(now)) {
            if(action!=null)closeCombatStep(false,false);
            ground.end(false); fightBestAt=now; fightBlocked=0;
            return false;
        }
        if (!hunt && !endgame.wantsSpawner() && spawners.underFire(target, now)) {
            if (action != null) closeCombatStep(false, false);
            ground.end(false);
            fightBestAt = now;
            fightBlocked = 0;
            return false; // the cage they come out of goes first
        }
        if (!hunt && Senses.threats(perception, self, now, 24).isEmpty() && defense.goToBattle(now)) {
            if (action != null) closeCombatStep(false, false);
            ground.end(false);
            fightBestAt = now;
            fightBlocked = 0;
            return false;
        }
        if(!hunt&&target!=null){Entity pursuer=nearestPursuer(now);if(pursuer!=null&&pursuer!=target)switchCombatTarget(pursuer,now);}
        if(!hunt&&target!=null&&unreachable(target,now)){closeCombatStep(false,false);target=null;dropVantage();}
        if (hunt && target instanceof net.minecraft.world.entity.animal.Animal prey && prey.isAlive() && simplePrey(prey)) {
            lastFightId = prey.getId();
            lastFightAt = now;
            double away = self.distanceTo(prey);
            if (away < fightBest - 1.0) {
                fightBest = away;
                fightBestAt = now;
            }
            // (near enough to hit and still not hit: five seconds tell. After ten the others out of the corner of its eye were forgotten as well, and it walked off)
            if (now - fightBestAt > (motor.withinReach(prey) ? 100 : 200)) {
                unreachableMobs.put(prey.getId(), now + 2400); // in reach behind a corner, or in a pit: another one (soak: 26000 ticks spent looking at one animal)
                target = null;
                return true;
            }
            motor.lookAt(prey);
            if (!motor.withinReach(prey)) {
                motor.navigate(prey.position(), 0.8, true);
            } else {
                motor.stop();
                int w = Equipment.bestWeaponSlot(self);
                if (w >= 0) {
                    Equipment.select(self, w);
                }
                if (motor.canHit(prey) && self.getAttackStrengthScale(0.5f) >= 0.9f) {
                    motor.attack(prey);
                    simpleHunts++;
                    fightBestAt = now;
                }
            }
            return false; // (a dead one ends the fight on the next look; the drops are picked up as usual)
        }
        if (!hunt && target != null && fromTheLedge(now)) {
            return false;
        }
        if (target != null) {
            lastFightId = target.getId();
            lastFightAt = now;
            double d = self.distanceTo(target);
            if(ground.active()&&fightSecond==null&&fightBlocked==0&&motor.stuckCount()==0&&!self.horizontalCollision)fightBestAt=now;
            if (d < fightBest - 1.0) {
                fightBest = d;
                fightBestAt = now;
            }
            fightDebugSet=true;fightDebugDistance=d;fightDebugBest=fightBest;
            fightDebugSince=now-fightBestAt;fightDebugVisible=perception.isVisible(target);fightDebugDigs=fightDigs;
            if (d > 2.5 && d <= 24 && now % 10 == 0) {
                // seen, but no way to it on foot (behind a wall, through a window): after 2 seconds of that the wall is dug, instead of building towers to look over it
                fightBlocked = motor.obstruction(target.blockPosition().above()) != null && motor.pathTo(target.position()) == null ? fightBlocked + 10 : 0;
            }
            // Attack through a glass opening only for a currently known hostile. The regular
            // base-protection rule remains intact for walls, storage and other blocks.
            if (!hunt && validTarget(target,false,now) && Senses.isHostileTo(target,self)
                    && d <= 12 && (perception.isVisible(target) || glassEnemy == target)) {
                if (glassEnemy != target || !motor.canBreachGlass(glassBreach)) glassBreach = null;
                if (glassBreach == null && perception.isVisible(target) && (now + self.getId()) % 10 == 0) {
                    BlockPos glass = motor.combatGlassBetween(target);
                    if (glass != null && (motor.pathTo(target.position()) == null || motor.stuckCount() >= 2 || now - fightBestAt > 60)) {
                        // Keep the existing team readiness check for dangerous opponents.
                        if (now < forceFightUntil || !defense.regroup(target, now)) {
                            glassBreach = glass;
                            glassEnemy = target;
                        }
                    }
                }
                if (glassBreach != null) {
                    ground.end(false);
                    if (action != null) closeCombatStep(false,false);
                    BlockPos opening = glassBreach;
                    if (self.getEyePosition().distanceTo(Vec3.atCenterOf(opening)) > Motor.BLOCK_REACH - .3) {
                        if (motor.stuckCount() <= 3 && ++fightWalk < 200) {
                            motor.navigate(motor.approachPoint(opening),1,false);
                            return false;
                        }
                        glassBreach = null;
                    } else {
                        motor.stop(); motor.cancelJump();
                        Equipment.select(self, Equipment.bestToolSlot(self,self.level().getBlockState(opening)));
                        if (motor.mine(opening)) {
                            glassBreaches++; fightDigs++; fightWalk = 0; fightBestAt = now;
                            fightBlocked = 0; motor.clearPath(); motor.resetStuck();
                            // A high window alone is not a walkable opening. Only remove the
                            // lower glass pane as well, never the solid foundation.
                            glassBreach = opening.getY() > self.getBlockY() && motor.canBreachGlass(opening.below())
                                    ? opening.below() : null;
                        }
                        return false;
                    }
                }
            } else { glassBreach = null; glassEnemy = null; }
            if (fightSecond != null) {
                BlockState below = self.serverLevel().getBlockState(fightSecond);
                if (!motor.canClearWorkBlock(fightSecond) || below.isAir() || !below.getFluidState().isEmpty() || below.getDestroySpeed(self.serverLevel(), fightSecond) < 0
                        || below.requiresCorrectToolForDrops() && Equipment.bestToolSlot(self, below) < 0 || self.getEyePosition().distanceTo(Vec3.atCenterOf(fightSecond)) > Motor.BLOCK_REACH - 0.3) {
                    fightSecond = null;
                } else {
                    ground.end(false);motor.stop();motor.cancelJump();
                    Equipment.select(self, Equipment.bestToolSlot(self, below));
                    if (motor.mine(fightSecond)) {
                        fightSecond = null; // (the opening is two high now: a clone fits through)
                        fightBestAt = now;
                    }
                    return false;
                }
            }
            if ((now - fightBestAt > 100 || fightBlocked >= 40) && d > 2.5 && d <= 24 && fightDigs < 60) {
                // no headway (behind a wall, a window, a ceiling - seen or not): dig through what is between us, block after block (never the walls of a base) before giving up
                BlockPos wall = motor.obstruction(target.blockPosition().above());
                if (wall != null && motor.canClearWorkBlock(wall) && !self.serverLevel().getBlockState(wall).isAir() && (!self.serverLevel().getBlockState(wall).requiresCorrectToolForDrops()
                        || Equipment.bestToolSlot(self, self.serverLevel().getBlockState(wall)) >= 0) && !BlockClaims.takenByOther(self.level(), wall, self.getUUID(), now)
                        && com.rlclones.clone.Bases.get(self.getServer()).nearest(self.level().dimension(), Vec3.atCenterOf(wall), 12) == null) {
                    ground.end(false);
                    BlockClaims.claim(self.level(), wall, self.getUUID(), now);
                    if (self.getEyePosition().distanceTo(Vec3.atCenterOf(wall)) > Motor.BLOCK_REACH - 0.6) {
                        if (motor.stuckCount() <= 3 && ++fightWalk < 200) {
                            motor.navigate(motor.approachPoint(wall), 1.0, false); // the wall is further than an arm: up to it first
                            return false;
                        }
                    } else {
                        motor.stop();motor.cancelJump();
                        Equipment.select(self, Equipment.bestToolSlot(self, self.serverLevel().getBlockState(wall)));
                        if (motor.mine(wall)) {
                            fightDigs++;
                            fightWalk = 0;
                            fightBestAt = now;
                            fightSecond = wall.below(); // and the block under it: an opening two high to charge through
                        }
                        return false;
                    }
                }
            }
            if(!hunt && (!perception.isVisible(target)||motor.stuckCount()>0) && now-fightBestAt>20) {
                int before=motor.workBlocksCleared;
                if(motor.clearWorkObstruction(target.getEyePosition(),target.blockPosition())){ground.end(false);if(motor.workBlocksCleared>before){fightDigs+=motor.workBlocksCleared-before;fightBestAt=now;
                    if(motor.lastWorkBlockCleared!=null&&motor.lastWorkBlockCleared.getY()>self.getBlockY())fightSecond=motor.lastWorkBlockCleared.below();}return false;}
            }
            if (now - fightBestAt > (perception.isVisible(target) ? 900 : 60) && d > 2.5) {
                // it is behind a wall (seen through a slit: much later) or a ceiling (heard, remembered): ramming the block between us gets nowhere - left alone for two minutes
                unreachableMobs.put(target.getId(), now + 2400);
                unreachableGiveUps++;
                closeCombatStep(true, false);
                target = null;
                dropVantage();
                fightBest = Double.MAX_VALUE;
                fightDigs = 0;
                fightWalk = 0;
                return true;
            }
        }
        if (target != null && !hunt && optionTicks % 10 == 0 && !(target instanceof Mob tm && tm.getTarget() == self && Senses.gap(self, target) <= 3.0)) {
            // another enemy is much nearer than the one being gone for (close beside us, or in front of us): that one first
            Entity near = pickHostile(now);
            if (near != null && near != target && near.isAlive()) {
                double gn = Senses.gap(self, near);
                double gt = Senses.gap(self, target);
                if (gn <= 3.5 && gt > gn + 1.5 || gn + 3 < gt) {
                    closeCombatStep(false, false);
                    target = near;
                    targetType = Perception.typeId(near);
                    combatState = -1;
                    action = null;
                    fightBest = Double.MAX_VALUE;
                    fightBestAt = now;
                    fightDigs = 0;
                    dropVantage();
                    retargets++;
                }
            }
        }
        if (target != null && !validTarget(target, hunt, now)) {
            closeCombatStep(true, false);
            target = null;
            dropVantage();
        }
        if (target == null) {
            Perception.Seen animal = hunt ? Senses.nearestAnimal(perception, self, now, 24) : null;
            Entity fish = hunt && huntFish ? fishInSight(24) : null;
            target = hunt ? (fish != null ? fish : animal == null ? null : animal.entity) : pickHostile(now);
            if (hunt && target instanceof net.minecraft.world.entity.animal.AbstractFish) {
                fishHunts++; // count the actual target, regardless of which strategy selected HUNT
            }
            if (target == null) {
                return true;
            }
            if (target.getId() != lastFightId || now - lastFightAt > 300) {
                fightBest = Double.MAX_VALUE; // (the same enemy picked up again after a restart of the option keeps its count: no headway is no headway)
                fightBestAt = now;
                fightDigs = 0;
            }
            targetType = Perception.typeId(target);
            combatState = -1;
            action = null;
            Equipment.manage(self, true); // weapon in hand, shield in the off hand before the fight starts
            if (!hunt) {
                brain().knowledge(targetType).encounters++;
                if (fromTheLedge(now)) {
                    return false; // (one tick of the ordinary fight was enough for a leap over the edge)
                }
            }
        }
        if(!hunt&&target!=null&&now>=forceFightUntil&&defense.regroup(target,now)){if(action!=null)closeCombatStep(false,false);return false;}
        if(!hunt&&target!=null&&forcedAction==null&&tunnelBarricade.tick(target,now)) {
            if(action!=null)closeCombatStep(false,false);
            return false;
        }
        if(!hunt&&target!=null&&forcedAction==null&&sizeTactics.tick(target,now)) {
            if(action!=null)closeCombatStep(false,false);
            return false;
        }
        if(!hunt&&target!=null&&forcedAction==null){
            boolean tactical=ground.tick(target,now);
            if(ground.cancelAction&&action!=null)closeCombatStep(false,false);
            if(tactical)return false;
        }
        combatTick();
        return false;
    }

    /** Consecutive HOLD decisions / times a long HOLD was broken off (diagnostics, tests). */
    private int holdStreak;
    public int holdBreaks;

    private Specials.Extra extraSpecial;

    private void combatTick() {
        if (action == null || actionDone || actionTicks >= action.duration) {
            EnemyKnowledge k = brain().knowledge(targetType);
            int s = Senses.combatState(self, target, k, sinceEnemyAttack(target), Senses.crowd(perception, self));
            int mask = Senses.combatMask(self) & ~uselessActions();
            if(ground.active())mask&=~CombatAction.POSITION.bit();
            holdStreak = action == CombatAction.HOLD ? holdStreak + 1 : 0;
            if (holdStreak >= 2 && forcedAction != CombatAction.HOLD && (mask & ~CombatAction.HOLD.bit()) != 0) {
                mask &= ~CombatAction.HOLD.bit(); // looked on long enough: do something (strike, step, shoot, back off)
                holdBreaks++;
            }
            if (action != null && combatState >= 0) {
                brain().learn(targetType, combatState, action.ordinal(), stepReward, s, false,
                        (float) Config.get(Config.DISCOUNT, 0.9), mask, 1f, false);
            }
            CombatAction prev = action;
            extraSpecial = null;
            CombatAction free = freeHit();
            if (free == null && forcedAction == null) {
                // a clone mob's own attack that is ready and in reach is used (often): the learning decides the rest
                for (int slot = 0; slot < 2 && free == null; slot++) {
                    CombatAction sp = slot == 0 ? CombatAction.SPECIAL : CombatAction.SPECIAL2;
                    if ((mask & sp.bit()) != 0 && Specials.ready(self, target, slot) && random.nextFloat() < 0.7f) {
                        free = sp;
                    }
                }
            }
            if (free == null && forcedAction == null) {
                var extra = Specials.readyExtra(self,target);
                if (extra != null && random.nextFloat() < 0.7f) {
                    extraSpecial=extra;
                    mask |= CombatAction.SPECIAL.bit();
                    free=CombatAction.SPECIAL;
                }
            }
            CombatAction pick = forcedAction != null ? forcedAction
                    : (ground.exposed()||ledge.shooting()||pack.shooting())&&(mask&CombatAction.SHOOT.bit())!=0?CombatAction.SHOOT
                    : free != null && (mask & free.bit()) != 0 ? free : null;
            int a = pick != null && (mask & pick.bit()) != 0 ? pick.ordinal() : brain().chooseCombat(targetType, s, mask);
            if (a < 0) {
                return;
            }
            action = CombatAction.VALUES[a];
            if (action != CombatAction.SPECIAL) extraSpecial = null;
            combatState = s;
            stepReward = 0;
            actionTicks = 0;
            actionDone = false;
            beginAction(prev);
        }
        executeAction();
        actionTicks++;
        stepReward -= 0.01f;
    }

    /** Ends the running combat decision: terminal when the fight is over (enemy gone / clone died). */
    private void closeCombatStep(boolean terminal, boolean died) {
        if (action != null && combatState >= 0 && targetType != null) {
            if (died) {
                stepReward -= 25f;
            }
            if (terminal || target == null || !target.isAlive()) {
                brain().learn(targetType, combatState, action.ordinal(), stepReward, 0, true, 0f, 0, 1f, false);
            } else {
                int s = Senses.combatState(self, target, brain().knowledge(targetType), sinceEnemyAttack(target), Senses.crowd(perception, self));
                brain().learn(targetType, combatState, action.ordinal(), stepReward, s, false,
                        (float) Config.get(Config.DISCOUNT, 0.9), Senses.combatMask(self), 1f, false);
            }
        }
        if (!died && self.isUsingItem() && (action == CombatAction.BLOCK || action == CombatAction.SHOOT || action == CombatAction.USE_ITEM)) {
            if ((action == CombatAction.SHOOT || action == CombatAction.USE_ITEM) && !drawnBow()
                    && Equipment.rangedKind(self.getUseItem())==Equipment.RangedKind.NONE) {
                self.releaseUsingItem();
            } else {
                self.stopUsingItem(); // a half-aimed bow is lowered, not loosed (it might be pointing at a friend)
            }
        }
        if (!died && (action == CombatAction.SHOOT || action == CombatAction.PILLAR || action == CombatAction.USE_ITEM)) {
            Equipment.manage(self, true);
        }
        action = null;
        combatState = -1;
        stepReward = 0;
    }

    private boolean drawnBow() {
        return Equipment.rangedKind(self.getUseItem()) == Equipment.RangedKind.BOW;
    }

    private void beginAction(CombatAction prev) {
        if (prev == CombatAction.BLOCK && action != CombatAction.BLOCK && self.isUsingItem()) {
            self.stopUsingItem();
        }
        if ((prev == CombatAction.SHOOT || prev == CombatAction.USE_ITEM) && action != prev && self.isUsingItem()) {
            if (drawnBow()) {
                self.stopUsingItem();
            } else {
                self.releaseUsingItem();
            }
        }
        if ((prev == CombatAction.SHOOT || prev == CombatAction.PILLAR || prev == CombatAction.USE_ITEM) && action != prev) {
            Equipment.manage(self, true);
        }
        switch (action) {
            case CRIT_ATTACK -> {
                // a jump attack lands hardest with an axe
                int axe = Equipment.bestOfKind(self, net.minecraft.world.item.AxeItem.class);
                if (axe >= 0) {
                    Equipment.select(self, axe);
                }
            }
            case ATTACK -> {
                // several enemies side by side: the sword's sweep hits them all
                if (target != null && enemiesAround(target, 2.5) >= 2) {
                    int sword = Equipment.bestOfKind(self, net.minecraft.world.item.SwordItem.class);
                    if (sword >= 0) {
                        Equipment.select(self, sword);
                    }
                }
            }
            case PILLAR -> {
                pillarBase = motor.pillarBase();
                pillarPlaced = false;
                Equipment.select(self, Equipment.pillarBlockSlot(self));
            }
            case SHOOT -> {
                if (!Equipment.canFire(self, self.getMainHandItem()) && !Equipment.offhandRanged(self)) {
                    Equipment.select(self, Equipment.rangedSlot(self));
                }
            }
            case USE_ITEM -> useMode = -1;
            case POSITION -> {
                spot = target == null ? null : com.rlclones.ai.combat.Terrain.bestSpot(self, target);
                if (spot == null) {
                    actionDone = true;
                } else {
                    positions++;
                }
            }
            default -> {
            }
        }
    }

    private int ignoreTarget = -1;
    private long ignoreSince;
    /** The kind that went on with another's target after our hit is not drawn off it: learned once (and shared by the brain); then, while it is not after us, the plain efficient hit. */
    @Nullable
    private CombatAction freeHit() {
        Entity t = target;
        if (!(t instanceof net.minecraft.world.entity.Mob m) || !m.isAlive()) {
            return null;
        }
        var k = brain().knowledge(targetType);
        boolean onUs = m.getTarget() == self;
        if (k.has(EnemyKnowledge.IGNORES_US) && !onUs && !k.isRanged() && !k.has(EnemyKnowledge.EXPLOSIVE) && self.getHealth() >= 8) {
            return Senses.gap(self, t) > 2.5 ? CombatAction.APPROACH : CombatAction.ATTACK;
        }
        if (m.getLastHurtByMob() == self && !onUs && m.getTarget() instanceof Player) {
            if (ignoreTarget != m.getId()) {
                ignoreTarget = m.getId();
                ignoreSince = now();
            } else if (now() - ignoreSince > 40) {
                k.trait(EnemyKnowledge.IGNORES_US);
                ignoreSince = Long.MAX_VALUE / 2;
            }
        } else if (onUs) {
            ignoreTarget = -1;
        }
        return null;
    }

    /** Ticks in a row stepping back got us nowhere (a wall behind us). */
    private int cornered;
    /** Steps back between two blows (tests). */
    public int stepsBack;

    /**
     * Our sword reaches three blocks, their fists one and a half: while it is not ready for a full blow yet, out of their reach; then the next one from as far as it goes.
     * Not with the shield up, from shooters (they only gain by it) or from what is quicker than we are.
     */
    private boolean keepsOff(Entity t) {
        if (option != Option.FIGHT || forcedAction != null || !self.onGround() || self.isInWater() || self.isUsingItem() || self.getAttackStrengthScale(0.5f) >= 0.85f && !(t instanceof LivingEntity e && e.hurtTime > 4)
                || action != CombatAction.APPROACH && action != CombatAction.ATTACK && action != CombatAction.SPRINT_ATTACK && action != CombatAction.HOLD
                && action != CombatAction.STRAFE_LEFT && action != CombatAction.STRAFE_RIGHT && action != CombatAction.POSITION) {
            return false;
        }
        Vec3 away = Vec3.ZERO;
        for (Perception.Seen s : Senses.threats(perception, self, now(), 4)) {
            if (!ground.highUseful(s.entity) || s.entity instanceof LivingEntity e && e.isBaby()) {
                return false;
            }
            double g = Senses.gap(self, s.entity);
            if (g < 2.2) {
                away = away.add(self.position().subtract(s.entity.position()).multiply(1, 0, 1).normalize().scale(2.4 - g));
            }
        }
        if (away.lengthSqr() < 0.01) {
            return false;
        }
        cornered = self.horizontalCollision || self.getDeltaMovement().horizontalDistanceSqr() < 0.0004 ? cornered + 1 : Math.max(0, cornered - 1);
        if (cornered > 12) {
            cornered = cornered > 40 ? 0 : cornered;
            return false; // the back to the wall: the ordinary fight for a while
        }
        motor.moveToward(self.position().add(away.normalize().scale(2)));
        motor.lookAt(t);
        stepsBack++;
        return true;
    }

    private void executeAction() {
        Entity t = target;
        if (keepsOff(t)) {
            return;
        }
        double gap = Senses.gap(self, t);
        // Horizontal movement alone cannot close the vertical gap to a fish below us.
        // Keep the learned combat action and the motor's normal air-supply safety check.
        if (option == Option.HUNT && t instanceof net.minecraft.world.entity.animal.AbstractFish
                && self.isInWater() && t.getY() < self.getY() - 0.8
                && (action == CombatAction.APPROACH || action == CombatAction.ATTACK
                    || action == CombatAction.CRIT_ATTACK || action == CombatAction.SPRINT_ATTACK)) {
            motor.dive();
        }
        switch (action) {
            case APPROACH -> {
                motor.lookAt(t);
                if (gap > 1.5) {
                    motor.navigate(t.position(), 1.0, gap > 3.5);
                } else {
                    motor.moveToward(t.position());
                }
            }
            case ATTACK -> {
                motor.lookAt(t);
                if (motor.canHit(t) && !Motor.red(t)) {
                    if (self.getMainHandItem().getItem() instanceof net.minecraft.world.item.SwordItem && self.onGround() && !self.isSprinting()
                            && enemiesAround(t, 2.5) >= 2) {
                        swordSweeps++;
                    }
                    motor.attack(t);
                    actionDone = true;
                } else if (!motor.withinReach(t)) {
                    motor.moveToward(t.position());
                }
            }
            case CRIT_ATTACK -> {
                motor.lookAt(t);
                int axe = Equipment.bestOfKind(self, net.minecraft.world.item.AxeItem.class);
                if (axe >= 0 && !(self.getMainHandItem().getItem() instanceof net.minecraft.world.item.AxeItem) && !self.isUsingItem()) {
                    Equipment.select(self, axe); // the axe stays in hand for the whole jump
                }
                critDebug = "t=" + actionTicks + " ground=" + self.onGround() + " vy=" + String.format("%.2f", self.getDeltaMovement().y) + " hit="
                        + motor.canHit(t) + " gap=" + String.format("%.2f", gap) + " hand=" + self.getMainHandItem();
                if (actionTicks == 0 && self.onGround()) {
                    motor.jump();
                }
                if (!motor.withinReach(t)) {
                    motor.moveToward(t.position());
                }
                if (!self.onGround() && self.getDeltaMovement().y < 0 && motor.canHit(t) && !Motor.red(t)) {
                    if (self.getMainHandItem().getItem() instanceof net.minecraft.world.item.AxeItem) {
                        axeCrits++;
                    }
                    motor.attack(t);
                    actionDone = true;
                } else if (actionTicks > 3 && self.onGround()) {
                    actionDone = true;
                }
            }
            case SPRINT_ATTACK -> {
                motor.lookAt(t);
                motor.moveToward(t.position());
                motor.sprint(true);
                if (motor.canHit(t) && !Motor.red(t)) {
                    motor.attack(t);
                    actionDone = true;
                }
            }
            case RETREAT -> {
                motor.lookAt(t);
                motor.moveAwayFrom(t.position());
            }
            case STRAFE_LEFT -> {
                motor.lookAt(t);
                motor.strafe(1f);
            }
            case STRAFE_RIGHT -> {
                motor.lookAt(t);
                motor.strafe(-1f);
            }
            case BLOCK -> {
                motor.lookAt(t);
                if (gap > Senses.REACH_GAP) {
                    motor.moveToward(t.position()); // advance behind the raised shield
                }
                if (!self.isUsingItem()) {
                    if (!Equipment.hasShield(self) || !motor.useHeldItem(InteractionHand.OFF_HAND)) {
                        actionDone = true;
                    }
                }
            }
            case HOLD -> motor.lookAt(t);
            case SHOOT -> {
                if (!seekVantage(t)) {
                    shoot(t, gap);
                }
            }
            case USE_ITEM -> useLearned(t);
            case SPECIAL, SPECIAL2 -> {
                motor.lookAt(t);
                int sp = extraSpecial != null && action == CombatAction.SPECIAL
                        ? Specials.actExtra(self,t,extraSpecial)
                        : Specials.act(self, t, action == CombatAction.SPECIAL ? 0 : 1);
                if (sp == Specials.DONE) {
                    specialUses++;
                    if (extraSpecial != null && action == CombatAction.SPECIAL) extraSpecialUses++;
                    actionDone = true;
                } else if (sp == Specials.BUSY) {
                    motor.stop(); // charging (a beam, a fireball, a sonic boom): stand and face it
                } else if (gap > 3) {
                    motor.navigate(t.position(), 1.0, gap > 6);
                }
            }
            case PILLAR -> pillar();
            case POSITION -> {
                motor.lookAt(t);
                if (spot == null || Motor.horizontalDistance(self.position(), Vec3.atBottomCenterOf(spot)) < 0.7) {
                    actionDone = true;
                } else {
                    motor.navigate(Vec3.atBottomCenterOf(spot), 0.6, true);
                }
            }
        }
    }

    /** The better spot a POSITION action is walking to / how many were started (tests). */
    private BlockPos spot;
    public int positions;

    /** Fire whatever ranged weapon we carry, operated the way that weapon type is operated by a player. */
    private void shoot(Entity t, double gap) {
        ItemStack held = self.getMainHandItem();
        InteractionHand hand = InteractionHand.MAIN_HAND;
        boolean drawingOff = self.isUsingItem() && self.getUsedItemHand() == InteractionHand.OFF_HAND
                && Equipment.rangedKind(self.getUseItem()) != Equipment.RangedKind.NONE;
        if (!Equipment.canFire(self, held) && (drawingOff || Equipment.offhandRanged(self))) {
            hand = InteractionHand.OFF_HAND; // the sword stays in the main hand: shoot with the off hand
            held = self.getOffhandItem();
        } else if (!Equipment.canFire(self, held)) {
            int slot = Equipment.rangedSlot(self);
            if (slot < 0) {
                actionDone = true;
                return;
            }
            if (self.isUsingItem()) {
                self.stopUsingItem();
            }
            Equipment.select(self, slot);
            held = self.getMainHandItem();
        }
        if (AttackLearning.useless(brain().knowledgeIfPresent(targetType), AttackLearning.rangedMethod(held))) {
            self.stopUsingItem();
            actionDone = true;
            return;
        }
        if(rangedBow.reposition(t,now())){lobDraw=0;return;}
        Entity friend = allyInLine(t);
        if (friend != null && Equipment.rangedKind(held) == Equipment.RangedKind.CROSSBOW) {
            // a crossbow bolt flies straight into the friend: take the bow, which can lob over him
            int bow = Equipment.bowSlot(self);
            if (bow < 0) {
                actionDone = true;
                motor.strafe(self.getRandom().nextBoolean() ? 1f : -1f); // step aside for a clear line instead
                return;
            }
            if (self.isUsingItem()) {
                self.stopUsingItem();
            }
            Equipment.select(self, bow);
            held = self.getMainHandItem();
            hand = InteractionHand.MAIN_HAND;
            bowSwitches++;
        }
        if (held.getItem() instanceof CrossbowItem && !CrossbowItem.isCharged(held) && !self.isUsingItem()) {
            readyAmmo(hand, t); // fireworks or arrows into the crossbow
        }
        if (friend != null && Equipment.rangedKind(held) == Equipment.RangedKind.THROWN) {
            actionDone = true; // no throwing past a friend's head
            return;
        }
        if (actionTicks == 0 || !self.isUsingItem() || friend != null && lobDraw == 0) {
            int was = lobDraw;
            lobDraw = friend != null && Equipment.rangedKind(held) == Equipment.RangedKind.BOW ? lobDrawTicks(t) : 0;
            if (was == 0 && lobDraw > 0 && self.isUsingItem()) {
                self.stopUsingItem(); // drawn for a straight shot, then a friend is seen in the line: start over up the arc
            }
        }
        shootDebug = "friend=" + (friend != null) + " kind=" + Equipment.rangedKind(held) + " lob=" + lobDraw + " pitch=" + (int) self.getXRot()
                + "/" + (int) lobPitch + " using=" + self.isUsingItem() + " t=" + actionTicks;
        if (lobDraw > 0) {
            aimLob(t, self.isUsingItem() ? Math.max(lobDraw, self.getTicksUsingItem()) : lobDraw);
        } else if(Equipment.rangedKind(held)==Equipment.RangedKind.BOW) {
            var aim=rangedBow.aim(t,20,false,now());
            if(aim==null){self.stopUsingItem();actionDone=true;return;}
            motor.lookAngles(aim.yaw(),aim.pitch());
        } else if(Equipment.rangedKind(held)==Equipment.RangedKind.CROSSBOW&&!CrossbowItem.containsChargedProjectile(held,Items.FIREWORK_ROCKET)) {
            var aim=rangedBow.boltAim(t);if(aim==null){actionDone=true;return;}motor.lookAngles(aim.yaw(),aim.pitch());
        } else {
            aimProjectile(t, Equipment.projectileSpeed(held));
        }
        boolean canSee = perception.canSee(t);
        switch (Equipment.rangedKind(held)) {
            case CROSSBOW -> {
                if (held.getItem() instanceof CrossbowItem && CrossbowItem.isCharged(held)) {
                    if (actionTicks >= 2 && canSee) {
                        boolean rocket = CrossbowItem.containsChargedProjectile(held, Items.FIREWORK_ROCKET);
                        boolean multi=net.minecraft.world.item.enchantment.EnchantmentHelper.getItemEnchantmentLevel(net.minecraft.world.item.enchantment.Enchantments.MULTISHOT,held)>0;
                        if(!rangedBow.safeBolt(t,multi,rocket)){heldShots++;if(rangedBow.friendBlocked)rangedBow.reposition(t,now(),true);actionDone=true;return;}
                        if (motor.useHeldItem(hand)) { // loaded: right-click fires
                            rocketShots += rocket ? 1 : 0;
                            offhandShots += hand == InteractionHand.OFF_HAND ? 1 : 0;
                        }
                        actionDone = true;
                    }
                    return;
                }
                if (!self.isUsingItem()) {
                    if (actionTicks < 3) {
                        motor.useHeldItem(hand); // start winding
                    } else {
                        actionDone = true;
                    }
                    return;
                }
                int charge = held.getItem() instanceof CrossbowItem ? CrossbowItem.getChargeDuration(held) : 25;
                if (self.getTicksUsingItem() >= charge + 1) {
                    self.releaseUsingItem(); // loaded; fired on a following tick
                }
            }
            case THROWN -> {
                if (!self.isUsingItem()) {
                    if (actionTicks < 3) {
                        motor.useHeldItem(hand);
                    } else {
                        actionDone = true;
                    }
                    return;
                }
                if (self.getTicksUsingItem() >= 12 && canSee) {
                    self.releaseUsingItem();
                    actionDone = true;
                }
            }
            default -> {
                if (!self.isUsingItem()) {
                    // a lob: start drawing only once the bow points up the arc (a short draw leaves no time to turn)
                    boolean ready = lobDraw == 0 || Math.abs(self.getXRot() - lobPitch) < .4;
                    if (actionTicks < (lobDraw > 0 ? 12 : 3)) {
                        if (ready) {
                            motor.useHeldItem(hand);
                        }
                    } else {
                        actionDone = true;
                    }
                    return;
                }
                if (lobDraw > 0) {
                    int drawn = self.getTicksUsingItem();
                    if (drawn >= lobDraw) {
                        if (arrowClearsFriends(drawn,t)) {
                            rangedBow.releasing(t,now());
                            self.releaseUsingItem(); // physics-validated release
                            arcShots++;
                            actionDone = true;
                        } else if(rangedBow.friendBlocked&&rangedBow.reposition(t,now(),true)){return;
                        } else if (drawn > lobDraw + 30) {
                            self.stopUsingItem(); // the aim never came right: lower the bow
                            actionDone = true;
                        } else {
                            heldShots++; // not pointing up the arc yet (looked away?): hold the arrow
                        }
                    }
                } else if (friend != null) {
                    self.stopUsingItem(); // no arc to be had: never loose straight through a friend
                    actionDone = true;
                } else if (gap < 1.5 || (self.getTicksUsingItem() >= 20 && canSee)) {
                    if (arrowClearsFriends(self.getTicksUsingItem(),t)) {
                        offhandShots += self.getUsedItemHand() == InteractionHand.OFF_HAND ? 1 : 0;
                        arrowsLoosed++;
                        if (vantageFromY > -1e9 && self.getY() > vantageFromY + 0.5 && vantageDebug.length() < 400) {
                            vantageDebug += " shot@" + String.format(java.util.Locale.ROOT, "%.1f/%d", self.getY() - vantageFromY, (int) self.getXRot());
                        }
                        rangedBow.releasing(t,now());
                        self.releaseUsingItem();
                    } else if(rangedBow.friendBlocked&&rangedBow.reposition(t,now(),true)){return;
                    } else if(self.getTicksUsingItem()<50){heldShots++;return;}else {
                        self.stopUsingItem();
                    }
                    actionDone = true;
                }
            }
        }
    }

    /** Times the clone climbed up somewhere to get a shot at an enemy hidden behind something (tests). */
    public int vantageClimbs;
    public int arrowsLoosed;
    @Nullable
    private Vec3 vantage;
    private double vantageFromY = -1e10;
    private int vantageTicks;
    private int vantagePillars;
    @Nullable
    private BlockPos vantageBase;
    public String vantageDebug = "";

    /** From {@code eye}, would an arrow fly clear to {@code at}? */
    private boolean clearShot(Vec3 eye, Vec3 at) {
        return self.level().clip(new ClipContext(eye, at, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, self)).getType() == HitResult.Type.MISS;
    }

    /** A higher spot close by (a step, a ledge) from which where the enemy was last seen is in plain view. */
    @Nullable
    private Vec3 findVantage(Vec3 at) {
        ServerLevel level = self.serverLevel();
        BlockPos feet = self.blockPosition();
        List<BlockPos> spots = new ArrayList<>();
        for (BlockPos p : BlockPos.betweenClosed(feet.offset(-5, 1, -5), feet.offset(5, 3, 5))) {
            BlockPos below = p.below();
            if (level.getBlockState(below).getCollisionShape(level, below).isEmpty() || !level.getBlockState(p).getCollisionShape(level, p).isEmpty()
                    || !level.getBlockState(p.above()).getCollisionShape(level, p.above()).isEmpty()
                    || level.getBlockState(below).getBlock() instanceof net.minecraft.world.level.block.FenceBlock) {
                continue;
            }
            Vec3 eye = new Vec3(p.getX() + 0.5, p.getY() + self.getEyeHeight(), p.getZ() + 0.5);
            if (clearShot(eye, at) && clearShot(eye.add(0, -0.1, 0), at.add(0, -0.4, 0))) {
                spots.add(p.immutable()); // (with room to spare: the arrow leaves a little below the eye)
            }
        }
        spots.sort(java.util.Comparator.comparingDouble(p -> p.distSqr(feet)));
        for (int i = 0; i < Math.min(3, spots.size()); i++) {
            Vec3 v = Vec3.atBottomCenterOf(spots.get(i));
            net.minecraft.world.level.pathfinder.Path path = motor.pathTo(v);
            if (path != null && path.canReach()) {
                return v;
            }
        }
        return null;
    }

    /**
     * The enemy we mean to shoot has slipped out of sight behind something: rather than stand there with the bow drawn,
     * climb up a step or a ledge nearby that looks over the cover - or put a block or two under our feet - and look again.
     * Returns true while busy getting up there.
     */
    private boolean seekVantage(Entity t) {
        boolean ranged = Equipment.rangedKind(self.getMainHandItem()) != Equipment.RangedKind.NONE || Equipment.offhandRanged(self)
                || Equipment.rangedSlot(self) >= 0;
        if (!ranged) {
            return false;
        }
        Vec3 mid = t.getBoundingBox().getCenter(); // where the arrow is aimed
        Vec3 from = self.getEyePosition().add(0, -0.1, 0);
        boolean shotClear = clearShot(from, mid) && clearShot(from, mid.add(0, -0.3, 0));
        boolean seeNow = perception.canSee(t) && shotClear;
        Perception.Seen seen = perception.get(t);
        Vec3 last = (seen == null ? t.position() : seen.pos).add(0, t.getBbHeight() * 0.5, 0);
        if (vantage != null) {
            boolean arrived = Motor.horizontalDistance(self.position(), vantage) < 0.3 && Math.abs(self.getY() - vantage.y) < 0.6 && self.onGround();
            if (!arrived) {
                if (self.isUsingItem()) {
                    self.stopUsingItem(); // bow down while climbing
                }
                actionTicks = Math.min(actionTicks, 10); // keep at it across decisions
                motor.lookAt(last);
                motor.navigate(vantage, 0.15, false);
                if (Motor.horizontalDistance(self.position(), vantage) < 0.8 && Math.abs(self.getY() - vantage.y) < 0.6) {
                    motor.sneak(true); // the last step onto a narrow ledge: carefully
                }
                if (motor.stuckCount() > 4 || ++vantageTicks > 200) {
                    vantage = null;
                    vantageTicks = 1000;
                }
                return true;
            }
            // up there: stay put, crouched (no slipping off a narrow ledge), and shoot from here
            motor.stop();
            motor.sneak(true);
            if (seeNow) {
                countVantage();
                vantageWait = 0;
                return false;
            }
            if (perception.canSee(t)) {
                // seen from here, but an arrow would catch the edge: somewhere higher still
                Vec3 higher = findVantage(last);
                vantageDebug += " edge" + (higher == null ? "" : "->" + BlockPos.containing(higher).toShortString());
                if (higher != null) {
                    vantage = higher;
                    return true;
                }
                return false;
            }
            if (++vantageWait > 60) {
                vantage = null; // it moved out of view from here: look for another way
                vantageWait = 0;
            }
            return false;
        }
        if (seeNow) {
            if (vantageBase != null) {
                countVantage(); // built up high enough
            }
            vantageBase = null;
            vantagePillars = 0;
            vantageTicks = 0;
            return false;
        }
        if (actionTicks < 4 && vantageBase == null) {
            return false; // a moment for it to show itself again
        }
        if (++vantageTicks > 160) {
            return false; // nothing better to be had
        }
        actionTicks = Math.min(actionTicks, 10); // keep at it across decisions
        if (vantageBase == null) {
            vantageFromY = self.getY();
            vantageCounted = false;
            vantage = findVantage(last);
            if (vantageDebug.length() < 400) {
                vantageDebug += " find=" + (vantage == null ? "none" : BlockPos.containing(vantage).toShortString());
            }
            if (vantage != null) {
                return true;
            }
            if (Config.get(Config.ALLOW_BLOCK_PLACING, true) && Equipment.pillarBlockSlot(self) >= 0 && self.onGround()) {
                vantageBase = motor.pillarBase(); // no ledge about: build one under our feet
            } else {
                vantageTicks = 1000;
                return false;
            }
        }
        if (self.isUsingItem()) {
            self.stopUsingItem();
        }
        // pillar: jump and set a block under our feet, up to two high
        if (vantagePillars >= 2) {
            return false;
        }
        motor.lookAngles(self.getYRot(), 90f);
        if (self.onGround() && self.getY() < vantageBase.getY() + 0.5) {
            motor.jump();
        } else if (self.getY() >= vantageBase.getY() + 1.0 && self.level().getBlockState(vantageBase).canBeReplaced()) {
            if (!Equipment.isPillarBlock(self.getMainHandItem())) {
                Equipment.select(self, Equipment.pillarBlockSlot(self));
            }
            if (motor.useOnTopFace(vantageBase.below())) {
                vantagePillars++;
                vantageBase = vantageBase.above();
            }
        }
        return true;
    }

    private int vantageWait;
    private boolean vantageCounted;

    /** It is in plain view (and in reach of an arrow) from up here: one climb that paid off. */
    private void countVantage() {
        if (!vantageCounted && self.getY() > vantageFromY + 0.5) {
            vantageCounted = true;
            vantageClimbs++;
            vantageDebug += " seen from +" + String.format(java.util.Locale.ROOT, "%.1f", self.getY() - vantageFromY);
        }
    }

    /** The fight is over / a new target: no more climbing for the old one. */
    private void dropVantage() {
        vantage = null;
        vantageBase = null;
        vantagePillars = 0;
        vantageTicks = 0;
        vantageWait = 0;
    }

    /** Shots fired with a firework loaded in the crossbow / with the weapon held in the off hand (tests). */
    public int rocketShots;
    public int offhandShots;

    /**
     * Before winding the crossbow: a firework rocket (with stars) is loaded from the other hand - when there are no
     * arrows, or a bunch of enemies stands together and no friend is near them. Otherwise arrows.
     */
    private void readyAmmo(InteractionHand hand, Entity t) {
        boolean arrows = false;
        for (ItemStack st : self.getInventory().items) {
            arrows |= st.getItem() instanceof net.minecraft.world.item.ArrowItem;
        }
        boolean friendNear = !self.level().getEntitiesOfClass(LivingEntity.class, t.getBoundingBox().inflate(5), e -> e != self && e != t && e.isAlive()
                && (e instanceof Player p && !p.isSpectator() && !Senses.rivals(p, self)
                || e instanceof net.minecraft.world.entity.TamableAnimal ta && ta.isTame())).isEmpty();
        boolean rockets = Equipment.hasWarRockets(self) && !friendNear && t.distanceTo(self) > 5 && (!arrows || enemiesAround(t, 3.5) >= 2);
        if (hand == InteractionHand.MAIN_HAND) {
            boolean offRocket = self.getOffhandItem().getItem() instanceof FireworkRocketItem;
            if (rockets && !Equipment.isWarRocket(self.getOffhandItem())) {
                Equipment.toOffhand(self, Equipment.warRocketSlot(self)); // the crossbow takes what is in the other hand first
            } else if (!rockets && offRocket && arrows) {
                Equipment.stowOffhand(self);
            }
        } else if (rockets && !Equipment.isWarRocket(self.getMainHandItem())) {
            Equipment.select(self, Equipment.warRocketSlot(self)); // crossbow in the off hand: the rocket in the main hand
        } else if (!rockets && self.getMainHandItem().getItem() instanceof FireworkRocketItem) {
            Equipment.select(self, Equipment.bestWeaponSlot(self));
        }
    }

    // ---------------------------------------------------------------- items used the way experience says works

    private int useMode = -1;
    private String useItem = "";
    private boolean useStarted;
    private double useDealtBefore;

    /** Use an item on the enemy: swing it / right click it / hold and let go - untried ways first, then the best one. */
    private void useLearned(Entity t) {
        if (!(t instanceof LivingEntity lt)) {
            actionDone = true;
            return;
        }
        if (actionTicks == 0 || useMode < 0) {
            EnemyKnowledge k = brain().knowledgeIfPresent(targetType);
            int slot = Equipment.usableSlot(self, st -> !AttackLearning.useless(k, AttackLearning.rangedMethod(st)));
            if (slot < 0) {
                actionDone = true;
                return;
            }
            if (self.isUsingItem()) {
                self.stopUsingItem();
            }
            Equipment.select(self, slot);
            useItem = AttackLearning.itemId(self.getMainHandItem());
            useMode = brain().chooseItemUse(useItem, self.getRandom());
            if(useMode!=AttackLearning.SWING&&brain().itemUseTries(useItem,useMode)==0&&!SafeItemTrials.canTryWeapon(self,self.getMainHandItem(),lt,perception)){
                useMode=-1;actionDone=true;return;
            }
            useStarted = false;
            useDealtBefore = attacks.dealtTo(lt);
        }
        // Learning can finish while an action is still running, or another linked clone
        // can publish the same evidence. Recheck before consuming another projectile.
        if (AttackLearning.useless(brain().knowledgeIfPresent(targetType), AttackLearning.rangedMethod(self.getMainHandItem()))) {
            self.stopUsingItem();
            useMode = -1;
            actionDone = true;
            return;
        }
        if (!AttackLearning.itemId(self.getMainHandItem()).equals(useItem)) {
            useMode = -1;
            actionDone = true; // used up or put away
            return;
        }
        if (useMode == AttackLearning.SWING) {
            motor.lookAt(t);
            if (!motor.withinReach(t)) {
                motor.moveToward(t.position());
            }
            if (motor.canHit(t) && self.getAttackStrengthScale(0.5f) >= 0.9f) {
                motor.attack(t);
                finishUse(lt, 2);
            } else if (actionTicks > 40) {
                useMode = -1;
                actionDone = true;
            }
            return;
        }
        if (Senses.gap(self, t) < 2.5) {
            motor.lookAt(t);
        } else {
            double speed = Equipment.projectileSpeed(self.getMainHandItem());
            aimProjectile(t, speed > 0.1 ? speed : 1.5);
        }
        if (!useStarted) {
            if (actionTicks >= 2) {
                motor.useHeldItem(InteractionHand.MAIN_HAND);
                useStarted = true;
                if (!self.isUsingItem()) {
                    self.swing(InteractionHand.MAIN_HAND);
                    finishUse(lt, 40); // an instant use: a throw, a zap...
                }
            }
            return;
        }
        if (!self.isUsingItem()) {
            finishUse(lt, 40);
            return;
        }
        if (useMode >= AttackLearning.HOLD_SHORT && actionTicks % 5 == 0 && Senses.gap(self, t) <= 6.5) {
            motor.lookAt(t);
            motor.attack(t); // the left button while the right one is held (a grab and then the strangle, a charged strike): what such an item asks for
        }
        if (self.getTicksUsingItem() >= AttackLearning.HOLD_TICKS[useMode]) {
            self.releaseUsingItem();
            finishUse(lt, 40);
        }
    }

    private void finishUse(LivingEntity t, int wait) {
        attacks.trial(useItem, useMode, t, useDealtBefore, now() + wait);
        useMode = -1;
        actionDone = true;
    }

    /** Attacks found to do nothing to this kind of enemy are not chosen any more. */
    private int uselessActions() {
        EnemyKnowledge k = brain().knowledgeIfPresent(targetType);
        if (k == null) {
            return 0;
        }
        int m = 0;
        if (AttackLearning.useless(k, "melee")) {
            m |= CombatAction.ATTACK.bit() | CombatAction.CRIT_ATTACK.bit() | CombatAction.SPRINT_ATTACK.bit();
        }
        int r = Equipment.rangedSlot(self);
        ItemStack rangedItem = Equipment.offhandRanged(self) ? self.getOffhandItem() : r >= 0 ? self.getInventory().getItem(r) : ItemStack.EMPTY;
        if (!rangedItem.isEmpty() && AttackLearning.useless(k, AttackLearning.rangedMethod(rangedItem))) {
            m |= CombatAction.SHOOT.bit();
        }
        if (Equipment.usableSlot(self, st -> !AttackLearning.useless(k, AttackLearning.rangedMethod(st))) < 0) {
            m |= CombatAction.USE_ITEM.bit();
        }
        return m;
    }

    /** A swing of ours connected (AttackEntityEvent): judged a few ticks later (did it take any health?). */
    public void onMeleeHit(Entity target) {
        if (target instanceof LivingEntity lt) {
            attacks.attempt(lt, "melee", now());
            if (action != CombatAction.USE_ITEM && !self.getMainHandItem().isEmpty()) {
                attacks.trial(AttackLearning.itemId(self.getMainHandItem()), AttackLearning.SWING, lt, attacks.dealtTo(lt), now() + 2);
            }
        }
    }

    /** One of our projectiles struck something. */
    public void onProjectileHit(LivingEntity target, Entity projectile) {
        attacks.attempt(target, AttackLearning.projectileMethod(projectile), now());
    }

    public AttackLearning attacks() {
        return attacks;
    }

    /** Arrows lobbed over a friend / bows taken instead of a crossbow because of one (diagnostics, tests). */
    public int arcShots;
    public int heldShots;
    public String critDebug = "";
    public int bowSwitches;
    public String shootDebug = "";
    private int lobDraw;

    /** A player / clone of ours standing in the straight line of fire. */
    private Entity allyInLine(Entity t) {return rangedBow.friendInLine(t,rangedBow.origin());}

    private boolean arrowClearsFriends(int drawn,Entity enemy){return rangedBow.safe(enemy,drawn);}
    private int lobDrawTicks(Entity t){return rangedBow.lobDraw(t,now());}
    private void aimLob(Entity t,int draw){
        var aim=rangedBow.aim(t,draw,true,now());
        if(aim==null){self.stopUsingItem();lobDraw=0;return;}
        lobPitch=aim.pitch();motor.lookAngles(aim.yaw(),lobPitch);
    }

    private float lobPitch;

    private void aimProjectile(Entity t, double speed) {
        Vec3 eye = self.getEyePosition();
        Vec3 aim = t.getBoundingBox().getCenter();
        double dx = aim.x - eye.x;
        double dz = aim.z - eye.z;
        double horiz = Math.sqrt(dx * dx + dz * dz);
        double flight = horiz / speed;
        aim = aim.add(t.getDeltaMovement().multiply(flight, 0, flight));
        dx = aim.x - eye.x;
        dz = aim.z - eye.z;
        horiz = Math.sqrt(dx * dx + dz * dz) * 1.05;
        double dy = aim.y - eye.y;
        double v = speed;
        double g = 0.05;
        double v2 = v * v;
        double root = v2 * v2 - g * (g * horiz * horiz + 2 * dy * v2);
        double angle = root < 0 ? Math.PI / 4 : Math.atan((v2 - Math.sqrt(root)) / (g * Math.max(0.1, horiz)));
        float yaw = (float) Math.toDegrees(Mth.atan2(dz, dx)) - 90.0F;
        motor.lookAngles(yaw, (float) -Math.toDegrees(angle));
    }

    private void failPillar(){actionDone=true;stepReward-=1.5f;perch.blockedHere(now(),"combat pillar blocked");motor.cancelJump();}

    private void pillar() {
        if(!pillarPlaced&&(perch.blocked(now())||!Config.get(Config.ALLOW_BLOCK_PLACING,true)
                ||!PillarSpace.clear(self,Math.max(0,pillarBase.getY()+1.25-self.getY())))) {failPillar();return;}
        motor.stop();
        motor.lookAngles(self.getYRot(), 90f);
        if (!pillarPlaced) {
            if (actionTicks <= 1 && self.onGround()) {
                motor.jump();
            }
            if (self.getY() >= pillarBase.getY() + 1.0 && self.level().getBlockState(pillarBase).canBeReplaced()) {
                if (!Equipment.isPillarBlock(self.getMainHandItem())) {
                    Equipment.select(self, Equipment.pillarBlockSlot(self));
                }
                pillarPlaced = motor.useOnTopFace(pillarBase.below())&&!self.level().getBlockState(pillarBase).getCollisionShape(self.level(),pillarBase).isEmpty();
                if (!pillarPlaced) {failPillar();}
            } else if (actionTicks > 10) {
                failPillar();
            }
        } else if (self.onGround()) {
            actionDone = true;
        }
    }

    // ------------------------------------------------------------------ other options

    /** Times a flight was bent towards the base (tests). */
    public int fledHome;

    private long plugCooldown;
    private long plugSince;
    /** Corridors shut behind the clone while it fled with no friend about (tests, soak). */
    public int corridorPlugs;

    /**
     * Running from an enemy with no friend near, in a passage one block wide and two high: a block (two) across it between us and the enemy,
     * so it cannot follow. Walls it cannot break; zombies that break doors are no worse off than before.
     * ponytail: straight corridors only, nothing against enemies that dig or fly; the block stays (it is dug out when the way is wanted).
     */
    private boolean plugCorridor(Perception.Seen threat, long now) {
        if (now < plugCooldown || !Config.get(Config.ALLOW_BLOCK_PLACING, true) || Equipment.pillarBlockSlot(self) < 0
                || Senses.nearestAlly(perception, self, self, now, 16) != null) {
            return false;
        }
        double dist = Senses.gap(self, threat.entity);
        if (dist < 1.8 || dist > 9) {
            return false;
        }
        Vec3 d = threat.entity.position().subtract(self.position());
        Direction dir = Direction.getNearest(d.x, 0, d.z);
        BlockPos lower = self.blockPosition().relative(dir);
        BlockPos upper = lower.above();
        ServerLevel level = self.serverLevel();
        Direction side = dir.getClockWise();
        for (BlockPos c : new BlockPos[]{lower, upper}) {
            boolean walls = !level.getBlockState(c.relative(side)).getCollisionShape(level, c.relative(side)).isEmpty()
                    && !level.getBlockState(c.relative(side.getOpposite())).getCollisionShape(level, c.relative(side.getOpposite())).isEmpty();
            if (!walls) {
                return false; // not a one-wide passage
            }
        }
        if (now - plugSince > 40) {
            plugSince = now; // a new try: at most two seconds of it
        } else if (now - plugSince > 30) {
            plugCooldown = now + 200;
            return false;
        }
        Equipment.select(self, Equipment.pillarBlockSlot(self));
        motor.stop();
        motor.lookAt(Vec3.atCenterOf(lower));
        if (level.getBlockState(lower).canBeReplaced() ? motor.placeBlockAt(lower) : false) {
            Motor.PLUGS.put(lower.immutable(), now);
            return true;
        }
        if (!level.getBlockState(lower).canBeReplaced() && level.getBlockState(upper).canBeReplaced() && motor.placeBlockAt(upper)) {
            Motor.PLUGS.put(upper.immutable(), now);
            corridorPlugs++;
            plugCooldown = now + 200;
            return true;
        }
        if (!level.getBlockState(lower).canBeReplaced() && !level.getBlockState(upper).canBeReplaced()) {
            plugCooldown = now + 200; // shut
            return false;
        }
        return true;
    }

    /** Endpoint and complete path must be safe; the ordinary motor still checks every movement. */
    private boolean retreatGoalSafe(Vec3 spot,List<Perception.Seen> threats) {
        if (spot == null || spot.distanceToSqr(self.position()) < 4 || !retreatEndpointSafe(spot, threats)) return false;
        var path = motor.pathTo(spot);
        if (path == null) return false;
        // A reachable endpoint is not a safe escape if the path runs back through a pursuer.
        // Allow movement away when already close; reject nodes that approach into melee reach.
        Vec3 start = self.position();
        for (var threat : threats) {
            if (!threat.alive()) continue;
            Vec3 enemy = threat.entity.position();
            double initial = Motor.horizontalDistance(start, enemy);
            double danger = Math.min(2.5 + threat.entity.getBbWidth() * 0.5, initial - 0.35);
            if (danger <= 0) continue;
            double dangerSq = danger * danger;
            for (int i = 0; i < path.getNodeCount(); i++) {
                var node = path.getNode(i);
                if (Math.abs(node.y - enemy.y) > 2.5) continue;
                double dx = node.x + 0.5 - enemy.x;
                double dz = node.z + 0.5 - enemy.z;
                if (dx * dx + dz * dz < dangerSq) return false;
            }
        }
        return true;
    }
    private boolean retreatEndpointSafe(Vec3 spot,List<Perception.Seen> threats) {
        if(spot==null)return false;
        BlockPos p=BlockPos.containing(spot);ServerLevel level=self.serverLevel();
        if(!level.hasChunkAt(p)||!level.getFluidState(p).isEmpty()||!level.getFluidState(p.below()).isEmpty()
                ||!level.getBlockState(p).getCollisionShape(level,p).isEmpty()||!level.getBlockState(p.above()).getCollisionShape(level,p.above()).isEmpty()
                ||level.getBlockState(p.below()).getCollisionShape(level,p.below()).isEmpty()||hazardBlock(level.getBlockState(p))||hazardBlock(level.getBlockState(p.below())))return false;
        for(var t:threats)if(t.pos.distanceTo(spot)<Math.min(6,t.pos.distanceTo(self.position())-0.5))return false;
        return true;
    }

    /** Bounded alternatives: a wall in the first direction is not proof of being trapped. */
    private Vec3 alternateRetreat(List<Perception.Seen> threats) {
        for(int i=0;i<8;i++) {
            double angle=i*Math.PI/4;
            Vec3 direction=new Vec3(Math.cos(angle),0,Math.sin(angle));
            boolean towardThreat=false;
            for(var threat:threats)if(Senses.gap(self,threat.entity)<6 && direction.dot(threat.entity.position().subtract(self.position()).multiply(1,0,1).normalize())>.25){towardThreat=true;break;}
            if(towardThreat)continue;
            Vec3 spot=self.position().add(direction.scale(6));
            if(retreatGoalSafe(spot,threats))return spot;
        }
        return null;
    }
    private void standAndFight(long now,Entity enemy) {
        corneredFights++;forceFightUntil=now+200;corneredRecheck=now+20;
        corneredTerrain.remember(self.level(),self.blockPosition(),self.blockPosition(),now,200);
        survival.cancel();motor.stop();motor.cancelJump();motor.lookAt(enemy);
        fleeStuck=0;corneredStand.reset();
    }
    private void recheckCorneredExit(long now) {
        if(now>=forceFightUntil||now<corneredRecheck)return;
        corneredRecheck=now+20;
        var threats=Senses.threats(perception,self,now,24);
        if(threats.isEmpty()){forceFightUntil=now;return;}
        if(!corneredTerrain.blocked(self.level(),self.blockPosition(),self.blockPosition(),now)) {
            if(alternateRetreat(threats)!=null){forceFightUntil=now;return;}
            corneredTerrain.remember(self.level(),self.blockPosition(),self.blockPosition(),now,Math.max(1,forceFightUntil-now));
        }
    }

    /** Defensive spacing when the normal flee strategy is disabled. Never pursue a target with zero melee damage. */
    private void weaknessSpacing(long now) {
        List<Perception.Seen> threats = Senses.threats(perception, self, now, 24);
        Perception.Seen nearest = null;
        double gap = Double.POSITIVE_INFINITY;
        for (Perception.Seen threat : threats) {
            double distance = Senses.gap(self, threat.entity);
            if (distance < gap) { nearest = threat; gap = distance; }
        }
        if (nearest == null || gap >= 10.0) {
            weaknessGoal = null;
            motor.stop();
            if (nearest != null) motor.lookAt(nearest.entity);
            return;
        }
        if (now >= weaknessRecheck || (weaknessGoal != null && !retreatEndpointSafe(weaknessGoal, threats))) {
            weaknessGoal = alternateRetreat(threats);
            weaknessRecheck = now + 10;
        }
        if (weaknessGoal != null) motor.navigate(weaknessGoal, 1.5, true);
        else { motor.stop(); motor.lookAt(nearest.entity); }
    }

    /** Blows struck while running away (tests, soak). */
    public int fleeBlows;

    /** On the run with one of them at our heels and the sword ready: a blow that throws it back, and on. (Run down in a closed place it was hit from behind till it died, the sword unused.) */
    private void strikesBack(long now) {
        if (self.isUsingItem() || self.getAttackStrengthScale(0.5f) < 0.9f || Senses.weaknessDisarmed(self)) {
            return;
        }
        Entity near = null;
        for (Perception.Seen s : Senses.threats(perception, self, now, 5)) {
            if (Senses.gap(self, s.entity) < 1.8 && motor.withinReach(s.entity) && !ground.area(s.entity)
                    && (near == null || self.distanceToSqr(s.entity) < self.distanceToSqr(near))) {
                near = s.entity;
            }
        }
        if (near != null && motor.swordReady()) {
            motor.lookAt(near);
            if (motor.canHit(near)) {
                motor.attack(near);
                fleeBlows++;
            }
        }
    }

    private boolean runFlee(long now) {
        boolean disarmed = Senses.weaknessDisarmed(self);
        if (endgame.holdsGround()) {
            return true; // (behind walls of its own instead)
        }
        if (weaknessRetreat && !disarmed) {
            // Reassess the situation as soon as the debuff ends or a weapon becomes available.
            motor.stop();
            return true;
        }
        List<Perception.Seen> threats = Senses.threats(perception, self, now, 24);
        if (threats.isEmpty()) {
            corneredStand.reset();
            if (++calmTicks > 40) {
                return true;
            }
        } else {
            calmTicks = 0;
        }
        if (!threats.isEmpty() && portals.escape()) {
            survival.cancel();
            return false; // a portal close by: through it, away from all of them
        }
        Entity bridgePursuer=null;
        for(var threat:threats)if(bridgePursuer==null||threat.entity.distanceToSqr(self)<bridgePursuer.distanceToSqr(self))bridgePursuer=threat.entity;
        if(bridgeRetreat.tick(bridgePursuer,now)){
            survival.cancel();goalTimer=0;corneredStand.reset();
            return false;
        }
        Vec3 currentRetreat=survival.currentGoal(now);
        if(currentRetreat!=null) {
            if(motor.stuckCount()>0||!retreatEndpointSafe(currentRetreat,threats)){survival.blocked();goalTimer=0;}
            else {goal=currentRetreat;goalTimer=20;reachableRetreat=true;}
        }
        if (goal == null || --goalTimer <= 0) {
            Vec3 away = Vec3.ZERO;
            for (Perception.Seen s : threats) {
                Vec3 d = self.position().subtract(s.pos);
                double len = Math.max(1.0, d.length());
                away = away.add(d.normalize().scale(1.0 / len));
            }
            Perception.Seen ally = Senses.nearestAlly(perception, self, self, now, 64);
            if (away.lengthSqr() < 1e-6) {
                away = self.getLookAngle().scale(-1);
            }
            away = new Vec3(away.x, 0, away.z).normalize();
            if (fleeTurn != 0) {
                away = new Vec3(-away.z * fleeTurn, 0, away.x * fleeTurn); // that way was a wall: try sideways
            }
            if (ally != null && ally.pos.distanceTo(self.position()) > 6) {
                Vec3 toAlly = ally.pos.subtract(self.position());
                away = away.add(new Vec3(toAlly.x, 0, toAlly.z).normalize().scale(0.7)).normalize();
            }
            // badly hurt: run for home if there is a base within 48 blocks (the doors, the chests, the friends)
            com.rlclones.clone.Bases.Base refuge = self.getHealth() < self.getMaxHealth() * 0.5f
                    ? com.rlclones.clone.Bases.get(self.getServer()).nearest(self.level().dimension(), self.position(), 48) : null;
            if (refuge != null && Motor.horizontalDistance(self.position(), Vec3.atCenterOf(refuge.center)) > 6) {
                Vec3 toBase = Vec3.atCenterOf(refuge.center).subtract(self.position());
                away = away.add(new Vec3(toBase.x, 0, toBase.z).normalize().scale(0.9)).normalize();
                fledHome++;
            }
            // (no hiding from a creeper: it comes round the corner on its own legs and goes off beside the cover; only distance helps)
            boolean creeperAbout = threats.stream().anyMatch(t -> t.entity instanceof Creeper && Senses.gap(self, t.entity) < 12);
            Vec3 cover = threats.isEmpty() || creeperAbout ? null : findCover(threats, away);
            if (cover != null) {
                if (coverGoal == null || cover.distanceTo(coverGoal) > 0.5) {
                    coverReached = false;
                }
                goal = cover; // out of their sight behind something solid
                coverGoal = cover;
                goalTimer = 40;
            } else {
                goal = self.position().add(away.scale(14));
                coverGoal = null;
                goalTimer = 20;
            }
            if(!threats.isEmpty()) {
                Vec3 direct=self.position().add(away.scale(10));
                Vec3 friend=ally==null?null:ally.pos;
                Vec3 high=null;
                for(int rise=1;rise<=2&&high==null;rise++) {
                    Vec3 spot=self.position().add(away.scale(5)).add(0,rise,0);
                    if(retreatGoalSafe(spot,threats))high=spot;
                }
                Vec3[] candidates={direct,cover,friend,high};
                for(int i=0;i<candidates.length;i++)if(!retreatGoalSafe(candidates[i],threats))candidates[i]=null;
                int context=(self.getHealth()<self.getMaxHealth()*.6f?1:0)|(threats.size()>=3?2:0)
                        |(threats.stream().anyMatch(t->{var k=brain().knowledgeIfPresent(t.typeId);return k!=null&&k.isRanged();})?4:0);
                Vec3 learned=survival.choose(candidates,context,now);
                if(learned==null)learned=alternateRetreat(threats);
                reachableRetreat=learned!=null;
                if(learned!=null){goal=learned;coverGoal=learned.equals(cover)?learned:null;goalTimer=20;}
            }
            boolean cornered = threats.stream().anyMatch(t -> Senses.gap(self, t.entity) < 4);
            if (cornered && self.getHealth() <= self.getMaxHealth() * 0.6f) {
                if(consumables.pearlAway(away)){survival.cancel();corneredStand.reset();return false;} // allow emergency transport to finish
            }
        }
        // (running away we look ahead, not back: what was right behind us a few seconds ago still is)
        boolean close = perception.remembered().stream().anyMatch(t -> now - t.lastSeen < 200 && t.alive() && Senses.isHostileTo(t.entity, self)
                && Senses.gap(self, t.entity) < 4);
        if (close && (fleeStuck > 0 || self.getHealth() < self.getMaxHealth() * 0.5f || self.getRandom().nextInt(40) == 0) && perch.canStart(now)) {
            survival.cancel();
            perch.start(); // two blocks up, out of reach
            return true;
        }
        Perception.Seen nearest = null;
        for (Perception.Seen t : perception.remembered()) {
            if (now - t.lastSeen < 200 && t.alive() && Senses.isHostileTo(t.entity, self)
                    && (nearest == null || t.entity.distanceTo(self) < nearest.entity.distanceTo(self))) {
                nearest = t;
            }
        }
        if (nearest != null && plugCorridor(nearest, now)) {
            survival.cancel();
            return false; // laying blocks across the passage between us and it
        }
        if (nearest != null && (now % 20) == 0) {
            double d = nearest.entity.distanceTo(self);
            if (close && lastFleeDist >= 0 && d < lastFleeDist - 0.3) {
                fleeStuck++; // the only way on leads back past it
            }
            lastFleeDist = d;
        }
        if (motor.stuckCount() == 0) {
            lastFleeStuck = 0;
        } else {
            motor.holdJumps(); // hopping at the wall again will not get us out
            if (motor.stuckCount() != lastFleeStuck) {
                lastFleeStuck = motor.stuckCount();
                fleeStuck++;
                fleeTurn = self.getRandom().nextBoolean() ? 1 : -1;
                goalTimer = 0; // try another way first
            }
        }
        double gap=nearest==null?Double.POSITIVE_INFINITY:Senses.gap(self,nearest.entity);
        if(nearest!=null && !threats.isEmpty() && !com.rlclones.clone.CloneManager.coward()
                && (corneredStand.observe(now,gap,reachableRetreat,gap<6||self.hurtTime>0) || fleeStuck>=2&&close&&!reachableRetreat)) {
            if (disarmed) {
                // Being cornered is no reason to resume a zero-damage attack.
                survival.cancel();
                weaknessSpacing(now);
                return false;
            }
            standAndFight(now,nearest.entity);return true;
        }
        if (coverGoal != null && goal == coverGoal) {
            if (Motor.horizontalDistance(self.position(), coverGoal) < 0.7 && Math.abs(self.getY() - coverGoal.y) < 1.2) {
                motor.stop();
                if (hiddenAt(threats, self.position())) {
                    if (!coverReached) {
                        coverReached = true;
                        coverTaken++;
                    }
                    goalTimer = Math.max(goalTimer, 10); // stay hidden
                } else {
                    goalTimer = 0; // they can see us here after all: somewhere else
                }
                return false;
            }
            if (motor.stuckCount() > 3) {
                badCover.add(BlockPos.containing(coverGoal));
                coverGoal = null;
                goalTimer = 0;
            }
            motor.navigate(goal, 0.4, true);
            return false;
        }
        motor.navigate(goal, 1.5, true);
        return false;
    }

    private long repairSince;
    private long lastRepairScan=Long.MIN_VALUE/2;
    private BlockPos liftingRepair;
    private long liftStarted;

    /**
     * Any clone near a recorded staircase looks now and then for treads that are missing (dug out by someone, fallen in) and puts them on its
     * repair list; the holes are filled with whatever block of no worth it carries. Public for the test.
     */
    public int scanTreads() {
        if (self.getServer() == null || Equipment.pillarBlockSlot(self) < 0) {
            return 0;
        }
        ServerLevel level = self.serverLevel();
        int added = 0;
        for (var s : com.rlclones.clone.Bases.get(self.getServer()).staircases) {
            if (!s.dimension.equals(level.dimension()) || s.flooded) {
                continue;
            }
            // Only inspect the nearby, already excavated section, including active stairs.
            int near = s.top.getY() - self.blockPosition().getY();
            for (int i = Math.max(0, near - 4); i <= Math.min(s.steps(), near + 4); i++) {
                for (int lane : new int[]{0, 1, -1, 2}) {
                    BlockPos tread = s.top.relative(s.dir, i).below(i + 1).relative(s.dir.getClockWise(), lane);
                    if (self.getEyePosition().distanceToSqr(Vec3.atCenterOf(tread)) > 36
                            || !level.isLoaded(tread) || motor.repairs.contains(tread) || motor.deferredWorkRepairs.contains(tread)) continue;
                    var st = level.getBlockState(tread);
                    BlockPos before = tread.relative(s.dir.getOpposite()).above();
                    BlockPos after = tread.relative(s.dir).below();
                    boolean beforeSolid = i == 0 || !level.getBlockState(before).getCollisionShape(level, before).isEmpty();
                    boolean afterSolid = i >= s.steps() || !level.getBlockState(after).getCollisionShape(level, after).isEmpty();
                    // Side lanes are only repaired where a walkable lane was opened, never through a wall.
                    boolean openLane = lane == 0 || level.getBlockState(tread.above()).getCollisionShape(level, tread.above()).isEmpty()
                            && level.getBlockState(tread.above(2)).getCollisionShape(level, tread.above(2)).isEmpty()
                            && (i > 0 && beforeSolid || i < s.steps() && afterSolid);
                    if ((st.isAir() || st.canBeReplaced()) && st.getFluidState().isEmpty() && (beforeSolid || afterSolid)
                            && openLane && motor.repairs.size() < 6 && now() >= hopelessRepairs.getOrDefault(tread, 0L)
                            && !com.rlclones.clone.Bases.get(self.getServer()).inTheWayOfAnother(s, tread)) {
                        motor.repairs.add(tread.immutable());
                        added++;
                    }
                }
            }
        }
        return added;
    }

    /** The holes this clone dug in a staircase's treads are filled with whatever block of no worth it has (cobblestone, dirt...). True while at it. */
    private final java.util.Map<BlockPos, Long> hopelessRepairs = new java.util.HashMap<>();

    public boolean repairTreads(long now) {
        if (motor.repairs.isEmpty() && ((now + self.getId()) % 100 == 0 || motor.stuckCount()>0 && now-lastRepairScan>=10)
                && option != Option.FIGHT && option != Option.FLEE && !escaping) {
            lastRepairScan=now;
            scanTreads(); // (anyone mends the stairs, not only whoever dug the hole)
        }
        BlockPos hole = motor.repairs.peek();
        if (hole == null) {
            repairSince = 0;
            liftingRepair=null;
            return false;
        }
        motor.cancelJump();
        if (repairSince == 0) {
            repairSince = now;
        }
        ServerLevel level = self.serverLevel();
        int slot = Equipment.pillarBlockSlot(self);
        if (!Config.get(Config.ALLOW_BLOCK_PLACING, true) || slot < 0 || now - repairSince > 200
                || !level.getFluidState(hole).isEmpty()
                || !level.getBlockState(hole).canBeReplaced() && !level.getBlockState(hole).isAir()) {
            BlockPos left = motor.repairs.poll(); // (no block to fill with, or it took too long, or it is already filled)
            if (now - repairSince > 200) {
                hopelessRepairs.values().removeIf(t -> t < now);
                hopelessRepairs.put(left, now + 2400); // not the same hole again at the next look
            }
            repairSince = 0;
            return !motor.repairs.isEmpty();
        }
        if (self.getEyePosition().distanceTo(Vec3.atCenterOf(hole)) > 4.0) {
            motor.navigate(Vec3.atCenterOf(hole.above()), 1.5, false);
            return true;
        }
        if (self.getBoundingBox().intersects(new AABB(hole))) {
            // Never try to place a block through ourselves: step onto a supported cell first.
            for (Direction d : Direction.Plane.HORIZONTAL) {
                for (int dy : new int[]{0, 1, -1}) {
                    BlockPos stand = self.blockPosition().relative(d).offset(0, dy, 0);
                    AABB box = self.getBoundingBox().move(Vec3.atBottomCenterOf(stand).subtract(self.position()));
                    if (box.intersects(new AABB(hole)) || !level.getFluidState(stand).isEmpty()
                            || !level.getBlockState(stand.below()).isFaceSturdy(level, stand.below(), Direction.UP)
                            || !level.noCollision(self, box) || dy>0 && !PillarSpace.clear(self,1.05)) continue;
                    motor.moveToward(Vec3.atBottomCenterOf(stand));
                    if (dy > 0) motor.jump();
                    return true;
                }
            }
            // A one-wide stair may offer no side cell. Clear only the known stair head space,
            // then lift once so the real block can be placed after our body vacates the hole.
            var bases=com.rlclones.clone.Bases.get(self.getServer());
            if(bases.isStairTread(level.dimension(),hole)) {
                int ceiling=(int)Math.ceil(hole.getY()+1+self.getBbHeight())-1;
                for(int y=hole.getY()+2;y<=ceiling;y++) {
                    BlockPos head=new BlockPos(hole.getX(),y,hole.getZ());var state=level.getBlockState(head);
                    if(state.getCollisionShape(level,head).isEmpty())continue;
                    if(!bases.isStairSpace(level.dimension(),head)||bases.isStairTread(level.dimension(),head)
                            ||!Config.get(Config.ALLOW_BLOCK_BREAKING,true)||state.hasBlockEntity()||state.getDestroySpeed(level,head)<0
                            ||state.getDestroySpeed(level,head)>=50||Motor.leftAlone(head,now)||!safeToDig(head)) {motor.stop();return true;}
                    boolean wet=false;for(Direction d:Direction.values())if(!level.getFluidState(head.relative(d)).isEmpty())wet=true;
                    if(wet){motor.stop();return true;}
                    motor.stop();Equipment.select(self,Equipment.bestToolSlot(self,state));motor.mine(head);return true;
                }
                if(!hole.equals(liftingRepair)&&self.onGround()&&PillarSpace.clear(self,1.05)) {
                    liftingRepair=hole.immutable();liftStarted=now;motor.stop();motor.jump();return true;
                }
                if(hole.equals(liftingRepair)&&now-liftStarted<=30){motor.stop();return true;}
            }
            motor.stop();return true; // bounded by the repair timeout; never resume jumping under a blocked tread.
        }
        if (!self.level().getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class, new net.minecraft.world.phys.AABB(hole), e -> e != self && e.isAlive() && !e.isSpectator()).isEmpty()) {
            motor.repairs.add(motor.repairs.poll()); // somebody stands in the cell (a crowd on the stairs): no block can be laid there, next hole; the whole queue times out after 200 ticks
            if (now - repairSince > 200) {
                motor.repairs.clear();
                repairSince = 0;
                return false;
            }
            motor.stop();return true;
        }
        Equipment.select(self, slot);
        motor.stop();
        motor.lookAt(Vec3.atCenterOf(hole));
        if (motor.placeBlockAt(hole)) {
            motor.repairs.poll();
            repairSince = 0;
        } else {
            // Adjacent stair treads touch diagonally. Rebuild one support beneath the
            // missing tread first when no face is available at its intended height.
            BlockPos support = hole.below();
            if (level.getBlockState(support).canBeReplaced() && level.getFluidState(support).isEmpty()
                    && !com.rlclones.clone.Bases.get(self.getServer()).isStairSpace(level.dimension(), support)) {
                motor.placeBlockAt(support);
            }
        }
        return true;
    }

    /**
     * A creeper close by has lit its fuse (or is swelling): whatever the clone was doing, it runs straight away from it at once, to 9 blocks,
     * turning sideways when a wall is in the way. The fuse is about a second and a half; the blast reaches about four blocks.
     */
    private boolean blastReflex(long now) {
        Creeper fuse = null;
        for (Creeper c : RareThings.of(self.serverLevel()).fuses()) {
            if (c.isAlive() && (c.getSwellDir() > 0 || c.isIgnited()) && c.getBoundingBox().intersects(self.getBoundingBox().inflate(9)) && Senses.isHostileTo(c, self) && (fuse == null || c.distanceTo(self) < fuse.distanceTo(self))) {
                fuse = c;
            }
        }
        if (blastShield && (fuse == null || fuse.distanceTo(self) >= 6)) {
            blastShield = false;
            self.stopUsingItem();
        }
        if (fuse == null || fuse.distanceTo(self) >= 9) {
            blastWay = null;
            return false;
        }
        if (fuse.distanceTo(self) < 6 && Equipment.hasShield(self)) { // nothing of the blast comes through it; a tunnel leaves nowhere to run
            motor.stop();
            motor.lookAt(fuse.getEyePosition());
            if (!self.isUsingItem() || !(self.getUseItem().getItem() instanceof net.minecraft.world.item.ShieldItem)) {
                self.stopUsingItem();
                motor.useHeldItem(InteractionHand.OFF_HAND);
            }
            blastShield = true;
            blastRuns++;
            return true;
        }
        Vec3 away = self.position().subtract(fuse.position());
        away = new Vec3(away.x, 0, away.z);
        away = away.lengthSqr() < 1e-6 ? self.getLookAngle().scale(-1) : away.normalize();
        if (blastWay == null || motor.stuckCount() > 2 || Motor.horizontalDistance(self.position(), blastWay) < 1.5) {
            blastWay = wayFromBlast(fuse.position(), away);
        }
        motor.navigate(blastWay, 1, true);
        blastRuns++;
        return true;
    }

    /** Where one is furthest from it by the time it goes off: straight away from it, or to a side if there is a slope or a corner that way (a second and a half is no time to find out). */
    private Vec3 wayFromBlast(Vec3 fuse, Vec3 away) {
        Vec3 best = self.position().add(away.scale(10));
        double far = 0;
        for (int turn : new int[]{0, 1, -1, 2, -2, 3, -3}) {
            var path = motor.pathTowards(self.position().add(away.yRot(turn * Mth.PI / 4).scale(9)));
            if (path == null || path.getNodeCount() == 0) {
                continue;
            }
            double d = Math.sqrt(path.getNode(Math.min(path.getNodeCount() - 1, 7)).asBlockPos().distToCenterSqr(fuse));
            if (d > far + 0.5) {
                far = d;
                best = Vec3.atBottomCenterOf(path.getNode(path.getNodeCount() - 1).asBlockPos());
            }
            if (d > 8) {
                break;
            }
        }
        return best;
    }

    @Nullable
    private Vec3 blastWay;
    private boolean blastShield;
    /** Ticks spent running from a lit fuse (diagnostics, tests). */
    public int blastRuns;

    /** Times the clone ran into cover (out of the threats' sight) while fleeing. */
    public int coverTaken;
    @Nullable
    private Vec3 coverGoal;
    private boolean coverReached;
    private final java.util.Set<BlockPos> badCover = new java.util.HashSet<>();

    private boolean hazardBlock(net.minecraft.world.level.block.state.BlockState st) {
        if (st.isAir()) {
            return false;
        }
        var b = st.getBlock();
        return b instanceof net.minecraft.world.level.block.MagmaBlock || b instanceof net.minecraft.world.level.block.CactusBlock
                || b instanceof net.minecraft.world.level.block.SweetBerryBushBlock || b instanceof net.minecraft.world.level.block.WebBlock
                || st.is(net.minecraft.tags.BlockTags.FIRE) || st.is(net.minecraft.tags.BlockTags.CAMPFIRES)
                || brain() != null && brain().isHarmful(net.minecraftforge.registries.ForgeRegistries.BLOCKS.getKey(b).toString());
    }

    /** None of the threats has a line of sight to someone standing at {@code at}. */
    private boolean hiddenAt(List<Perception.Seen> threats, Vec3 at) {
        for (Perception.Seen t : threats) {
            Vec3 eye = t.pos.add(0, t.entity.getEyeHeight(), 0);
            if (perception.clearLine(eye, at.add(0, 1.5, 0)) || perception.clearLine(eye, at.add(0, 0.4, 0))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Somewhere close (3 to 10 blocks) where none of the threats can see us - behind a wall, a tree, a hill - preferably
     * snug among solid blocks and away from them (never closer to them than we are now).
     */
    @Nullable
    private Vec3 findCover(List<Perception.Seen> threats, Vec3 away) {
        ServerLevel level = self.serverLevel();
        BlockPos me = self.blockPosition();
        double nearestNow = Double.MAX_VALUE;
        for (Perception.Seen t : threats) {
            nearestNow = Math.min(nearestNow, t.pos.distanceTo(self.position()));
        }
        List<Vec3> spots = new ArrayList<>();
        List<Double> scores = new ArrayList<>();
        for (int dx = -10; dx <= 10; dx++) {
            for (int dz = -10; dz <= 10; dz++) {
                double r = Math.sqrt(dx * dx + dz * dz);
                if (r < 2.5 || r > 10.5) {
                    continue;
                }
                for (int dy = 2; dy >= -2; dy--) {
                    BlockPos p = me.offset(dx, dy, dz);
                    if (badCover.contains(p) || !level.getFluidState(p).isEmpty() || !level.getBlockState(p).getCollisionShape(level, p).isEmpty()
                            || !level.getBlockState(p.above()).getCollisionShape(level, p.above()).isEmpty()
                            || level.getBlockState(p.below()).getCollisionShape(level, p.below()).isEmpty() || hazardBlock(level.getBlockState(p.below()))
                            || hazardBlock(level.getBlockState(p))) {
                        continue;
                    }
                    Vec3 spot = Vec3.atBottomCenterOf(p);
                    double nearest = Double.MAX_VALUE;
                    for (Perception.Seen t : threats) {
                        nearest = Math.min(nearest, t.pos.distanceTo(spot));
                    }
                    if (nearest < 4 || nearest < nearestNow - 0.5 || !hiddenAt(threats, spot)) {
                        break;
                    }
                    int solid = 0;
                    for (BlockPos q : BlockPos.betweenClosed(p.offset(-1, 0, -1), p.offset(1, 1, 1))) {
                        if (!level.getBlockState(q).getCollisionShape(level, q).isEmpty()) {
                            solid++;
                        }
                    }
                    Vec3 dir = spot.subtract(self.position());
                    spots.add(spot);
                    scores.add(solid + 2.0 * away.dot(new Vec3(dir.x, 0, dir.z).normalize()) - 0.3 * r + 0.2 * nearest);
                    break;
                }
            }
        }
        // the best few that can actually be walked to without passing them
        for (int tries = 0; tries < 4 && !spots.isEmpty(); tries++) {
            int bi = 0;
            for (int i = 1; i < spots.size(); i++) {
                if (scores.get(i) > scores.get(bi)) {
                    bi = i;
                }
            }
            Vec3 spot = spots.remove(bi);
            scores.remove(bi);
            net.minecraft.world.level.pathfinder.Path path = motor.pathTo(spot);
            if (path == null || path.getNodeCount() > 30) {
                badCover.add(BlockPos.containing(spot));
                continue;
            }
            boolean pastThem = false;
            for (int i = 0; i < path.getNodeCount() && !pastThem; i++) {
                Vec3 n = Vec3.atBottomCenterOf(path.getNodePos(i));
                for (Perception.Seen t : threats) {
                    pastThem |= n.distanceTo(t.pos) < 2.0;
                }
            }
            if (!pastThem) {
                return spot;
            }
        }
        return null;
    }

    private int fleeStuck;
    private int lastFleeStuck;
    private int fleeTurn;
    private double lastFleeDist = -1;

    public int cakeBites;
    private BlockPos cakeAt;
    private int cakeTicks;

    /** No ordinary food: a cake - put it down (or use one standing nearby) and eat slices off it. */
    private boolean eatCake() {
        ServerLevel level = self.serverLevel();
        if (!self.getFoodData().needsFood() || ++cakeTicks > 300) {
            return true;
        }
        if (cakeAt == null || !(level.getBlockState(cakeAt).getBlock() instanceof net.minecraft.world.level.block.CakeBlock)) {
            cakeAt = Senses.cakeNearby(self, 5);
        }
        if (cakeAt == null) {
            int slot = -1;
            for (int i = 0; i < self.getInventory().items.size(); i++) {
                if (self.getInventory().items.get(i).is(Items.CAKE)) {
                    slot = i;
                }
            }
            if (slot < 0) {
                return true;
            }
            BlockPos feet = self.blockPosition();
            for (net.minecraft.core.Direction d : net.minecraft.core.Direction.Plane.HORIZONTAL) {
                BlockPos spot = feet.relative(d);
                if (level.getBlockState(spot).canBeReplaced() && level.getBlockState(spot.below()).isFaceSturdy(level, spot.below(), net.minecraft.core.Direction.UP)) {
                    Equipment.select(self, slot);
                    if (motor.placeBlockAt(spot)) {
                        cakeAt = spot;
                        break;
                    }
                }
            }
            return false;
        }
        Vec3 top = Vec3.atBottomCenterOf(cakeAt).add(0, 0.5, 0);
        if (self.getEyePosition().distanceTo(top) > Motor.BLOCK_REACH - 0.5) {
            motor.navigate(top, 1.5, false);
            return motor.stuckCount() > 4;
        }
        motor.stop();
        motor.lookAt(top);
        if (cakeTicks % 4 == 0) {
            int food = self.getFoodData().getFoodLevel();
            self.gameMode.useItemOn(self, level, self.getMainHandItem(), InteractionHand.MAIN_HAND,
                    new net.minecraft.world.phys.BlockHitResult(top, net.minecraft.core.Direction.UP, cakeAt, false));
            if (self.getFoodData().getFoodLevel() > food) {
                cakeBites++;
            }
        }
        return false;
    }

    /** Meals eaten straight from the off hand (no switching). */
    public int offhandMeals;

    private boolean runEat() {
        if (!eatStarted && FoodAid.goodFood(self.getOffhandItem()) && !Equipment.keepForFurnace(self, self.getOffhandItem()) && self.canEat(false) && safeTrials.beforeOffhandFood()) {
            eatStarted = motor.useHeldItem(InteractionHand.OFF_HAND) && self.isUsingItem(); // food at the ready in the other hand
            eatFromOffhand = eatStarted;
            if (eatStarted) {
                return false;
            }
        }
        if (!eatStarted) {
            int slot = safeTrials.foodSlot(Equipment.bestFoodSlot(self));
            if (slot < 0 && self.getFoodData().getFoodLevel() > 2 && Campfire.hasRaw(self) && campfire.available()) {
                campfire.hurry(); // only raw food in the bag and a fire to cook it on: cooked first (the fire work starts at once)
                return true;
            }
            if (slot < 0) {
                return eatCake();
            }
            Equipment.select(self, slot);
            eatFromOffhand = false;
            eatStarted = motor.useHeldItem(InteractionHand.MAIN_HAND) && self.isUsingItem();
            return !eatStarted;
        }
        if (!self.isUsingItem()) {
            if (!eatConsumed && self.canEat(false)) {
                // Item use was interrupted, not completed. Retry within the existing option budget.
                eatStarted = false;
                eatFromOffhand = false;
                return false;
            }
            Equipment.manage(self, true);
            return true;
        }
        return false;
    }

    private boolean runCollect(long now) {
        Entity item = Senses.nearestItem(perception, self, now, 16);
        if (item == null) {
            return true;
        }
        if (self.distanceTo(item) < 1.5) {
            motor.moveToward(item.position());
        } else {
            motor.navigate(item.position(), 0.5, false);
        }
        return motor.stuckCount() > 4;
    }

    private boolean runFollow(long now) {
        Entity who = followTarget;
        if (who == null || !who.isAlive() || who.level() != self.level()) {
            Perception.Seen ally = Senses.nearestAlly(perception, self, self, now, 64);
            who = ally == null ? null : ally.entity;
        }
        if (who == null) {
            return true;
        }
        double d = who.position().distanceTo(self.position());
        if (d > 4) {
            motor.navigate(who.position(), 3.0, d > 10);
            closeTicks = 0;
        } else {
            motor.lookAt(who);
            if (++closeTicks > 40) {
                return true;
            }
        }
        return motor.stuckCount() > 4;
    }

    private boolean runExplore() {
        if(migration.active())return !migration.tick(now());
        if(founding.active())return !founding.tick(now());
        if (goal == null) {
            if(forcedOption==null && migration.begin(now()))return !migration.tick(now());
            if(forcedOption==null && founding.begin(now()))return !founding.tick(now());
            goal = pickExploreGoal();
        }
        boolean arrived = motor.navigate(goal, 1.5, false);
        int phase = optionTicks % 50;
        if (phase >= 35) {
            lookTick(); // stop now and then and look around
        } else if (lookArm >= 0) {
            endLook();
        }
        return arrived || motor.stuckCount() > 3;
    }

    /** Explorations that set out for a cave (tests, soak). */
    public int caveVisits;
    /** Goals taken inside caves (the last twelve are not gone to again) / how many (tests, soak). */
    private final java.util.List<Vec3> caveGoals = new java.util.ArrayList<>();
    public int caveSteps;

    /** 0.5 per other player within 40 blocks of (x, z), at most 3: a hungry group fans out. */
    private double crowdAt(double x, double z) {
        int n = 0;
        for (net.minecraft.server.level.ServerPlayer o : self.getServer().getPlayerList().getPlayers()) {
            n += o != self && o.level() == self.level() && o.distanceToSqr(x, o.getY(), z) < 1600 ? 1 : 0;
        }
        return Math.min(3.0, 0.5 * n);
    }

    private long homewardUntil;
    private boolean tradeTrip;
    private long tradeTripUntil;
    private long tradeTripAfter;

    /** After a trip: the centre of the nearest base if it is more than 40 blocks off, else null (and the walk home is over). */
    @Nullable
    private Vec3 homewardGoal() {
        if (now() >= homewardUntil) {
            return null;
        }
        var base = com.rlclones.clone.Bases.get(self.getServer()).nearest(self.level().dimension(), self.position(), 100000);
        if (base == null || Vec3.atCenterOf(base.center).distanceTo(self.position()) < 40) {
            homewardUntil = 0;
            return null;
        }
        return Vec3.atCenterOf(base.center);
    }

    /** Where clones are gathering before a big cave (overworld, x y z) and until when. */
    private static Vec3 caveRally;
    private static long caveRallyUntil;
    private long caveWaitSince = -1;

    /**
     * A big cave (a crater, a drop of ten blocks or more, a ravine) is not gone into alone: the clone stays where it is, others are called by the rally
     * (they come when they are digging for ore), and it goes in when two others are within 24 blocks - or after 1500 ticks anyway (alone is allowed,
     * only not at once). True while it waits.
     */
    private boolean caveParty(Vec3 cave) {
        long now = now();
        boolean big = cave.y < self.getY() - 10 || self.serverLevel().canSeeSky(BlockPos.containing(cave).above()) && cave.y < self.getY() - 6;
        if (!big) {
            return false;
        }
        int company = 0;
        for (ClonePlayer c : com.rlclones.clone.CloneManager.peek().clones()) {
            company += c != self && c.isAlive() && c.level() == self.level() && c.distanceTo(self) < 24 ? 1 : 0;
        }
        if (company >= 2) {
            caveWaitSince = -1;
            return false;
        }
        if (caveWaitSince < 0) {
            caveWaitSince = now;
        }
        if (now - caveWaitSince > 1500) {
            caveWaitSince = -1; // long enough: on our own
            return false;
        }
        caveRally = self.position();
        caveRallyUntil = now + 2400;
        return true;
    }

    private Vec3 pickExploreGoal() {
        ServerLevel level = self.serverLevel();
        if (caveRally != null && now() < caveRallyUntil && Progression.digWanted(self) && caveWaitSince < 0 && random.nextFloat() < 0.5f
                && Motor.horizontalDistance(self.position(), caveRally) > 20 && Motor.horizontalDistance(self.position(), caveRally) < 120) {
            return caveRally; // somebody waits for company by a big cave: off to join
        }
        if (hungryNoFood() && !self.serverLevel().canSeeSky(self.blockPosition().above()) && self.getY() < 55) {
            Vec3 out = Caves.exitGoal(self); // starving underground: up to the open, where the food is
            if (out == null) {
                var st = com.rlclones.clone.Bases.get(self.getServer()).nearestStaircase(self.level().dimension(), self.position(), 200);
                out = st == null ? null : Vec3.atBottomCenterOf(st.top);
            }
            if (out != null) {
                return out;
            }
        }
        if (tradeTrip) {
            Vec3 v = structures.villageSpot();
            if (v == null || now() > tradeTripUntil || Motor.horizontalDistance(self.position(), v) < 20 && !trading.met) {
                tradeTrip = false;
            } else if (Motor.horizontalDistance(self.position(), v) < 12 && trading.deals > 0) {
                tradeTrip = false; // done: trading went on
            } else if (Senses.threats(perception, self, now(), 16).isEmpty()) {
                return v;
            }
        }
        Vec3 home = homewardGoal();
        if (home != null && Senses.threats(perception, self, now(), 16).isEmpty()) {
            return home; // a trip just ended: the way back to the base
        }
        Vec3 site = structures.target();
        if (site != null && Senses.threats(perception, self, now(), 16).isEmpty()) {
            return site; // R-20: a structure seen (or told of) and not visited yet
        }
        Vec3 dig = persona.digTarget();
        if (dig != null && Progression.digWanted(self) && ItemAid.bestPickTier(self) < 2 && random.nextFloat() < 0.4f) {
            return dig; // R-44: a digger told where it is digging: have a look there
        }
        if (Progression.digWanted(self) && !self.serverLevel().canSeeSky(self.blockPosition().above()) && self.getY() < 50 && random.nextFloat() < 0.7f) {
            Vec3 inside = Caves.interiorGoal(self, random, caveGoals); // in a cave already: on into it, looking at the walls
            if (inside != null) {
                caveGoals.add(inside);
                if (caveGoals.size() > 12) {
                    caveGoals.remove(0);
                }
                caveSteps++;
                return inside;
            }
        }
        if (Progression.digWanted(self) && ItemAid.bestPickTier(self) >= 1) {
            Vec3 tip = structures.oreTip(); // iron / diamonds somebody saw: dig there
            if (tip != null && random.nextFloat() < 0.6f) {
                return tip;
            }
            if (random.nextFloat() < 0.3f) {
                Vec3 cave = structures.caveTarget(); // a cave known (seen or told of) first
                if (cave == null) {
                    cave = Caves.find(self, random); // ores show in the walls of caves: have a look in one
                    if (cave != null && structures.noteCave(BlockPos.containing(cave))) {
                        Chat.say(self, Component.translatable("rlclones.chat.cave", Mth.floor(cave.x), Mth.floor(cave.z)),
                                "CAVE " + Mth.floor(cave.x) + " " + Mth.floor(cave.y) + " " + Mth.floor(cave.z));
                    }
                }
                if (cave != null && caveParty(cave)) {
                    return self.position(); // the cave is big and we are few: wait here for company (the rally), then go in together
                }
                if (cave != null) {
                    caveVisits++;
                    return cave;
                }
            }
        }
        boolean hungry = hungryNoFood() || FoodAid.foodItems(self) < 3 && self.getFoodData().getFoodLevel() < 12; // short of food: spread out over fresh ground
        Vec3 best = null;
        double bestScore = -Double.MAX_VALUE;
        for (int i = 0; i < 8; i++) {
            double angle = random.nextDouble() * Math.PI * 2;
            double dist = hungry ? 60 + random.nextDouble() * 70 : 24 + random.nextDouble() * 40;
            double x = self.getX() + Math.cos(angle) * dist;
            double z = self.getZ() + Math.sin(angle) * dist;
            boolean made = level.getChunkSource().getChunkNow(Mth.floor(x) >> 4, Mth.floor(z) >> 4) != null; // (asking a chunk that is not would stop the server until it is)
            double surface = made ? level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, Mth.floor(x), Mth.floor(z)) : self.getY();
            double y = Math.abs(surface - self.getY()) > 12 ? self.getY() : surface;
            long chunk = ChunkPos.asLong(Mth.floor(x) >> 4, Mth.floor(z) >> 4);
            double score = (visitedChunks.contains(chunk) ? 0 : 1) + (WORLD_VISITED.contains(chunk) ? 0 : 1.5) + random.nextDouble() * 0.5 - (persona.avoids(new Vec3(x, y, z)) ? 2 : 0);
            if (hungry) {
                score -= crowdAt(x, z); // hungry: the hunting ground others are already on is picked less often (a nudge, not a rule: the group stays within reach)
            }
            if (score > bestScore) {
                bestScore = score;
                best = new Vec3(x, y, z);
            }
        }
        return best;
    }

    // ------------------------------------------------------------------ tools for the job, ores first

    /** A decision the clone's own plans took for it (a pickaxe before the mining, wood before the pickaxe...): taken next. */
    @Nullable
    private Option nextOption;
    /** Times the clone found it had no pickaxe for the mining it was about to do and went to make / get one (tests). */
    public int toolUps;
    public String toolUpDebug = "";
    /** Ores mined on the spot because they were right in front of the clone while it did something else (tests). */
    public int oreReflexes;
    /** Ores taken in place of the plain stone that was being quarried (tests). */
    public int oresBeforeStone;
    @Nullable
    private BlockPos reflexOre;
    private int reflexTicks;
    @Nullable
    private Perception.BlockKind harvestKind;
    private static final java.util.Set<Option> ORE_REFLEX = java.util.EnumSet.of(Option.STAIRS, Option.QUARRY, Option.EXPLORE,
            Option.GATHER_WOOD, Option.SALVAGE, Option.ACHIEVE, Option.DISCOVER);
    private static final net.minecraft.world.item.Item[] PICK_ORDER = {Items.WOODEN_PICKAXE, Items.STONE_PICKAXE, Items.IRON_PICKAXE, Items.DIAMOND_PICKAXE};

    private long lastMaterialPickup = Long.MIN_VALUE / 2;
    private long toolBlockedUntil = Long.MIN_VALUE;

    /**
     * No pickaxe to be had for a while: ores it cannot take are no option meanwhile. Away from the overworld (no trees
     * to fetch wood from) only when there is wood in the bag or a tree in sight.
     */
    public boolean toolBlocked() {
        if (now() < toolBlockedUntil) {
            return true;
        }
        if (self.level().dimension() == net.minecraft.world.level.Level.OVERWORLD) {
            return false;
        }
        for (ItemStack s : self.getInventory().items) {
            if (s.is(net.minecraft.tags.ItemTags.LOGS) || s.is(net.minecraft.tags.ItemTags.PLANKS) || s.getItem() instanceof net.minecraft.world.item.PickaxeItem) {
                return false;
            }
        }
        return !Senses.hasKnownResource(perception, self, Perception.BlockKind.LOG, 32);
    }

    /** A pickaxe that takes {@code st} can be made right now from what is in the bag. */
    private boolean pickMakeableFor(BlockState st) {
        for (net.minecraft.world.item.Item pick : PICK_ORDER) {
            if (new ItemStack(pick).isCorrectToolForDrops(st) && Crafting.makeable(self, pick)) {
                return true;
            }
        }
        return false;
    }

    /** A pickaxe in the bag that breaks {@code st} so that it drops (any pickaxe for null). */
    private boolean hasPickFor(@Nullable BlockState st) {
        for (ItemStack s : self.getInventory().items) {
            if (s.getItem() instanceof net.minecraft.world.item.PickaxeItem && (st == null || s.isCorrectToolForDrops(st))) {
                return true;
            }
        }
        return false;
    }

    /**
     * About to mine without a pickaxe that can do it: make one first (at the crafting table nearby, or one put down
     * right here), or - with nothing to make it from - go for the materials (wood, stone for a stone pick) and ask the
     * friends for one. Returns true when the current option should give way (the next one is already chosen).
     */
    private boolean toolUp(@Nullable BlockState st) {
        if (self.isCreative() || hasPickFor(st) || !Config.get(Config.ALLOW_BLOCK_BREAKING, true)) {
            return false;
        }
        net.minecraft.world.item.Item goal = null;
        net.minecraft.world.item.Item make = null;
        for (net.minecraft.world.item.Item pick : PICK_ORDER) {
            if (st != null && !new ItemStack(pick).isCorrectToolForDrops(st)) {
                continue;
            }
            if (goal == null) {
                goal = pick;
            }
            if (Crafting.makeable(self, pick)) {
                make = pick;
                break;
            }
        }
        if (goal == null) {
            return false; // no pickaxe does it
        }
        if (make == null && !hasPickFor(null) && goal != Items.WOODEN_PICKAXE && Crafting.makeable(self, Items.WOODEN_PICKAXE)) {
            make = Items.WOODEN_PICKAXE; // the first step up
        }
        toolUps++;
        if (make != null) {
            crafting.forcedTarget = make;
            if (crafting.hasWork()) {
                nextOption = Option.CRAFT;
                toolUpDebug = "craft " + ItemAid.key(make);
                return true;
            }
            crafting.forcedTarget = null; // it could be made, but not here and now (no room for a table...): as if it could not
            toolUpDebug = "cannot craft " + ItemAid.key(make) + " now";
        }
        itemAid.need(goal, 1);
        toolBlockedUntil = now() + 600; // no pickaxe to be had right now: the ore does not pull us back for a while
        Entity drop = Senses.nearestItem(perception, self, now(), 16);
        if (drop instanceof ItemEntity ie && now() - lastMaterialPickup > 200 && (ie.getItem().is(net.minecraft.tags.ItemTags.LOGS)
                || ie.getItem().is(net.minecraft.tags.ItemTags.PLANKS) || ie.getItem().is(Items.STICK)
                || ie.getItem().is(net.minecraft.tags.ItemTags.STONE_TOOL_MATERIALS) || ie.getItem().getItem() instanceof net.minecraft.world.item.PickaxeItem)) {
            lastMaterialPickup = now();
            nextOption = Option.COLLECT; // the wood (stone, pickaxe) lying right there first
            toolUpDebug = "pick up " + ie.getItem().getItem();
        } else if (itemAid.helpComing(goal)) {
            nextOption = Option.REST; // a friend is bringing one: wait here
            toolUpDebug = "waiting for " + ItemAid.key(goal);
        } else if (goal == Items.STONE_PICKAXE && hasPickFor(null) && Senses.hasKnownResource(perception, self, Perception.BlockKind.STONE, 16)) {
            nextOption = Option.QUARRY;
            toolUpDebug = "stone for " + ItemAid.key(goal);
        } else if (goal == Items.WOODEN_PICKAXE || !hasPickFor(null)) {
            nextOption = Senses.hasKnownResource(perception, self, Perception.BlockKind.LOG, 32) ? Option.GATHER_WOOD
                    : needWood() && Senses.nearestBlock(perception, self, Perception.BlockKind.WOOD, 24, p -> harvestable(Perception.BlockKind.WOOD, p)) != null
                    ? Option.SALVAGE : Option.EXPLORE;
            toolUpDebug = "wood: " + nextOption;
        } else {
            toolUpDebug = "cannot make " + ItemAid.key(goal);
            return false;
        }
        return true;
    }

    @Nullable
    private BlockPos reflexCollect;
    private int reflexCollectTicks;

    /** An ore within reach while doing something else: mined on the spot (and what it dropped picked up). Returns true while at it. */
    private boolean oreReflex(long now) {
        ServerLevel level = self.serverLevel();
        if (reflexCollect != null) {
            Vec3 at = Vec3.atBottomCenterOf(reflexCollect);
            boolean dropThere = !level.getEntitiesOfClass(ItemEntity.class, new AABB(reflexCollect).inflate(1.5)).isEmpty();
            if (--reflexCollectTicks <= 0 || !dropThere || motor.stuckCount() > 3) {
                reflexCollect = null;
                return false;
            }
            motor.navigate(at, 0.3, false);
            return true;
        }
        if (reflexOre == null) {
            if (((now + self.getId()) & 7) != 0 && now - oresLookedAt < 8 || self.onClimbable() || !self.onGround() || self.isInWater() || !Config.get(Config.ALLOW_BLOCK_BREAKING, true)) {
                return false;
            }
            oresLookedAt = now;
            Vec3 eye = self.getEyePosition();
            double bestD = (Motor.BLOCK_REACH - 0.3) * (Motor.BLOCK_REACH - 0.3);
            for (var e : perception.blocks().entrySet()) {
                if (e.getValue() != Perception.BlockKind.ORE) {
                    continue;
                }
                double d = Vec3.atCenterOf(e.getKey()).distanceToSqr(eye);
                BlockState st = level.getBlockState(e.getKey());
                if (d < bestD && !skipBlocks.containsKey(e.getKey()) && Perception.classify(st) == Perception.BlockKind.ORE && hasPickFor(st)
                        && safeToDig(e.getKey())) {
                    bestD = d;
                    reflexOre = e.getKey();
                }
            }
            if (reflexOre == null) {
                return false;
            }
            reflexTicks = 0;
            oreReflexes++;
            traceHarvest("reflex" + reflexOre.toShortString());
        }
        if(BlockClaims.takenByOther(level,reflexOre,self.getUUID(),now)){reflexOre=null;motor.resetMining();return false;}
        BlockState st = level.getBlockState(reflexOre);
        if (Perception.classify(st) != Perception.BlockKind.ORE || (++reflexTicks > 160 && !motor.miningCommitted(reflexOre))) {
            if (reflexTicks > 160) {
                skipBlocks.put(reflexOre.immutable(), now);
            }
            perception.forgetBlock(reflexOre);
            reflexOre = null;
            motor.resetMining();
            return false;
        }
        if ((reflexTicks & 7) == 1) {
            Equipment.select(self, Equipment.bestToolSlot(self, st));
        }
        motor.stop();
        if (motor.mine(reflexOre)) {
            BlockPos done = reflexOre;
            perception.forgetBlock(done);
            reflexOre = null;
            // Repair a mined stair tread before chasing drops into its hole.
            reflexCollect = motor.repairs.contains(done) ? null : done;
            reflexCollectTicks = reflexCollect == null ? 0 : 40;
            for (BlockPos p : BlockPos.betweenClosed(done.offset(-1, -1, -1), done.offset(1, 1, 1))) {
                if (Perception.classify(level.getBlockState(p)) == Perception.BlockKind.ORE) {
                    perception.noteBlock(p); // the rest of the vein
                }
            }
        }
        return true;
    }

    /** R-18: blocks put down to reach the top of a tree (taken up again from the top once it is cut), and the pillar being built. */
    private final java.util.ArrayDeque<BlockPos> scaffold = new java.util.ArrayDeque<>();
    private BlockPos scafBase;
    private boolean scafPlaced;
    private int scafTicks;
    private int scafFails;
    /** Scaffold blocks put down to reach high logs (tests). */
    public int scaffoldsPlaced;

    /** One tick of pillaring up beside a tree. False when it cannot (no block / jump blocked too often). */
    private boolean scaffoldStep() {
        ServerLevel level = self.serverLevel();
        if (scafBase == null) {
            if (!self.onGround()) {
                return true; // (measured in the air it is a block too high, and the next jump cannot clear it)
            }
            scafBase = motor.pillarBase();
            scafPlaced = false;
            scafTicks = 0;
        }
        scafTicks++;
        motor.movePrecisely(Vec3.atBottomCenterOf(scafBase)); // straight up: a jump with some way on it came down beside the pillar, again and again
        if (!scafPlaced) {
            if (self.onGround()) {
                motor.jump(); // (a jump asked for on the first tick only was lost when we were not quite on the ground yet)
            }
            if (self.getY() >= scafBase.getY() + 1.0 && level.getBlockState(scafBase).canBeReplaced()) {
                Equipment.select(self, Equipment.pillarBlockSlot(self));
                if (motor.useOnTopFace(scafBase.below())) {
                    traceHarvest("scaf+");
                    scafPlaced = true;
                    scaffold.addLast(scafBase);
                    scaffoldsPlaced++;
                } else {
                    traceHarvest("scaf-fail y" + String.format("%.2f", self.getY()));
                    scafBase = null;
                    return ++scafFails < 3;
                }
            } else if (scafTicks > 14) {
                traceHarvest("scaf-slow y" + String.format("%.2f", self.getY()) + " base " + scafBase.toShortString() + " " + level.getBlockState(scafBase).getBlock() + " on " + self.onGround()
                        + "/" + level.getBlockState(self.getOnPos()).getBlock() + " over " + level.getBlockState(self.blockPosition().above(2)).getBlock() + (self.isInWater() ? " wet" : ""));
                scafBase = null;
                return ++scafFails < 6;
            }
        } else if (self.onGround()) {
            scafBase = null;
        }
        return true;
    }

    /** Nothing solid in the column of {@code target} from our feet up to just under it, and firm ground under our feet there: the cut-away foot of its trunk. */
    private boolean trunkColumnClear(BlockPos target) {
        ServerLevel level = self.serverLevel();
        int feetY = self.blockPosition().getY();
        if (target.getY() - feetY < 2 || target.getY() - feetY > 12) { // (2: the cell at head height must be free too, or the head is in the log)
            return false;
        }
        BlockPos below = new BlockPos(target.getX(), feetY - 1, target.getZ());
        if (!level.getBlockState(below).isFaceSturdy(level, below, net.minecraft.core.Direction.UP)) {
            return false;
        }
        for (int y = feetY; y < target.getY(); y++) {
            if (!level.getBlockState(new BlockPos(target.getX(), y, target.getZ())).canBeReplaced()) {
                return false;
            }
        }
        return true;
    }

    /** Logs of the tree at or above where we stand (those below are cut after climbing down), not given up on. */
    private boolean logsNear() {
        ServerLevel level = self.serverLevel();
        BlockPos from = self.blockPosition();
        return BlockPos.betweenClosedStream(from.offset(-3, 0, -3), from.offset(3, 6, 3))
                .anyMatch(p -> level.getBlockState(p).is(net.minecraft.tags.BlockTags.LOGS) && !skipBlocks.containsKey(p));
    }

    private int cleanupTicks;

    /** The tree is cut, or its work ended: take the scaffold down topmost first, from on top of it or beside it; give up (and leave it) after 600 ticks. True while at it. */
    private boolean scaffoldCleanup() {
        BlockPos top = scaffold.stream().reduce((p, q) -> q.getY() >= p.getY() ? q : p).orElse(null); // (not the last one: it may be under the others)
        ServerLevel level = self.serverLevel();
        if (top == null) {
            return false;
        }
        if(BlockClaims.takenByOther(level,top,self.getUUID(),now()))return false;
        if (level.getBlockState(top).isAir() || level.getBlockState(top).canBeReplaced()) {
            scaffold.remove(top);
            return !scaffold.isEmpty();
        }
        if ((cleanupTicks += passed) > 600 || top.distSqr(self.blockPosition()) > 40 * 40) {
            traceHarvest("scaf-left" + top.toShortString());
            scaffold.clear();
            cleanupTicks = 0;
            motor.resetMining();
            return false;
        }
        Vec3 c = Vec3.atCenterOf(top);
        if (self.getEyePosition().distanceTo(c) > Motor.BLOCK_REACH - 0.5) {
            motor.navigate(Vec3.atBottomCenterOf(top), 2.5, false);
            return true;
        }
        Equipment.select(self, Equipment.bestToolSlot(self, level.getBlockState(top)));
        if (motor.mine(top)) {
            scaffold.remove(top);
            cleanupTicks = 0;
            scaffoldsTakenDown++;
        }
        return true;
    }

    /** Scaffold blocks taken down after the tree work was over (tests). */
    public int scaffoldsTakenDown;

    private void releaseHarvestTarget() {
        if (blockTarget != null) BlockClaims.release(self.level(), blockTarget, self.getUUID());
        blockTarget = null;
    }

    private boolean runHarvest(Perception.BlockKind kind) {
        ServerLevel level = self.serverLevel();
        if (kind == Perception.BlockKind.LOG && blockTarget == null && !scaffold.isEmpty() && !logsNear() && scaffoldCleanup()) {
            return false; // the tree is cut: take the scaffold down (not between two logs of it)
        }
        // (one already begun is finished whatever it counts as by now: a log whose leaves have just gone is no tree any more)
        if (blockTarget != null && !motor.miningCommitted(blockTarget) && perception.kindAt(blockTarget) != (harvestKind != null ? harvestKind : kind)) {
            perception.forgetBlock(blockTarget);
            oreWorkLearning.cancel();
            releaseHarvestTarget();
        }
        if (blockTarget == null) {
            long at = now();
            skipBlocks.values().removeIf(t -> at - t > 1200);
            harvestKind = kind;
            oreWorkLearning.cancel();
            releaseHarvestTarget();
            if (kind == Perception.BlockKind.STONE) {
                // quarrying: an ore in sight is worth far more than plain stone - it goes first
                // (diamond ore first, then iron, then any: the one that matters is not left for a coal seam nearer by)
                for (int rank = 0; rank < 3 && blockTarget == null; rank++) {
                    final int r = rank;
                    blockTarget = Senses.nearestBlock(perception, self, Perception.BlockKind.ORE, 16,
                            p -> harvestable(Perception.BlockKind.ORE, p) && hasPickFor(level.getBlockState(p)) && safeToDig(p)
                                    && (r == 2 || level.getBlockState(p).is(r == 0 ? net.minecraft.tags.BlockTags.DIAMOND_ORES : net.minecraft.tags.BlockTags.IRON_ORES)));
                }
                if (blockTarget != null) {
                    harvestKind = Perception.BlockKind.ORE;
                    oresBeforeStone++;
                }
            }
            if (blockTarget == null) {
                blockTarget = Senses.nearestBlock(perception, self, kind, kind == Perception.BlockKind.LOG ? 32 : 24, p -> harvestable(kind, p));
            }
            if (kind == Perception.BlockKind.ORE && option == Option.MINE)
                blockTarget = oreWorkLearning.select(blockTarget,24,p -> harvestable(kind,p) && safeToDig(p));
            blockTicks = 0;
            if (blockTarget == null) {
                return true;
            }
            if (!BlockClaims.claim(self.level(), blockTarget, self.getUUID(), now())) {
                oreWorkLearning.cancel();
                releaseHarvestTarget();
                return false;
            }
            if ((kind == Perception.BlockKind.ORE || kind == Perception.BlockKind.STONE) && !hasPickFor(level.getBlockState(blockTarget))) {
                if (toolUp(level.getBlockState(blockTarget))) {
                    oreWorkLearning.cancel();
                    releaseHarvestTarget();
                    return true; // the pickaxe first (or the wood for it)
                }
                harvestDebug = "no tool " + blockTarget.toShortString();
                skipBlocks.put(blockTarget.immutable(), now()); // nothing we can get that breaks this one
                perception.forgetBlock(blockTarget);
                oreWorkLearning.cancel();
                releaseHarvestTarget();
                return false;
            }
            if (kind == Perception.BlockKind.WOOD
                    && com.rlclones.clone.Bases.get(self.getServer()).nearest(self.level().dimension(), Vec3.atCenterOf(blockTarget), 12) != null) {
                harvestDebug = "base " + blockTarget.toShortString();
                skipBlocks.put(blockTarget.immutable(), now()); // never take a base apart (seen again at once: skip it a while)
                perception.forgetBlock(blockTarget);
                oreWorkLearning.cancel();
                releaseHarvestTarget();
                return false;
            }
            if (kind != Perception.BlockKind.LOG && (!safeToDig(blockTarget) || kind == Perception.BlockKind.STONE && blockTarget.getY() > self.getBlockY() + 3)) {
                harvestDebug = "unsafe " + blockTarget.toShortString();
                perception.forgetBlock(blockTarget); // (often only from where we stand right now: no long skip)
                oreWorkLearning.cancel();
                releaseHarvestTarget();
                return false;
            }
            harvestDebug = "target " + blockTarget.toShortString();
            traceHarvest("t" + blockTarget.toShortString());
            if (perception.kindAt(blockTarget) != harvestKind) {
                perception.forgetBlock(blockTarget);
                oreWorkLearning.cancel();
                releaseHarvestTarget();
                return false;
            }
            Equipment.select(self, Equipment.bestToolSlot(self, level.getBlockState(blockTarget)));
        }
        blockTicks += passed; // (ticks, not thoughts: in a crowd it stood for a minute and more at a tree out of reach)
        if (!BlockClaims.claim(self.level(), blockTarget, self.getUUID(), now())) {
            motor.resetMining();
            oreWorkLearning.cancel();
            releaseHarvestTarget(); // another clone got there first (the same moment): look for another block
            return false;
        }
        if (passed > 1 || (blockTicks & 7) == 1) {
            Equipment.select(self, Equipment.bestToolSlot(self, level.getBlockState(blockTarget))); // the right tool for the job
        }
        if (blockTicks > 240 && !motor.miningCommitted()) {
            oreWorkLearning.failed();
            traceHarvest("timeout d=" + (int) self.getEyePosition().distanceTo(Vec3.atCenterOf(blockTarget)) + " " + motor.mineDebug());
            skipBlocks.put(blockTarget.immutable(), now());
            perception.forgetBlock(blockTarget);
            oreWorkLearning.cancel();
            releaseHarvestTarget();
            return false;
        }
        Vec3 center = Vec3.atCenterOf(blockTarget);
        // (not in the middle of a pillar jump: what shows only from its peak took the place of the block to be laid, jump after jump)
        if (scafBase == null && !motor.miningCommitted(blockTarget) && (blockTicks > 10 || motor.committedWorkObstruction(blockTarget))
                && motor.clearWorkObstruction(center,blockTarget)) return false;
        // (a pillar jump under way is finished first: its peak brings the eye into reach, and switching to mining there lost every placement)
        if (self.getEyePosition().distanceTo(center) > Motor.BLOCK_REACH - 0.3 || kind == Perception.BlockKind.LOG && scafBase != null) {
            // the logs below this one are gone: stand in the trunk's column (where they were) and look up - the rest is within reach from there
            if (kind == Perception.BlockKind.LOG && scafBase == null && trunkColumnClear(blockTarget)
                    && Motor.horizontalDistance(self.position(), center) > 0.35 && motor.stuckCount() <= 3) {
                motor.navigate(new Vec3(center.x, self.getY(), center.z), 0.3, false);
                return false;
            }
            if (kind == Perception.BlockKind.LOG && center.y - self.getEyeY() > 0.5 && Motor.horizontalDistance(self.position(), center) < 4.0
                    && scaffold.size() < 8 && Config.get(Config.ALLOW_BLOCK_PLACING, true) && Equipment.pillarBlockSlot(self) >= 0 && !self.isInWater()) {
                if (scaffoldStep()) {
                    return false; // a high log: pillar up beside the trunk
                }
                scafFails = 0;
                traceHarvest("scaf-skip");
                skipBlocks.put(blockTarget.immutable(), now());
                perception.forgetBlock(blockTarget);
                oreWorkLearning.cancel();
                releaseHarvestTarget();
                return false;
            }
            scafBase = null;
            // a log up in the air cannot be walked to: go to the foot of the trunk (then scaffold up if it is still out of reach)
            motor.navigate(kind == Perception.BlockKind.LOG ? new Vec3(center.x, Math.min(center.y, self.getY()), center.z) : motor.approachPoint(blockTarget),
                    kind == Perception.BlockKind.LOG ? 2.5 : 1.5, false);
            if (motor.stuckCount() > 3 && kind == Perception.BlockKind.ORE && tunnelToOre()) {
                return false; // an ore in sight with rock between: the rock is dug through, straight to it
            }
            if (motor.stuckCount() > 3) {
                oreWorkLearning.failed();
                traceHarvest("stuck " + self.blockPosition().toShortString());
                skipBlocks.put(blockTarget.immutable(), now());
                perception.forgetBlock(blockTarget);
                oreWorkLearning.cancel();
                releaseHarvestTarget();
            }
            return false;
        }
        if (kind == Perception.BlockKind.LOG) {
            BlockPos leaf = motor.blockingLeaf(blockTarget);
            if (leaf != null && self.getEyePosition().distanceTo(Vec3.atCenterOf(leaf)) <= Motor.BLOCK_REACH) {
                motor.mine(leaf); // leaves between us and the log (its foot behind the foliage): clear them first, as a player does
                return false;
            }
        }
        if (kind != Perception.BlockKind.LOG && blockTicks > 20 && !motor.miningCommitted(blockTarget) && motor.obstruction(blockTarget) != null) {
            BlockPos side = openSide(blockTarget); // within reach, but behind something we keep (a crafting table, a chest): round to where it shows
            if (side != null && !motor.navigate(Vec3.atBottomCenterOf(side), 0.3, false)) {
                return false;
            }
        }
        if (motor.mine(blockTarget)) {
            traceHarvest("mined");
            blocksDone++;
            if (kind == Perception.BlockKind.STONE && harvestKind == Perception.BlockKind.STONE) {
                quarried++;
            }
            BlockPos done = blockTarget;
            perception.forgetBlock(done);
            oreWorkLearning.cancel();
            releaseHarvestTarget();
            // (a trunk goes on down to the ground: its foot is known to be there even when the leaves hide it)
            int down = kind == Perception.BlockKind.LOG ? -12 : -1;
            int up = kind == Perception.BlockKind.LOG ? 12 : 2; // (and up to the crown: logs left hanging in the middle of a trunk are part of the same tree)
            for (BlockPos p : BlockPos.betweenClosed(done.offset(-1, down, -1), done.offset(1, up, 1))) {
                if (Perception.classify(level.getBlockState(p)) == harvestKind) {
                    perception.noteBlock(p);
                }
            }
            boolean moreTree = kind == Perception.BlockKind.LOG && harvestKind == Perception.BlockKind.LOG
                    && BlockPos.betweenClosedStream(done.offset(-1, down, -1), done.offset(1, up, 1)).anyMatch(p -> level.getBlockState(p).is(net.minecraft.tags.BlockTags.LOGS));
            return blocksDone >= (moreTree ? 24 : 8); // R-18: a tree half cut is cut to the top
        }
        return false;
    }

    /** The nearest cell beside {@code p} we can stand in, or null. */
    @Nullable
    private BlockPos openSide(BlockPos p) {
        BlockPos best = null;
        for (Direction d : Direction.Plane.HORIZONTAL) {
            BlockPos c = p.relative(d);
            if (self.level().getBlockState(c).getCollisionShape(self.level(), c).isEmpty() && self.level().getBlockState(c.above()).getCollisionShape(self.level(), c.above()).isEmpty()
                    && self.level().getBlockState(c.below()).isFaceSturdy(self.level(), c.below(), Direction.UP)
                    && (best == null || c.distToCenterSqr(self.position()) < best.distToCenterSqr(self.position()))) {
                best = c;
            }
        }
        return best;
    }

    /** Blocks dug through to reach the ore being harvested (a limit per target). */
    private int oreTunnel;
    private BlockPos oreTunnelFor;

    /** The first block between us and the ore is dug out (the clone cannot walk to it): a tunnel straight to the ore, a block at a time. True while at it. */
    private boolean tunnelToOre() {
        if (blockTarget == null || !Config.get(Config.ALLOW_BLOCK_BREAKING, true)) {
            return false;
        }
        if (!blockTarget.equals(oreTunnelFor)) {
            oreTunnelFor = blockTarget;
            oreTunnel = 0;
        }
        if (oreTunnel >= 40) {
            return false;
        }
        BlockPos wall = motor.obstruction(blockTarget);
        if (wall == null || !safeToDig(wall) || !hasPickFor(self.serverLevel().getBlockState(wall)) || BlockClaims.takenByOther(self.level(), wall, self.getUUID(), now())) {
            return false;
        }
        Equipment.select(self, Equipment.bestToolSlot(self, self.serverLevel().getBlockState(wall)));
        motor.stop();
        motor.lookAt(Vec3.atCenterOf(wall));
        if (motor.mine(wall)) {
            oreTunnel++;
            motor.resetStuck();
        }
        return true;
    }

    /** What a friend has just tossed to us at our asking: wait for it to land and pick it up, rather than wander off and leave it lying. */
    private boolean takeGift(long now) {
        motor.stop();
        motor.lookAt(gift);
        if (gift.hasPickUpDelay() && !gift.isRemoved()) {
            return false;
        }
        perception.hear(gift, gift.position(), now);
        itemAid.fetching(gift);
        gift = null;
        nextOption = Option.COLLECT;
        return true;
    }

    private net.minecraft.world.entity.item.ItemEntity gift;

    private boolean runRest() {
        motor.stop();
        lookTick();
        return optionTicks >= 60;
    }

    /** Everything worth pasting into a bug report about this clone: where, what it is doing and why, how stuck, what is under and around it. */
    public java.util.List<String> debugReport() {
        java.util.List<String> out = new java.util.ArrayList<>();
        var level = self.serverLevel();
        BlockPos p = self.blockPosition();
        int surface = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, p.getX(), p.getZ());
        out.add(self.getGameProfile().getName() + " at " + p.toShortString() + " (" + level.dimension().location() + "), surface y=" + surface + ", sky " + level.canSeeSky(p.above())
                + ", hp " + Math.round(self.getHealth()) + "/" + Math.round(self.getMaxHealth()) + ", food " + self.getFoodData().getFoodLevel() + ", food items " + FoodAid.foodItems(self));
        out.add("option " + (option == null ? "none" : option.key()) + " for " + optionTicks + " ticks; layer " + idleWhy + "; recent: " + optionLog.subList(Math.max(0, optionLog.size() - 8), optionLog.size()));
        out.add("stuck " + motor.stuckCount() + "; mining: " + motor.mineDebug() + "; goal " + (motor.recentGoal() == null ? "-" : new BlockPos((int) motor.recentGoal().x, (int) motor.recentGoal().y, (int) motor.recentGoal().z).toShortString()));
        out.add(motor.recoveryReport());
        out.add(oreWorkLearning.report());
        out.add(development.report());
        out.add(safeTrials.report());
        out.add(survival.report());
        out.add(ground.report());
        out.add(defense.report());
        out.add(armorCoop.report());
        out.add("遠距離の射線確保="+rangedBow.repositioned+" 軌道保留="+rangedBow.blocked);
        out.add("campfire: " + campfire.report() + "; stair repairs queued: " + motor.repairs.size());
        out.add("stairs: " + stairs.debug + (stairs.isAscending() ? " [ascending]" : "") + "; need " + Progression.describe(self));
        StringBuilder around = new StringBuilder("blocks: below ").append(level.getBlockState(p.below()).getBlock().getDescriptionId().replace("block.minecraft.", ""));
        for (net.minecraft.core.Direction d : net.minecraft.core.Direction.Plane.HORIZONTAL) {
            around.append(", ").append(d.getName()).append(' ').append(level.getBlockState(p.relative(d)).getBlock().getDescriptionId().replace("block.minecraft.", ""))
                    .append('/').append(level.getBlockState(p.relative(d).above()).getBlock().getDescriptionId().replace("block.minecraft.", ""));
        }
        around.append(", above ").append(level.getBlockState(p.above(2)).getBlock().getDescriptionId().replace("block.minecraft.", ""));
        out.add(around.toString());
        var body = com.rlclones.clone.CloneMobs.bodyOf(self);
        if (body != null) {
            out.add("clone mob: body " + body.getType().getDescriptionId() + " hp " + Math.round(body.getHealth()) + " noAI " + body.isNoAi());
        }
        return out;
    }

    public String describe() {
        StringBuilder sb = new StringBuilder();
        sb.append(option == null ? "idle" : option.key());
        if (target != null && (option == Option.FIGHT || option == Option.HUNT)) {
            sb.append(" vs ").append(targetType);
            if (action != null) {
                sb.append(" [").append(action.key()).append("]");
            }
        }
        return sb.toString();
    }
}
