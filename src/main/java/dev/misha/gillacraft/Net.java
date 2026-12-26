package dev.misha.gillacraft;

import java.util.UUID;
import java.util.function.Function;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

public final class Net {
    private Net() {}

    private static <T extends CustomPacketPayload> CustomPacketPayload.Type<T> id(String path) {
        return new CustomPacketPayload.Type<>(GillaCraft.id(path));
    }

    private static <T extends CustomPacketPayload> StreamCodec<RegistryFriendlyByteBuf, T> codec(
            java.util.function.BiConsumer<T, RegistryFriendlyByteBuf> write, Function<RegistryFriendlyByteBuf, T> read) {
        return StreamCodec.of((buf, value) -> write.accept(value, buf), read::apply);
    }

    /** Server asks the client to show the colour screen. */
    public record OpenPicker(int color) implements CustomPacketPayload {
        public static final Type<OpenPicker> TYPE = id("open_picker");
        static final StreamCodec<RegistryFriendlyByteBuf, OpenPicker> CODEC =
            codec((p, b) -> b.writeInt(p.color), b -> new OpenPicker(b.readInt()));
        @Override public Type<OpenPicker> type() { return TYPE; }
    }

    public record PickColor(int color) implements CustomPacketPayload {
        public static final Type<PickColor> TYPE = id("pick_color");
        static final StreamCodec<RegistryFriendlyByteBuf, PickColor> CODEC =
            codec((p, b) -> b.writeInt(p.color), b -> new PickColor(b.readInt()));
        @Override public Type<PickColor> type() { return TYPE; }
    }

    public record State(UUID player, int color, boolean monster, boolean gibbed, int missing, int bleed, int heldBy)
            implements CustomPacketPayload {
        public static final Type<State> TYPE = id("state");
        static final StreamCodec<RegistryFriendlyByteBuf, State> CODEC = codec((p, b) -> {
            b.writeUUID(p.player);
            b.writeInt(p.color);
            b.writeBoolean(p.monster);
            b.writeBoolean(p.gibbed);
            b.writeByte(p.missing);
            b.writeVarInt(p.bleed);
            b.writeInt(p.heldBy);
        }, b -> new State(b.readUUID(), b.readInt(), b.readBoolean(), b.readBoolean(), b.readByte(), b.readVarInt(), b.readInt()));
        @Override public Type<State> type() { return TYPE; }

        static State of(UUID id, ApeState s) {
            return new State(id, s.color, s.monster, s.gibbed, s.missing, s.bleed, s.heldBy);
        }

        public void applyTo(ApeState s) {
            s.color = color;
            s.monster = monster;
            s.gibbed = gibbed;
            s.missing = missing;
            s.bleed = bleed;
            s.heldBy = heldBy;
        }
    }

    /** VR head and hands relative to the player position. Sent up every tick, then relayed to everyone watching. */
    public record Hands(int entity, float lift, Vector3f head, Vector3f left, Vector3f right, Quaternionf leftRot, Quaternionf rightRot)
            implements CustomPacketPayload {
        public static final Type<Hands> TYPE = id("hands");
        static final StreamCodec<RegistryFriendlyByteBuf, Hands> CODEC = codec((p, b) -> {
            b.writeVarInt(p.entity);
            b.writeFloat(p.lift);
            b.writeVector3f(p.head);
            b.writeVector3f(p.left);
            b.writeVector3f(p.right);
            b.writeQuaternion(p.leftRot);
            b.writeQuaternion(p.rightRot);
        }, b -> new Hands(b.readVarInt(), b.readFloat(), b.readVector3f(), b.readVector3f(), b.readVector3f(), b.readQuaternion(), b.readQuaternion()));
        @Override public Type<Hands> type() { return TYPE; }

        /** Rejects NaN and absurd reach before any of it touches a hitbox. */
        boolean sane() {
            return Float.isFinite(lift) && Math.abs(lift) < 4 && ok(head) && ok(left) && ok(right) && leftRot.isFinite() && rightRot.isFinite();
        }

        private static boolean ok(Vector3f v) {
            return v.isFinite() && v.lengthSquared() < 64;
        }

        public void applyTo(ApeState s) {
            s.vr = true;
            s.lift = lift;
            s.head.set(head);
            s.left.set(left);
            s.right.set(right);
            s.leftRot.set(leftRot);
            s.rightRot.set(rightRot);
        }
    }

    public record Grab(int target) implements CustomPacketPayload {
        public static final Type<Grab> TYPE = id("grab");
        static final StreamCodec<RegistryFriendlyByteBuf, Grab> CODEC =
            codec((p, b) -> b.writeVarInt(p.target), b -> new Grab(b.readVarInt()));
        @Override public Type<Grab> type() { return TYPE; }
    }

    /** What the monster does with whoever it is holding. */
    public record Rip(int kind) implements CustomPacketPayload {
        public static final int ARM = 0, HEAD = 1, TEAR = 2, DROP = 3;
        public static final Type<Rip> TYPE = id("rip");
        static final StreamCodec<RegistryFriendlyByteBuf, Rip> CODEC =
            codec((p, b) -> b.writeByte(p.kind), b -> new Rip(b.readByte()));
        @Override public Type<Rip> type() { return TYPE; }
    }

    public record Struggle() implements CustomPacketPayload {
        public static final Type<Struggle> TYPE = id("struggle");
        static final StreamCodec<RegistryFriendlyByteBuf, Struggle> CODEC = StreamCodec.unit(new Struggle());
        @Override public Type<Struggle> type() { return TYPE; }
    }

    public record Gore(Vec3 pos, Vec3 dir, int amount) implements CustomPacketPayload {
        public static final Type<Gore> TYPE = id("gore");
        static final StreamCodec<RegistryFriendlyByteBuf, Gore> CODEC = codec((p, b) -> {
            b.writeVec3(p.pos);
            b.writeVec3(p.dir);
            b.writeVarInt(p.amount);
        }, b -> new Gore(b.readVec3(), b.readVec3(), b.readVarInt()));
        @Override public Type<Gore> type() { return TYPE; }
    }

    /** Only ever sent to the monster: something made a sound over there. */
    public record Noise(Vec3 pos, float loudness) implements CustomPacketPayload {
        public static final Type<Noise> TYPE = id("noise");
        static final StreamCodec<RegistryFriendlyByteBuf, Noise> CODEC = codec((p, b) -> {
            b.writeVec3(p.pos);
            b.writeFloat(p.loudness);
        }, b -> new Noise(b.readVec3(), b.readFloat()));
        @Override public Type<Noise> type() { return TYPE; }
    }

    /** Opens a player's mouth while they talk. */
    public record Talk(int entity, float level) implements CustomPacketPayload {
        public static final Type<Talk> TYPE = id("talk");
        static final StreamCodec<RegistryFriendlyByteBuf, Talk> CODEC = codec((p, b) -> {
            b.writeVarInt(p.entity);
            b.writeFloat(p.level);
        }, b -> new Talk(b.readVarInt(), b.readFloat()));
        @Override public Type<Talk> type() { return TYPE; }
    }

    /** @param monsterDistance blocks, or -1 when it isn't in this dimension
     *  @param roomTicks ticks until the monster is let into the Backrooms, or -1 outside them */
    public record Hud(boolean running, int monsterDistance, int roomTicks) implements CustomPacketPayload {
        public static final Type<Hud> TYPE = id("hud");
        static final StreamCodec<RegistryFriendlyByteBuf, Hud> CODEC = codec((p, b) -> {
            b.writeBoolean(p.running);
            b.writeInt(p.monsterDistance);
            b.writeInt(p.roomTicks);
        }, b -> new Hud(b.readBoolean(), b.readInt(), b.readInt()));
        @Override public Type<Hud> type() { return TYPE; }
    }

    static void register() {
        var down = PayloadTypeRegistry.playS2C();
        down.register(OpenPicker.TYPE, OpenPicker.CODEC);
        down.register(State.TYPE, State.CODEC);
        down.register(Hands.TYPE, Hands.CODEC);
        down.register(Gore.TYPE, Gore.CODEC);
        down.register(Noise.TYPE, Noise.CODEC);
        down.register(Talk.TYPE, Talk.CODEC);
        down.register(Hud.TYPE, Hud.CODEC);
        var up = PayloadTypeRegistry.playC2S();
        up.register(PickColor.TYPE, PickColor.CODEC);
        up.register(Hands.TYPE, Hands.CODEC);
        up.register(Grab.TYPE, Grab.CODEC);
        up.register(Rip.TYPE, Rip.CODEC);
        up.register(Struggle.TYPE, Struggle.CODEC);

        ServerPlayNetworking.registerGlobalReceiver(PickColor.TYPE, (p, ctx) -> Round.colorPicked(ctx.player(), p.color & 0xFFFFFF));
        ServerPlayNetworking.registerGlobalReceiver(Hands.TYPE, (p, ctx) -> {
            if (!p.sane()) return;
            ServerPlayer player = ctx.player();
            p.applyTo(ApeState.of(player));
            Hands relay = new Hands(player.getId(), p.lift, p.head, p.left, p.right, p.leftRot, p.rightRot);
            for (ServerPlayer watcher : PlayerLookup.tracking(player)) ServerPlayNetworking.send(watcher, relay);
        });
        ServerPlayNetworking.registerGlobalReceiver(Grab.TYPE, (p, ctx) -> {
            if (ctx.player().level().getEntity(p.target) instanceof ServerPlayer victim) Round.grab(ctx.player(), victim);
        });
        ServerPlayNetworking.registerGlobalReceiver(Rip.TYPE, (p, ctx) -> Round.rip(ctx.player(), p.kind));
        ServerPlayNetworking.registerGlobalReceiver(Struggle.TYPE, (p, ctx) -> Round.struggle(ctx.player()));
    }

    static void sync(ServerPlayer player) {
        State state = State.of(player.getUUID(), ApeState.of(player));
        for (ServerPlayer other : PlayerLookup.all(player.server)) ServerPlayNetworking.send(other, state);
    }

    static void gore(ServerLevel level, Vec3 pos, Vec3 dir, int amount) {
        Gore packet = new Gore(pos, dir, amount);
        for (ServerPlayer p : PlayerLookup.around(level, pos, 64)) ServerPlayNetworking.send(p, packet);
    }
}
