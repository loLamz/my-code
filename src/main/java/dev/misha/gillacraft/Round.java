package dev.misha.gillacraft;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/** The game itself: who is the monster, what it is holding, who hears what. Server thread only. */
public final class Round {
    private Round() {}

    private enum Phase { WAITING, COUNTDOWN, RUNNING }

    private static final int COUNTDOWN = 20 * 30, HOLD = 20 * 7, IMMUNITY = 20 * 4, BLEED = 20 * 25;
    private static final double GRAB_REACH = 4.5;

    private static Phase phase = Phase.WAITING;
    private static int timer;
    private static UUID monsterId, lastMonster;
    private static int nextIdleSound;
    /** Killed at night: these wake up in the Backrooms instead of at spawn. */
    private static final Set<UUID> sentDown = new HashSet<>();

    static void register() {
        ServerLifecycleEvents.SERVER_STARTING.register(server -> reset());
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> reset());
        ServerTickEvents.END_SERVER_TICK.register(Round::tick);
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> joined(handler.player, server));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            ServerPlayer p = handler.player;
            for (ServerPlayer v : PlayerLookup.all(server)) if (ApeState.of(v).heldBy == p.getId()) release(v);
            if (p.getUUID().equals(monsterId)) stop(server, Component.translatable("gillacraft.round.monster_left"));
            ApeState.SERVER.remove(p.getUUID());
        });
        ServerPlayerEvents.AFTER_RESPAWN.register((before, after, alive) -> {
            ApeState s = ApeState.of(after);
            s.missing = s.bleed = 0;
            s.gibbed = false;
            s.heldBy = -1;
            applyBody(after);
            Net.sync(after);
            if (sentDown.remove(after.getUUID())) Backrooms.enter(after);
        });
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) ->
            !(entity instanceof Player) || !source.is(DamageTypeTags.IS_FALL));
        ServerLivingEntityEvents.AFTER_DEATH.register(Round::died);
        AttackEntityCallback.EVENT.register((player, level, hand, target, hit) -> {
            if (!ApeState.peek(player).monster || !(target instanceof Player victim)) return InteractionResult.PASS;
            if (player instanceof ServerPlayer m && victim instanceof ServerPlayer v) grab(m, v);
            return InteractionResult.SUCCESS; // the monster never just punches a player, it grabs them
        });
        UseEntityCallback.EVENT.register((player, level, hand, target, hit) ->
            hand == InteractionHand.MAIN_HAND && target instanceof Player hurt ? reattach(player, hurt) : InteractionResult.PASS);
        UseBlockCallback.EVENT.register((player, level, hand, hit) ->
            Backrooms.pressed(player, level, hit.getBlockPos()) ? InteractionResult.SUCCESS : InteractionResult.PASS);
        PlayerBlockBreakEvents.AFTER.register((level, player, pos, state, be) -> {
            if (player instanceof ServerPlayer p) noise(p, 0.3F, false);
        });
    }

    private static void reset() {
        phase = Phase.WAITING;
        monsterId = lastMonster = null;
        sentDown.clear();
        ApeState.SERVER.clear();
        Backrooms.reset();
    }

    // ------------------------------------------------------------------ joining

    private static void joined(ServerPlayer player, MinecraftServer server) {
        ApeState s = ApeState.of(player);
        s.color = WorldData.get(server).colors.getOrDefault(player.getUUID(), s.color);
        applyBody(player);
        for (ServerPlayer other : PlayerLookup.all(server))
            ServerPlayNetworking.send(player, Net.State.of(other.getUUID(), ApeState.of(other)));
        Net.sync(player);
        ServerPlayNetworking.send(player, new Net.OpenPicker(s.color));
    }

    static void colorPicked(ServerPlayer player, int rgb) {
        ApeState s = ApeState.of(player);
        s.color = rgb;
        s.ready = true;
        WorldData data = WorldData.get(player.server);
        data.colors.put(player.getUUID(), rgb);
        data.setDirty();
        Net.sync(player);
    }

    private static void modify(ServerPlayer p, Holder<Attribute> attribute, String name, double amount, Operation op, boolean on) {
        var instance = p.getAttribute(attribute);
        if (instance == null) return;
        instance.removeModifier(GillaCraft.id(name));
        // Transient, so a crash or removing the mod never leaves a player with monster health.
        if (on) instance.addTransientModifier(new AttributeModifier(GillaCraft.id(name), amount, op));
    }

    private static void applyBody(ServerPlayer p) {
        boolean m = ApeState.of(p).monster;
        modify(p, Attributes.JUMP_STRENGTH, "ape_jump", 0.14, Operation.ADD_VALUE, true);
        modify(p, Attributes.MOVEMENT_SPEED, "ape_speed", m ? 0.38 : 0.18, Operation.ADD_MULTIPLIED_BASE, true);
        modify(p, Attributes.MAX_HEALTH, "monster_health", 80, Operation.ADD_VALUE, m);
        modify(p, Attributes.ATTACK_DAMAGE, "monster_damage", 14, Operation.ADD_VALUE, m);
        modify(p, Attributes.KNOCKBACK_RESISTANCE, "monster_weight", 0.8, Operation.ADD_VALUE, m);
        modify(p, Attributes.ENTITY_INTERACTION_RANGE, "monster_reach", 1, Operation.ADD_VALUE, m);
        if (p.getHealth() > p.getMaxHealth()) p.setHealth(p.getMaxHealth());
        p.refreshDimensions();
    }

    // ------------------------------------------------------------------ rounds

    private static List<ServerPlayer> candidates(MinecraftServer server) {
        List<ServerPlayer> out = new ArrayList<>();
        for (ServerPlayer p : PlayerLookup.all(server))
            if (ApeState.of(p).ready && p.isAlive() && !p.isSpectator()) out.add(p);
        return out;
    }

    static ServerPlayer monster(MinecraftServer server) {
        return monsterId == null ? null : server.getPlayerList().getPlayer(monsterId);
    }

    public static boolean isRunning() {
        return phase == Phase.RUNNING;
    }

    private static void say(MinecraftServer server, String key, Object... args) {
        server.getPlayerList().broadcastSystemMessage(Component.translatable(key, args).withStyle(ChatFormatting.DARK_RED), false);
    }

    /** @param chosen who to turn, or null for a random player */
    static boolean start(MinecraftServer server, ServerPlayer chosen) {
        List<ServerPlayer> pool = candidates(server);
        if (chosen == null) {
            if (pool.isEmpty()) return false;
            if (pool.size() > 1) pool.removeIf(p -> p.getUUID().equals(lastMonster));
            chosen = pool.get(server.overworld().random.nextInt(pool.size()));
        }
        if (phase == Phase.RUNNING) stop(server, null);
        Sites.build(server);

        ServerPlayer m = chosen;
        monsterId = lastMonster = m.getUUID();
        phase = Phase.RUNNING;
        ApeState s = ApeState.of(m);
        s.monster = true;
        s.missing = s.bleed = 0;
        applyBody(m);
        m.setHealth(m.getMaxHealth());
        m.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, MobEffectInstance.INFINITE_DURATION, 0, false, false));
        Net.sync(m);

        ServerPlayer prey = null;
        for (ServerPlayer p : PlayerLookup.all(server)) if (p != m && p.level().dimension() == Level.OVERWORLD) prey = p;
        if (prey != null) dropNear(m, server.overworld(), prey.position(), 65);

        m.connection.send(new ClientboundSetSubtitleTextPacket(Component.translatable("gillacraft.you.hint")));
        m.connection.send(new ClientboundSetTitleTextPacket(Component.translatable("gillacraft.you").withStyle(ChatFormatting.DARK_RED)));
        say(server, "gillacraft.round.start");
        return true;
    }

    static void stop(MinecraftServer server, Component why) {
        ServerPlayer m = monster(server);
        if (m != null) {
            ApeState s = ApeState.of(m);
            s.monster = false;
            m.removeEffect(MobEffects.NIGHT_VISION);
            applyBody(m);
            Net.sync(m);
            if (m.level().dimension() == GillaCraft.BACKROOMS && m.isAlive()) Backrooms.leave(m);
        }
        for (ServerPlayer p : PlayerLookup.all(server)) if (ApeState.of(p).heldBy >= 0) release(p);
        monsterId = null;
        phase = Phase.WAITING;
        if (why != null) server.getPlayerList().broadcastSystemMessage(why.copy().withStyle(ChatFormatting.DARK_RED), false);
    }

    /** Puts a player on the surface about {@code distance} blocks from {@code from}. */
    static void dropNear(ServerPlayer p, ServerLevel level, Vec3 from, double distance) {
        for (int attempt = 0; attempt < 12; attempt++) {
            double a = level.random.nextDouble() * Math.PI * 2;
            int x = (int) (from.x + Math.cos(a) * distance), z = (int) (from.z + Math.sin(a) * distance);
            level.getChunk(x >> 4, z >> 4);
            BlockPos top = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, new BlockPos(x, 0, z));
            if (attempt < 11 && !level.getFluidState(top.below()).isEmpty()) continue;
            p.teleportTo(level, x + 0.5, top.getY(), z + 0.5, p.getYRot(), 0);
            return;
        }
    }

    private static void tick(MinecraftServer server) {
        List<ServerPlayer> players = List.copyOf(PlayerLookup.all(server));
        switch (phase) {
            case WAITING -> {
                if (WorldData.get(server).auto && candidates(server).size() >= 2) {
                    phase = Phase.COUNTDOWN;
                    timer = COUNTDOWN;
                    Sites.build(server);
                    say(server, "gillacraft.round.soon");
                }
            }
            case COUNTDOWN -> {
                if (candidates(server).size() < 2) phase = Phase.WAITING;
                else if (--timer <= 0) start(server, null);
                else if (timer <= 100 && timer % 20 == 0)
                    server.getPlayerList().broadcastSystemMessage(Component.literal(timer / 20 + "...").withStyle(ChatFormatting.DARK_RED), true);
            }
            case RUNNING -> {}
        }
        ServerPlayer m = monster(server);
        for (ServerPlayer p : players) tickPlayer(p, m);
        Backrooms.tick(server, m);

        if (server.getTickCount() % 10 == 0) for (ServerPlayer p : players) {
            boolean near = m != null && m != p && m.level() == p.level();
            ServerPlayNetworking.send(p, new Net.Hud(m != null, near ? (int) m.distanceTo(p) : -1, Backrooms.ticksLeft(p)));
        }
        if (m != null && m.isAlive() && --nextIdleSound <= 0) {
            nextIdleSound = 90 + m.getRandom().nextInt(110);
            m.level().playSound(null, m.getX(), m.getY(), m.getZ(), GillaCraft.IDLE, SoundSource.HOSTILE, 2.6F, 0.9F + m.getRandom().nextFloat() * 0.2F);
        }
    }

    private static void tickPlayer(ServerPlayer p, ServerPlayer m) {
        ApeState s = ApeState.of(p);
        if (s.grabImmunity > 0) s.grabImmunity--;
        if (s.bleed > 0 && p.isAlive()) {
            if (--s.bleed % 60 == 0) p.hurt(source(p, GillaCraft.BLED, m), 1);
            if (s.bleed == 0) Net.sync(p);
        }
        if (s.heldBy >= 0 && (m == null || !m.isAlive() || m.level() != p.level() || !p.isAlive() || --s.holdTicks <= 0)) release(p);
        if (!s.monster && p.getDeltaMovement().horizontalDistance() > 0.6) noise(p, 0.25F, false);
    }

    // ------------------------------------------------------------------ hearing

    /** @param loudness 0 to 1; a shout carries about 64 blocks, a whisper about 14 */
    static void noise(ServerPlayer p, float loudness, boolean voice) {
        ApeState s = ApeState.of(p);
        long now = p.server.getTickCount();
        if (voice && now >= s.nextTalk) {
            s.nextTalk = now + 2;
            Net.Talk talk = new Net.Talk(p.getId(), loudness);
            for (ServerPlayer w : PlayerLookup.tracking(p)) ServerPlayNetworking.send(w, talk);
        }
        ServerPlayer m = monster(p.server);
        if (m == null || m == p || m.level() != p.level() || !p.isAlive() || now < s.nextNoise) return;
        double distance = m.distanceTo(p), range = 8 + loudness * 56;
        if (distance > range) return;
        s.nextNoise = now + 6;
        // The further away it is, the vaguer the direction.
        double blur = distance * 0.09;
        Vec3 at = p.getBoundingBox().getCenter().add((p.getRandom().nextDouble() - 0.5) * blur, 0, (p.getRandom().nextDouble() - 0.5) * blur);
        ServerPlayNetworking.send(m, new Net.Noise(at, loudness));
    }

    // ------------------------------------------------------------------ grabbing and tearing

    static ServerPlayer heldBy(ServerPlayer m) {
        for (ServerPlayer p : PlayerLookup.all(m.server)) if (ApeState.of(p).heldBy == m.getId()) return p;
        return null;
    }

    static void grab(ServerPlayer m, ServerPlayer v) {
        ApeState s = ApeState.of(v);
        if (m == v || !ApeState.of(m).monster || !m.isAlive() || !v.isAlive() || v.isCreative() || v.isSpectator()) return;
        if (s.heldBy >= 0 || s.grabImmunity > 0 || heldBy(m) != null) return;
        if (v.getBoundingBox().distanceToSqr(m.getEyePosition()) > GRAB_REACH * GRAB_REACH || !m.hasLineOfSight(v)) return;
        v.stopRiding();
        s.heldBy = m.getId();
        s.holdTicks = HOLD;
        Net.sync(v);
        m.level().playSound(null, m, GillaCraft.SCREAM, SoundSource.HOSTILE, 2.2F, 0.95F + m.getRandom().nextFloat() * 0.1F);
    }

    static void struggle(ServerPlayer v) {
        ApeState s = ApeState.of(v);
        if (s.heldBy >= 0) s.holdTicks -= 4;
    }

    private static void release(ServerPlayer v) {
        ApeState s = ApeState.of(v);
        s.heldBy = -1;
        s.grabImmunity = IMMUNITY;
        Net.sync(v);
    }

    static void rip(ServerPlayer m, int kind) {
        ServerPlayer v = ApeState.of(m).monster ? heldBy(m) : null;
        if (v == null) return;
        ApeState s = ApeState.of(v);
        // A beat between catching someone and hurting them: that's when they get to scream.
        if (kind != Net.Rip.DROP && HOLD - s.holdTicks < 15) return;
        ServerLevel level = v.serverLevel();
        Vec3 at = v.getBoundingBox().getCenter();
        Vec3 side = Vec3.directionFromRotation(0, m.getYRot() + 90);
        switch (kind) {
            case Net.Rip.ARM -> {
                boolean left = s.missing == ApeState.RIGHT || s.missing == 0 && v.getRandom().nextBoolean();
                s.missing |= left ? ApeState.LEFT : ApeState.RIGHT;
                s.bleed = BLEED;
                Vec3 out = side.scale(left ? -1 : 1);
                BodyPart.spawn(level, at.add(out.scale(0.4)), left ? BodyPart.Kind.ARM_LEFT : BodyPart.Kind.ARM_RIGHT, s.color, 0, v.getYRot(), out.scale(0.22).add(0, 0.2, 0));
                burst(level, at.add(out.scale(0.25)), out, 45);
                release(v);
                v.setDeltaMovement(m.getLookAngle().multiply(1, 0, 1).normalize().scale(0.7).add(0, 0.4, 0));
                v.hurtMarked = true;
                if (s.missing == (ApeState.LEFT | ApeState.RIGHT)) kill(v, m, GillaCraft.ARM);
                else v.hurt(source(v, GillaCraft.ARM, m), 7);
            }
            case Net.Rip.HEAD -> {
                s.gibbed = true;
                release(v);
                BodyPart.spawn(level, at.add(0, 0.5, 0), BodyPart.Kind.HEAD, s.color, 0, v.getYRot(), side.scale(0.12).add(0, 0.5, 0));
                BodyPart.spawn(level, at, BodyPart.Kind.HEADLESS, s.color, s.missing, v.getYRot(), Vec3.ZERO);
                burst(level, at.add(0, 0.4, 0), new Vec3(0, 1.4, 0), 90);
                kill(v, m, GillaCraft.HEAD);
            }
            case Net.Rip.TEAR -> {
                s.gibbed = true;
                release(v);
                BodyPart.spawn(level, at.add(side.scale(0.3)).add(0, 0.2, 0), BodyPart.Kind.UPPER, s.color, s.missing, v.getYRot(), side.scale(0.24).add(0, 0.2, 0));
                BodyPart.spawn(level, at.subtract(side.scale(0.3)), BodyPart.Kind.LOWER, s.color, 0, v.getYRot(), side.scale(-0.24).add(0, 0.15, 0));
                BodyPart.spawn(level, at, BodyPart.Kind.HEART, 0xFFFFFF, 0, 0, new Vec3(0, 0.25, 0));
                burst(level, at, side, 90);
                burst(level, at, side.scale(-1), 90);
                kill(v, m, GillaCraft.TORN);
            }
            case Net.Rip.DROP -> release(v);
            default -> {}
        }
    }

    private static void burst(ServerLevel level, Vec3 at, Vec3 dir, int amount) {
        Net.gore(level, at, dir, amount);
        level.playSound(null, at.x, at.y, at.z, GillaCraft.RIP, SoundSource.HOSTILE, 1.6F, 0.9F + level.random.nextFloat() * 0.2F);
    }

    private static DamageSource source(ServerPlayer v, ResourceKey<DamageType> type, ServerPlayer by) {
        return by == null ? v.damageSources().source(type) : v.damageSources().source(type, by);
    }

    private static void kill(ServerPlayer v, ServerPlayer m, ResourceKey<DamageType> type) {
        Net.sync(v);
        v.invulnerableTime = 0;
        v.hurt(source(v, type, m), Float.MAX_VALUE);
    }

    private static void died(LivingEntity dead, DamageSource source) {
        if (!(dead.level() instanceof ServerLevel level)) return;
        boolean byMonster = source.getEntity() instanceof ServerPlayer k && ApeState.of(k).monster;
        if (dead instanceof ServerPlayer p) {
            if (p.getUUID().equals(monsterId)) {
                burst(level, p.getBoundingBox().getCenter(), new Vec3(0, 1, 0), 120);
                stop(p.server, Component.translatable("gillacraft.round.killed", source.getEntity() == null ? Component.literal("?") : source.getEntity().getDisplayName()));
            } else if (byMonster && level.dimension() == Level.OVERWORLD && level.isNight()) sentDown.add(p.getUUID());
        } else if (byMonster) {
            BodyPart.spawnMob(level, dead);
            Vec3 at = dead.getBoundingBox().getCenter();
            if (dead instanceof Villager || level.random.nextInt(3) == 0)
                BodyPart.spawn(level, at, BodyPart.Kind.HEART, 0xFFFFFF, 0, 0, new Vec3(0.1, 0.3, 0.05));
            burst(level, at, new Vec3(0, 0.6, 0), 80);
            dead.discard();
        }
    }

    /** Toy Story surgery: hold somebody's arm, use it on somebody who needs one. */
    private static InteractionResult reattach(Player player, Player hurt) {
        BodyPart part = BodyPart.carriedBy(player);
        if (part == null) return InteractionResult.PASS;
        int bit = switch (part.kind()) { case ARM_LEFT -> ApeState.LEFT; case ARM_RIGHT -> ApeState.RIGHT; default -> 0; };
        ApeState s = ApeState.of(hurt);
        if ((s.missing & bit) == 0) return InteractionResult.PASS;
        if (hurt instanceof ServerPlayer patient) {
            part.discard();
            s.missing &= ~bit;
            s.bleed = 0;
            patient.heal(4);
            Net.sync(patient);
            patient.level().playSound(null, patient, GillaCraft.SQUELCH, SoundSource.PLAYERS, 1, 0.8F);
        }
        return InteractionResult.SUCCESS;
    }
}
