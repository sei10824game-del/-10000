package com.rlclones.ai;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.item.BoatItem;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.List;

/**
 * Boats, used like a player: when a clone has to swim a long way it puts its boat on the water, gets in, paddles to the
 * destination, gets out on the shore, knocks the boat back into an item and picks it up.
 */
public final class Boating {
    private enum State {NONE, DEPLOY, BREAK, FETCH}

    private static final double MAX_SPEED = 0.35;
    private static final double ICE_SPEED = 0.65;
    private boolean iceTrip;
    public int iceTrips;

    private final ServerPlayer self;
    private final Motor motor;
    private State state = State.NONE;
    private int stateTicks;
    private int cooldown;
    @Nullable
    private Boat boat;
    private Vec3 lastPos;
    private int stuck;

    /** Has this clone ridden a boat (for tests / stats). */
    public boolean rodeBoat;
    public int trips;

    public Boating(ServerPlayer self, Motor motor) {
        this.self = self;
        this.motor = motor;
    }

    public static int boatSlot(Player p) {
        Inventory inv = p.getInventory();
        for (int i = 0; i < inv.items.size(); i++) {
            if (inv.items.get(i).getItem() instanceof BoatItem) {
                return i;
            }
        }
        return -1;
    }

    /** Diagnostics. */
    public String state() {
        return state + " trips " + trips + " stuck " + stuck + " cooldown " + cooldown + (boat == null ? "" : " boat " + boat.isAlive()) + " " + tripLog;
    }

    public boolean busy() {
        return state != State.NONE || self.getVehicle() instanceof Boat;
    }

    /**
     * Called by {@link Motor#navigate} every tick. Returns true when boating took care of the movement this tick.
     */
    private long handledAt;

    /**
     * Every tick. Only {@link #handle} paddles and lands, and that is called by who walks somewhere: who took up something else in the boat (digging,
     * crafting, resting) sat in it for good. After a second aground, three on the water (a meal is eaten in it), it gets out.
     */
    public void tick() {
        if (self.getVehicle() instanceof Boat b && self.level().getGameTime() - handledAt > (b.isInWater() ? 60 : 20)) {
            getOut(b);
        }
    }

    private void getOut(Boat b) {
        b.setPaddleState(false, false);
        self.stopRiding();
        boat = b;
        state = State.BREAK;
        iceTrip = false;
        stateTicks = 0;
    }

    /** Where each ride ended and why (diagnostics, tests). */
    public final StringBuilder tripLog = new StringBuilder();

    public boolean handle(Vec3 goal, double arrive) {
        handledAt = self.level().getGameTime();
        if (cooldown > 0) {
            cooldown--;
        }
        if (self.getVehicle() instanceof Boat b) {
            boat = b;
            rodeBoat = true;
            return paddle(b, goal, arrive);
        }
        switch (state) {
            case DEPLOY -> {
                return deploy(goal);
            }
            case BREAK -> {
                return breakBoat();
            }
            case FETCH -> {
                return fetch();
            }
            default -> {
            }
        }
        // A long swim or a broad ice route ahead; use the actual held boat.
        double distance=Motor.horizontalDistance(self.position(),goal);
        boolean swimming=self.isInWater()&&!self.isUnderWater();
        boolean iceCandidate=self.onGround()&&distance>12&&Math.abs(goal.y-self.getY())<2&&onIce(self);
        if (cooldown <= 0 && distance > 6 && (swimming||iceCandidate) && !self.isPassenger()
                && com.rlclones.clone.CloneMobs.canUseHands(self) && boatSlot(self) >= 0) {
            iceTrip=iceCandidate&&iceRoute(self.position(),goal,5);
            if(!swimming&&!iceTrip)return false;
            state = State.DEPLOY;
            stateTicks = 0;
            return deploy(goal);
        }
        return false;
    }

    public static boolean onIce(Player p) {
        return p.level().getBlockState(net.minecraft.core.BlockPos.containing(p.getX(),p.getY()-.2,p.getZ()))
                .is(net.minecraft.tags.BlockTags.ICE);
    }

    /** Only launch on a broad, level ice surface, not a narrow frozen ledge or a cliff. */
    private boolean iceRoute(Vec3 at, Vec3 goal, double length) {
        var level=self.level();
        Vec3 dir=goal.subtract(at).multiply(1,0,1).normalize();
        if(dir.lengthSqr()<.1)return false;
        for(double d=0;d<=length;d+=.75){
            Vec3 p=at.add(dir.scale(d));
            var box=new net.minecraft.world.phys.AABB(p.x-.7,p.y+.05,p.z-.7,p.x+.7,p.y+1.9,p.z+.7);
            if(level.getBlockCollisions(self,box).iterator().hasNext())return false;
            for(int x=-1;x<=1;x+=2)for(int z=-1;z<=1;z+=2){
                var support=net.minecraft.core.BlockPos.containing(p.x+x*.6,p.y-.2,p.z+z*.6);
                if(!level.hasChunkAt(support)||!level.getBlockState(support).is(net.minecraft.tags.BlockTags.ICE))return false;
            }
        }
        return true;
    }

    private boolean deploy(Vec3 goal) {
        if (++stateTicks > 30 || boatSlot(self) < 0) {
            state = State.NONE;
            cooldown = 200;
            iceTrip=false;
            return false;
        }
        Equipment.select(self, boatSlot(self));
        float yaw = (float) Math.toDegrees(Mth.atan2(goal.z - self.getZ(), goal.x - self.getX())) - 90.0F;
        // look down at the water just ahead, like a player placing a boat
        self.setYRot(yaw);
        self.setYHeadRot(yaw);
        self.setXRot(iceTrip ? 40f : 55f);
        motor.stop();
        if (stateTicks >= 2) {
            motor.useHeldItem(InteractionHand.MAIN_HAND);
            List<Boat> boats = self.level().getEntitiesOfClass(Boat.class, self.getBoundingBox().inflate(4), b -> b.getPassengers().isEmpty() && b.isAlive());
            if (!boats.isEmpty()) {
                Boat b = boats.get(0);
                self.interactOn(b, InteractionHand.MAIN_HAND);
                if (self.getVehicle() == b) {
                    boat = b;
                    rodeBoat = true;
                    trips++;
                    if(iceTrip)iceTrips++;
                    state = State.NONE;
                    lastPos = b.position();
                    stuck = 0;
                }
            }
        }
        return true;
    }

    private boolean paddle(Boat b, Vec3 goal, double arrive) {
        double dist = Motor.horizontalDistance(b.position(), goal);
        float targetYaw = (float) Math.toDegrees(Mth.atan2(goal.z - b.getZ(), goal.x - b.getX())) - 90.0F;
        float diff = Mth.wrapDegrees(targetYaw - b.getYRot());
        float yaw = b.getYRot() + Mth.clamp(diff, -8f, 8f);
        b.setYRot(yaw);
        self.setYRot(yaw);
        self.setYHeadRot(yaw);
        self.setXRot(10f);
        Vec3 before = b.position();
        boolean onIce=iceTrip&&iceRoute(b.position(),goal,2);
        if (dist > arrive && (!iceTrip || onIce)) {
            double speed = Math.abs(diff) < 30 ? (onIce ? Math.min(ICE_SPEED, Math.max(.08,dist-arrive)) : MAX_SPEED) : 0.08;
            Vec3 dir = Vec3.directionFromRotation(0f, yaw);
            b.setPaddleState(true, true);
            b.move(MoverType.SELF, new Vec3(dir.x * speed, 0, dir.z * speed));
        }
        boolean noProgress = b.position().distanceTo(before) < 0.02;
        stuck = noProgress ? stuck + 1 : 0;
        // reached the goal, or ran onto the shore: get out
        if (dist <= arrive + 1.0 || stuck > 10 || iceTrip&&!onIce) {
            if (tripLog.length() < 300) {
                tripLog.append(String.format(java.util.Locale.ROOT, "[out %.1f,%.1f d%.1f %s]", b.getX(), b.getZ(), dist, stuck > 10 ? "stuck" : "there"));
            }
            if(iceTrip)cooldown=80;
            getOut(b);
            return true;
        }
        return true;
    }

    private boolean breakBoat() {
        if (++stateTicks > 120 || boat == null || boat.distanceTo(self) > 12 /* (left behind long ago) */) {
            state = State.NONE;
            return false;
        }
        if (!boat.isAlive()) {
            state = State.FETCH;
            stateTicks = 0;
            return true;
        }
        if (boat.distanceTo(self) > 4.0) {
            motor.moveToward(boat.position());
            return true;
        }
        motor.stop();
        motor.lookAt(boat.getBoundingBox().getCenter());
        if (self.getAttackStrengthScale(0.5f) >= 0.95f) {
            self.attack(boat);
            self.swing(InteractionHand.MAIN_HAND);
        }
        return true;
    }

    private boolean fetch() {
        if (++stateTicks > 100 || boatSlot(self) >= 0) {
            state = State.NONE;
            return false;
        }
        List<ItemEntity> items = self.level().getEntitiesOfClass(ItemEntity.class, self.getBoundingBox().inflate(8),
                e -> e.getItem().getItem() instanceof BoatItem && e.isAlive());
        if (items.isEmpty()) {
            if (stateTicks > 20) {
                state = State.NONE;
                return false;
            }
            return true;
        }
        motor.moveToward(items.get(0).position());
        if (items.get(0).getY() > self.getY() + 0.5 && self.isInWater()) {
            motor.jump();
        }
        return true;
    }
}
