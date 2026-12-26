package dev.misha.gillacraft;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Everything about a player that vanilla doesn't know. The server owns it; clients hold a synced copy. */
public final class ApeState {
    public static final Map<UUID, ApeState> SERVER = new ConcurrentHashMap<>();
    public static final Map<UUID, ApeState> CLIENT = new ConcurrentHashMap<>();
    public static final ApeState DEFAULT = new ApeState();

    public static final int LEFT = 1, RIGHT = 2;

    public int color = 0xD9782D;
    /** False until the player has answered the colour screen. */
    public boolean ready;
    public boolean monster;
    /** Torn apart: the body is now loose parts, so the player itself is not drawn. */
    public boolean gibbed;
    /** Bit set of {@link #LEFT} / {@link #RIGHT} arms that were ripped off. */
    public int missing;
    public int bleed;
    /** Entity id of whoever is holding this player, or -1. */
    public int heldBy = -1;

    // --- VR only ---
    public boolean vr;
    /** How far the hitbox floats above the entity position, so the body hangs from the headset. */
    public float lift;
    /** Offsets from the entity position. */
    public final Vector3f head = new Vector3f(), left = new Vector3f(), right = new Vector3f();
    public final Quaternionf leftRot = new Quaternionf(), rightRot = new Quaternionf();

    // --- server bookkeeping ---
    int holdTicks, grabImmunity;
    long nextNoise, nextTalk;

    public static ApeState of(Player player) {
        return (player.level().isClientSide ? CLIENT : SERVER).computeIfAbsent(player.getUUID(), id -> new ApeState());
    }

    /** Lookup that never creates an entry, for hot paths and half-constructed players. */
    public static ApeState peek(Player player) {
        if (player.level() == null || player.getUUID() == null) return DEFAULT;
        return (player.level().isClientSide ? CLIENT : SERVER).getOrDefault(player.getUUID(), DEFAULT);
    }

    public static int bit(HumanoidArm arm) {
        return arm == HumanoidArm.LEFT ? LEFT : RIGHT;
    }

    public boolean has(HumanoidArm arm) {
        return (missing & bit(arm)) == 0;
    }

    /** Distance from the headset down to the bottom of the body. */
    public float bodyLength() {
        return monster ? 1.25F : 0.78F;
    }
}
