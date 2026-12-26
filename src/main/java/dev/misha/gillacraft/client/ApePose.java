package dev.misha.gillacraft.client;

import dev.misha.gillacraft.ApeState;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

/**
 * Where a player's head and hands are, in world space, sampled once per tick and blended while drawing.
 * VR players send the real thing. For everyone else this invents a knuckle walk: each hand stays planted until the
 * body has left it behind, then swings to the next spot, one hand at a time.
 */
final class ApePose {
    static final Map<UUID, ApePose> ALL = new ConcurrentHashMap<>();

    static final class Arm {
        Vec3 now, before;
        final Quaternionf rot = new Quaternionf(), rotBefore = new Quaternionf();
        Vec3 from, plant;
        int step;

        Vec3 at(float partial) { return before.lerp(now, partial); }
    }

    final Arm left = new Arm(), right = new Arm();
    Vec3 head, headBefore;
    float lean, leanBefore, talk, talkBefore;
    private boolean lastStepLeft;

    static ApePose of(Player p) {
        ApePose pose = ALL.computeIfAbsent(p.getUUID(), id -> new ApePose());
        if (pose.head == null) pose.tick(p);
        return pose;
    }

    static void tickAll(ClientLevel level) {
        for (Iterator<UUID> it = ALL.keySet().iterator(); it.hasNext(); ) if (level.getPlayerByUUID(it.next()) == null) it.remove();
        for (Player p : level.players()) of(p).tick(p);
    }

    /** Longest the arm mesh can stretch. */
    static double armLength(ApeState s) {
        return s.monster ? 1.72 : 1.0;
    }

    private void tick(Player p) {
        ApeState s = ApeState.peek(p);
        boolean first = head == null;
        headBefore = head;
        leanBefore = lean;
        talkBefore = talk;
        talk *= 0.72F;
        Vec3 v = p.position().subtract(p.xo, p.yo, p.zo);
        if (s.vr) {
            head = p.position().add(new Vec3(s.head));
            set(left, p.position().add(new Vec3(s.left)));
            set(right, p.position().add(new Vec3(s.right)));
            left.rotBefore.set(left.rot);
            right.rotBefore.set(right.rot);
            left.rot.set(s.leftRot);
            right.rot.set(s.rightRot);
        } else {
            head = p.getEyePosition();
            animate(p, s, v);
        }
        lean += ((float) Mth.clamp(v.horizontalDistance() * 90, 0, 38) - lean) * 0.3F;
        if (first || headBefore.distanceToSqr(head) > 16) { // teleported
            headBefore = head;
            left.before = left.now;
            right.before = right.now;
        }
    }

    private static void set(Arm a, Vec3 to) {
        a.before = a.now == null ? to : a.now;
        a.now = to;
    }

    private void animate(Player p, ApeState s, Vec3 v) {
        double size = s.monster ? 1.6 : 1;
        Vec3 fwd = Vec3.directionFromRotation(0, p.yBodyRot), out = new Vec3(fwd.z, 0, -fwd.x); // out = the player's left
        double feet = p.getBoundingBox().minY;
        Vec3 chest = new Vec3(p.getX(), feet + 0.72 * size, p.getZ());
        for (int i = 0; i < 2; i++) {
            boolean isLeft = i == 0;
            Arm a = isLeft ? left : right, other = isLeft ? right : left;
            Vec3 side = out.scale(isLeft ? 1 : -1), goal;
            double phase = p.tickCount * 0.9 + (isLeft ? 0 : Math.PI);
            if (a.now == null) a.now = a.before = chest.add(side.scale(0.4 * size));
            Player prey = holding(p);
            if (s.heldBy >= 0) {                                    // flailing
                goal = chest.add(side.scale(0.45)).add(0, 0.35 + Math.sin(phase * 1.7) * 0.3, 0).add(fwd.scale(Math.cos(phase * 1.3) * 0.3));
            } else if (prey != null) {                              // both hands round the prey
                goal = prey.getBoundingBox().getCenter().add(side.scale(0.3)).add(0, 0.08, 0);
            } else if (isLeft == (p.getMainArm() == HumanoidArm.LEFT) && p.swinging) {
                float t = Mth.sin(p.getAttackAnim(1) * Mth.PI);
                goal = p.getEyePosition().add(p.getLookAngle().scale(0.45 + 0.55 * t * size)).add(side.scale(0.2)).add(0, -0.2, 0);
            } else if (!p.onGround() && touchingWall(p)) {          // hand over hand up the wall
                double cycle = Math.sin(p.getY() * 5.5 / size + (isLeft ? 0 : Math.PI));
                Vec3 from = chest.add(side.scale(0.25 * size)).add(0, 0.2 + 0.32 * size * cycle, 0);
                goal = clip(p, from, from.add(fwd.scale(0.8 * size)));
            } else if (!p.onGround()) {                             // airborne: arms trail behind the motion
                goal = chest.add(side.scale(0.5 * size)).add(0, 0.1 + Mth.clamp(-v.y * 0.9, -0.45, 0.5), 0).add(fwd.scale(0.25)).subtract(v.scale(0.5));
            } else {
                Vec3 rest = new Vec3(p.getX(), feet, p.getZ()).add(side.scale(0.33 * size)).add(fwd.scale(0.22 * size)).add(v.x * 4, 0, v.z * 4);
                rest = clip(p, rest.add(0, 0.6, 0), rest.add(0, -0.7, 0)).add(0, 0.16 * size, 0);
                if (a.plant == null) a.plant = rest;
                double gone = a.plant.distanceTo(rest);
                if (a.step > 0) {
                    float t = 1 - --a.step / 4F;
                    goal = a.from.lerp(rest, t).add(0, Math.sin(t * Math.PI) * 0.2 * size, 0);
                    if (a.step == 0) a.plant = rest;
                } else {
                    goal = a.plant;
                    boolean myTurn = other.step == 0 && lastStepLeft != isLeft || gone > 0.8 * size;
                    if (gone > 0.26 * size && myTurn) {
                        a.from = a.now;
                        a.step = 4;
                        lastStepLeft = isLeft;
                    } else if (gone > 0.2 * size && other.step == 0 && v.lengthSqr() < 1e-4) lastStepLeft = !isLeft;
                }
                set(a, goal);
                continue;
            }
            a.plant = null;
            a.step = 0;
            set(a, a.now.lerp(goal, 0.55));
        }
    }

    private static Player holding(Player p) {
        if (!ApeState.peek(p).monster) return null;
        for (Player other : p.level().players()) if (ApeState.peek(other).heldBy == p.getId()) return other;
        return null;
    }

    private static boolean touchingWall(Player p) {
        AABB b = p.getBoundingBox();
        return !p.level().noCollision(p, b.inflate(0.12, -0.05, 0.12));
    }

    private static Vec3 clip(Player p, Vec3 from, Vec3 to) {
        HitResult hit = p.level().clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p));
        return hit.getLocation();
    }
}
