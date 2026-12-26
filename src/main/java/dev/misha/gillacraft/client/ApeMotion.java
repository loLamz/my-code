package dev.misha.gillacraft.client;

import dev.misha.gillacraft.ApeState;
import dev.misha.gillacraft.GillaCraft;
import dev.misha.gillacraft.Net;
import dev.misha.gillacraft.client.mixin.EntityAccess;
import java.util.Arrays;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * How the local player moves. In VR the arms do it: hands stick where they touch, the body goes the other way, and
 * letting go keeps the speed. The hand rules follow Another Axiom's MIT-licensed GorillaLocomotion (see THIRD_PARTY.md),
 * with hands swept as small cubes, which is exact against block faces.
 */
public final class ApeMotion {
    private ApeMotion() {}

    private static final double DT = 0.05, GRAVITY = 9.81 * DT * DT, HAND = 0.06, UNSTICK = 1.0;
    private static final double THROW_MIN = 0.4 * DT, SLIDE_ONE = 0.001, SLIDE_TWO = 0.03;
    private static final int HISTORY = 5;

    static final class Hand {
        Vec3 at;
        boolean touching;
        Vec3 raw;
    }

    static final Hand MAIN = new Hand(), OFF = new Hand();
    private static final Vec3[] history = new Vec3[HISTORY];
    private static int historyIndex;
    private static Vec3 velocity = Vec3.ZERO, written;
    private static boolean running;
    private static int launchCooldown;

    private static Player owner;

    public static boolean drivesBody() {
        return running && Vive.active();
    }

    static void reset() {
        running = false;
        owner = null;
        MAIN.at = OFF.at = written = null;
        MAIN.touching = OFF.touching = false;
        velocity = Vec3.ZERO;
        Arrays.fill(history, Vec3.ZERO);
    }

    /** @return true if vanilla movement must not run this tick */
    public static boolean travel(LocalPlayer p) {
        if (launchCooldown > 0) launchCooldown--;
        ApeState s = ApeState.of(p);
        Vive.Pose pose = p.isAlive() && !p.isSleeping() && !p.isSpectator() ? Vive.tickPose() : null;
        if (pose == null) {
            if (s.vr) leaveVr(p, s);
            if (holdStill(p, s)) return true;
            launch(p, s);
            return false;
        }
        if (owner != p) { reset(); owner = p; }
        // After a respawn or dimension change Vivecraft's room lags behind the player. Trusting it for even one tick
        // would shove the body through the floor, so hold still until the headset is back over the body.
        if (pose.head().distanceToSqr(p.getX(), p.getY() + 1.5, p.getZ()) > 9) {
            MAIN.at = null;
            p.setDeltaMovement(Vec3.ZERO);
            return true;
        }
        followHead(p, s, pose);
        if (p.getAbilities().flying || p.isPassenger() || p.isFallFlying()) {
            running = true;
            MAIN.at = null;
            publish(p, s, pose, reach(s));
            return false;
        }
        if (holdStill(p, s)) {
            MAIN.at = null;
            publish(p, s, pose, reach(s));
            return true;
        }
        boolean wet = p.isInWater() || p.isInLava();
        // followHead may have moved the room, so measure hands from the head we ended up with.
        swing(p, s, pose, wet);
        publish(p, s, pose, reach(s));
        return !wet;
    }

    private static void leaveVr(LocalPlayer p, ApeState s) {
        s.vr = false;
        s.lift = 0;
        reset();
        p.refreshDimensions();
        p.setPos(p.position());
    }

    static double reach(ApeState s) {
        return s.monster ? 1.45 : 1.12;
    }

    // ------------------------------------------------------------------ held by the monster

    private static boolean holdStill(LocalPlayer p, ApeState s) {
        if (s.heldBy < 0) return false;
        if (!(p.level().getEntity(s.heldBy) instanceof Player m)) return false;
        Vec3 look = Vec3.directionFromRotation(0, m.getYRot());
        double shake = Math.sin(p.tickCount * 1.9) * 0.05;
        Vec3 at = new Vec3(m.getX(), m.getBoundingBox().minY + 0.55, m.getZ()).add(look.scale(0.95)).add(shake, Math.abs(shake), -shake);
        // The held body is centred on the grip whatever the headset height is.
        p.setPos(at.x, at.y - (s.vr ? s.lift : 0), at.z);
        p.setDeltaMovement(Vec3.ZERO);
        written = velocity = Vec3.ZERO;
        p.resetFallDistance();
        return true;
    }

    // ------------------------------------------------------------------ keyboard

    /** Sneak + jump: both hands slam down and you fly where you look. */
    private static void launch(LocalPlayer p, ApeState s) {
        if (!p.input.jumping || !p.input.shiftKeyDown || launchCooldown > 0 || s.missing == 3) return;
        if (!p.onGround() && !p.onClimbable()) return;
        double power = (s.monster ? 1.0 : 1.25) * (s.missing == 0 ? 1 : 0.6);
        Vec3 look = p.getLookAngle();
        p.setDeltaMovement(look.x * power, Math.max(0.35, look.y * power + 0.42), look.z * power);
        p.setOnGround(false);
        launchCooldown = 14;
        p.level().playSound(p, p.getX(), p.getY(), p.getZ(), GillaCraft.SLAP, SoundSource.PLAYERS, 0.9F, 0.8F);
    }

    public static void afterVanillaTravel(LocalPlayer p) {
        ApeState s = ApeState.peek(p);
        if (s.vr || !p.horizontalCollision || !p.onClimbable()) return;
        Vec3 v = p.getDeltaMovement();
        // Walls are the way to lose the monster: it climbs badly. So does anyone missing an arm.
        double max = s.monster ? 0.085 : s.missing != 0 ? 0.10 : 0.23;
        if (v.y > max && launchCooldown == 0) p.setDeltaMovement(v.x, max, v.z);
        else if (!s.monster && s.missing == 0 && v.y > 0.1 && launchCooldown == 0) p.setDeltaMovement(v.x, max, v.z);
    }

    // ------------------------------------------------------------------ VR body

    /** Moves the hitbox under the headset without moving the room; whatever is blocked pushes the room back instead. */
    private static void followHead(LocalPlayer p, ApeState s, Vive.Pose pose) {
        float lift = (float) (pose.head().y - p.getY()) - s.bodyLength();
        if (!s.vr) {
            s.vr = true;
            s.lift = lift;
            p.refreshDimensions();
            p.setBoundingBox(((EntityAccess) p).gilla$box());
        } else if (Math.abs(lift - s.lift) > 1e-4) {
            double want = lift - s.lift, got = collide(p, new Vec3(0, want, 0)).y;
            s.lift = lift;
            p.setPos(p.getX(), p.getY() + got - want, p.getZ());
        }
        climbOut(p);
        Vec3 want = new Vec3(pose.head().x - p.getX(), 0, pose.head().z - p.getZ());
        Vec3 got = collide(p, want), rest = got.subtract(want);
        if (rest.horizontalDistanceSqr() > 1e-8) p.setPos(p.getX() + rest.x, p.getY(), p.getZ() + rest.z);
        p.setPosRaw(p.getX() + got.x - rest.x, p.getY(), p.getZ() + got.z - rest.z);
        p.setBoundingBox(((EntityAccess) p).gilla$box());
    }

    /** Vanilla collision ignores blocks you are already inside, so a buried body would stay buried. Lift it to the nearest free spot. */
    private static void climbOut(LocalPlayer p) {
        AABB box = p.getBoundingBox().deflate(0.01);
        if (p.level().noCollision(p, box)) return;
        for (double up = 0.05; up <= 2; up += 0.05) if (p.level().noCollision(p, box.move(0, up, 0))) {
            p.setPos(p.getX(), p.getY() + up, p.getZ());
            return;
        }
    }

    private static Vec3 collide(LocalPlayer p, Vec3 d) {
        boolean ground = p.onGround();
        p.setOnGround(false); // no automatic step-up: gorillas use their hands
        Vec3 got = ((EntityAccess) p).gilla$collide(d);
        p.setOnGround(ground);
        return got;
    }

    /** Uses setPos rather than Entity.move because Vivecraft shifts the room with it whatever the movement setting is. */
    private static Vec3 shove(LocalPlayer p, Vec3 d) {
        if (d.lengthSqr() < 1e-12) return Vec3.ZERO;
        Vec3 got = collide(p, d);
        p.setPos(p.getX() + got.x, p.getY() + got.y, p.getZ() + got.z);
        return got;
    }

    // ------------------------------------------------------------------ VR arms

    private static Vec3 clampArm(Vec3 hand, Vec3 head, double reach, double longest) {
        Vec3 d = hand.subtract(head).scale(reach);
        return head.add(d.length() > longest ? d.normalize().scale(longest) : d);
    }

    private static void swing(LocalPlayer p, ApeState s, Vive.Pose pose, boolean wet) {
        double longest = s.monster ? 1.75 : 1.3, reach = reach(s);
        // The room may have been shifted since the pose was taken; the body is always centred under the head.
        Vec3 head = new Vec3(p.getX(), p.getY() + s.lift + s.bodyLength(), p.getZ());
        Vec3 shift = head.subtract(pose.head());
        MAIN.raw = clampArm(pose.main().add(shift), head, reach, longest);
        OFF.raw = clampArm(pose.off().add(shift), head, reach, longest);
        if (!running || MAIN.at == null) {
            MAIN.at = MAIN.raw;
            OFF.at = OFF.raw;
            MAIN.touching = OFF.touching = false;
            velocity = p.getDeltaMovement();
            written = velocity;
            Arrays.fill(history, Vec3.ZERO);
            running = true;
        }

        Vec3 dm = p.getDeltaMovement(), fell = Vec3.ZERO;
        if (wet) velocity = dm;
        else {
            if (written != null) velocity = velocity.add(dm.subtract(written)); // knockback and explosions
            velocity = velocity.add(0, -GRAVITY, 0);
            fell = shove(p, velocity);
            boolean floor = velocity.y < 0 && fell.y > velocity.y + 1e-7;
            velocity = new Vec3(blocked(velocity.x, fell.x), blocked(velocity.y, fell.y), blocked(velocity.z, fell.z));
            p.setOnGround(floor);
            if (floor && !MAIN.touching && !OFF.touching) {
                float slip = p.level().getBlockState(net.minecraft.core.BlockPos.containing(p.getX(), p.getBoundingBox().minY - 0.1, p.getZ())).getBlock().getFriction();
                double keep = slip > 0.9F ? 0.98 : 0.55;
                velocity = velocity.multiply(keep, 1, keep);
            }
        }
        HumanoidArm mainArm = pose.leftHanded() ? HumanoidArm.LEFT : HumanoidArm.RIGHT;
        boolean useMain = s.has(mainArm), useOff = s.has(mainArm.getOpposite());
        MAIN.raw = MAIN.raw.add(fell);
        OFF.raw = OFF.raw.add(fell);

        boolean wasMain = MAIN.touching, wasOff = OFF.touching;
        Vec3 pullMain = pull(p, MAIN, useMain), pullOff = pull(p, OFF, useOff);
        boolean both = (MAIN.touching || wasMain) && (OFF.touching || wasOff);
        Vec3 body = pullMain.add(pullOff).scale(both ? 0.5 : 1);
        if (MAIN.touching || OFF.touching) velocity = Vec3.ZERO;
        if (body.length() > longest) body = body.normalize().scale(longest); // tracking glitch, not an arm
        Vec3 moved = shove(p, body);
        MAIN.raw = MAIN.raw.add(moved);
        OFF.raw = OFF.raw.add(moved);

        settle(p, MAIN, useMain, !both, head.add(fell).add(moved));
        settle(p, OFF, useOff, !both, head.add(fell).add(moved));

        historyIndex = (historyIndex + 1) % HISTORY;
        history[historyIndex] = fell.add(moved);
        if (MAIN.touching || OFF.touching) {
            Vec3 avg = Vec3.ZERO;
            for (Vec3 h : history) avg = avg.add(h.scale(1.0 / HISTORY));
            if (avg.length() > THROW_MIN) {
                double boost = both ? 1.45 : 1.2, top = (s.monster ? 8.2 : both ? 11 : 8.5) * DT;
                velocity = avg.length() * boost > top ? avg.normalize().scale(top) : avg.scale(boost);
            }
            p.resetFallDistance();
        }
        slap(p, MAIN, wasMain, true);
        slap(p, OFF, wasOff, false);

        p.setDeltaMovement(velocity);
        written = velocity;
        ((EntityAccess) p).gilla$touchBlocks(); // portals, plates, tripwire
    }

    private static double blocked(double want, double got) {
        return Math.abs(want - got) > 1e-6 ? 0 : want;
    }

    private static void slap(LocalPlayer p, Hand h, boolean before, boolean main) {
        if (!h.touching || before) return;
        float hard = (float) Mth.clamp(velocity.length() * 2.2 + 0.25, 0.25, 1);
        p.level().playSound(p, h.at.x, h.at.y, h.at.z, GillaCraft.SLAP, SoundSource.PLAYERS, hard * 0.7F, 0.9F + p.getRandom().nextFloat() * 0.2F);
        Vive.buzz(main, 0.03F, hard);
    }

    /** First pass: how far the body has to go so this hand stays where it is planted. */
    private static Vec3 pull(LocalPlayer p, Hand h, boolean usable) {
        boolean was = h.touching;
        h.touching = false;
        if (!usable) { h.at = h.raw; return Vec3.ZERO; }
        Vec3 hit = sweep(p, h.at, h.raw.subtract(h.at).add(0, -2 * GRAVITY, 0), true);
        if (hit == null) return Vec3.ZERO;
        h.touching = true;
        return (was ? h.at : hit).subtract(h.raw);
    }

    /** Second pass, after the body moved: where the hand really ends up, and whether it has been left behind. */
    private static void settle(LocalPlayer p, Hand h, boolean usable, boolean single, Vec3 head) {
        if (!usable) return;
        Vec3 hit = sweep(p, h.at, h.raw.subtract(h.at), single);
        h.at = hit != null ? hit : h.raw;
        h.touching |= hit != null;
        if (h.touching && h.at.distanceTo(h.raw) > UNSTICK
                && p.level().clip(new ClipContext(head, h.raw, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p)).getType() == HitResult.Type.MISS) {
            h.at = h.raw;
            h.touching = false;
        }
    }

    /** @return where a hand ends up if it touches something on the way, or null if the path is clear */
    private static Vec3 sweep(LocalPlayer p, Vec3 from, Vec3 move, boolean single) {
        Hit first = cast(p, from, move);
        if (first == null) return null;
        Vec3 rest = from.add(move).subtract(first.at);
        Vec3 slide = rest.subtract(first.normal.scale(rest.dot(first.normal))).scale(first.slippery ? 0.9 : single ? SLIDE_ONE : SLIDE_TWO);
        Hit second = cast(p, first.at, slide);
        return second != null ? second.at : first.at.add(slide);
    }

    private record Hit(Vec3 at, Vec3 normal, boolean slippery) {}

    private static Hit cast(LocalPlayer p, Vec3 from, Vec3 move) {
        AABB path = new AABB(from, from.add(move)).inflate(HAND + 0.02);
        double best = Double.MAX_VALUE;
        Vec3 normal = null;
        boolean inside = false;
        for (VoxelShape shape : p.level().getBlockCollisions(null, path)) for (AABB box : shape.toAabbs()) {
            AABB fat = box.inflate(HAND * 0.995);
            double enter = -1, exit = 1;
            Vec3 n = null;
            boolean miss = false;
            for (int axis = 0; axis < 3 && !miss; axis++) {
                net.minecraft.core.Direction.Axis a = net.minecraft.core.Direction.Axis.VALUES[axis];
                double o = from.get(a), d = move.get(a), lo = fat.min(a), hi = fat.max(a);
                if (Math.abs(d) < 1e-9) { miss = o <= lo || o >= hi; continue; }
                double t0 = ((d > 0 ? lo : hi) - o) / d, t1 = ((d > 0 ? hi : lo) - o) / d;
                if (t0 > enter) { enter = t0; n = Vec3.ZERO.with(a, d > 0 ? -1 : 1); }
                exit = Math.min(exit, t1);
            }
            if (miss || enter >= exit || enter > 1) continue;
            boolean in = fat.contains(from);
            double t = in ? 0 : enter;
            if (t < 0 || t >= best) continue;
            best = t;
            inside = in;
            normal = in ? nearestFace(fat, from) : n;
        }
        if (normal == null) return null;
        Vec3 at = inside ? from : from.add(move.scale(best)).add(normal.scale(HAND * 0.005));
        var ground = p.level().getBlockState(net.minecraft.core.BlockPos.containing(at.subtract(normal.scale(HAND + 0.05))));
        return new Hit(at, normal, ground.getBlock().getFriction() > 0.9F);
    }

    private static Vec3 nearestFace(AABB b, Vec3 p) {
        double[] d = {p.x - b.minX, b.maxX - p.x, p.y - b.minY, b.maxY - p.y, p.z - b.minZ, b.maxZ - p.z};
        int k = 0;
        for (int i = 1; i < 6; i++) if (d[i] < d[k]) k = i;
        double sign = k % 2 == 0 ? -1 : 1;
        return k < 2 ? new Vec3(sign, 0, 0) : k < 4 ? new Vec3(0, sign, 0) : new Vec3(0, 0, sign);
    }

    // ------------------------------------------------------------------ telling everyone else

    private static void publish(LocalPlayer p, ApeState s, Vive.Pose pose, double reach) {
        Vec3 o = p.position();
        Vec3 head = new Vec3(p.getX(), p.getY() + s.lift + s.bodyLength(), p.getZ());
        Vec3 main = MAIN.at != null ? MAIN.at : head.add(pose.main().subtract(pose.head()).scale(reach));
        Vec3 off = OFF.at != null && MAIN.at != null ? OFF.at : head.add(pose.off().subtract(pose.head()).scale(reach));
        s.head.set(head.subtract(o).toVector3f());
        (pose.leftHanded() ? s.left : s.right).set(main.subtract(o).toVector3f());
        (pose.leftHanded() ? s.right : s.left).set(off.subtract(o).toVector3f());
        (pose.leftHanded() ? s.leftRot : s.rightRot).set(pose.mainRot());
        (pose.leftHanded() ? s.rightRot : s.leftRot).set(pose.offRot());
        ClientPlayNetworking.send(new Net.Hands(p.getId(), s.lift, s.head, s.left, s.right, s.leftRot, s.rightRot));
    }
}
