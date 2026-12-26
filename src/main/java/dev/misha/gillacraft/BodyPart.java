package dev.misha.gillacraft;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** A piece of somebody. Falls, rolls, can be picked up, thrown, and (for arms) stuck back on. */
public final class BodyPart extends Entity {
    public enum Kind { ARM_LEFT, ARM_RIGHT, HEAD, HEADLESS, UPPER, LOWER, HEART, MOB }

    private static final int LIFETIME = 20 * 60 * 8;
    private static final EntityDataAccessor<Byte> KIND = SynchedEntityData.defineId(BodyPart.class, EntityDataSerializers.BYTE);
    private static final EntityDataAccessor<Byte> MISSING = SynchedEntityData.defineId(BodyPart.class, EntityDataSerializers.BYTE);
    private static final EntityDataAccessor<Integer> COLOR = SynchedEntityData.defineId(BodyPart.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> CARRIER = SynchedEntityData.defineId(BodyPart.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<String> MOB = SynchedEntityData.defineId(BodyPart.class, EntityDataSerializers.STRING);

    /** Client: rolling angle, and the vanilla mob drawn for {@link Kind#MOB}. */
    public float roll, rollOld;
    public Entity mobModel;

    public BodyPart(EntityType<? extends BodyPart> type, Level level) {
        super(type, level);
    }

    static BodyPart spawn(ServerLevel level, Vec3 pos, Kind kind, int color, int missing, float yaw, Vec3 velocity) {
        BodyPart part = new BodyPart(GillaCraft.BODY_PART, level);
        part.entityData.set(KIND, (byte) kind.ordinal());
        part.entityData.set(COLOR, color);
        part.entityData.set(MISSING, (byte) missing);
        part.moveTo(pos.x, pos.y, pos.z, yaw, 0);
        part.setDeltaMovement(velocity);
        level.addFreshEntity(part);
        return part;
    }

    static void spawnMob(ServerLevel level, Entity mob) {
        BodyPart part = new BodyPart(GillaCraft.BODY_PART, level);
        part.entityData.set(KIND, (byte) Kind.MOB.ordinal());
        part.entityData.set(MOB, BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()).toString());
        part.moveTo(mob.getX(), mob.getY() + 0.1, mob.getZ(), mob.getYRot(), 0);
        level.addFreshEntity(part);
    }

    public Kind kind() { return Kind.values()[entityData.get(KIND)]; }
    public int color() { return entityData.get(COLOR); }
    public int missingArms() { return entityData.get(MISSING); }
    public String mob() { return entityData.get(MOB); }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(KIND, (byte) 0).define(MISSING, (byte) 0).define(COLOR, 0xFFFFFF).define(CARRIER, -1).define(MOB, "");
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (KIND.equals(key)) refreshDimensions();
    }

    @Override
    public EntityDimensions getDimensions(Pose pose) {
        return switch (kind()) {
            case MOB, HEADLESS, UPPER -> EntityDimensions.fixed(0.8F, 0.5F);
            case HEART -> EntityDimensions.fixed(0.25F, 0.2F);
            default -> super.getDimensions(pose);
        };
    }

    @Override
    public void tick() {
        super.tick();
        rollOld = roll;
        Entity carrier = entityData.get(CARRIER) < 0 ? null : level().getEntity(entityData.get(CARRIER));
        if (carrier instanceof Player player && player.isAlive()) {
            Vec3 at = handOf(player);
            setDeltaMovement(at.subtract(position()));
            setPos(at);
            setYRot(player.getYRot());
            if (!level().isClientSide && player.isShiftKeyDown()) release(player);
            return;
        }
        if (!level().isClientSide) {
            if (carrier != null || entityData.get(CARRIER) >= 0) entityData.set(CARRIER, -1);
            if (tickCount > LIFETIME) discard();
        }
        Vec3 v = getDeltaMovement().add(0, -0.045, 0);
        double fall = v.y;
        setDeltaMovement(v);
        move(MoverType.SELF, v);
        v = getDeltaMovement();
        boolean landed = onGround();
        if (landed && fall < -0.2) {
            v = new Vec3(v.x, -fall * 0.28, v.z);
            level().playSound(null, blockPosition(), GillaCraft.SQUELCH, SoundSource.NEUTRAL, 0.6F, 0.9F + random.nextFloat() * 0.3F);
        }
        double drag = landed ? 0.72 : 0.98;
        setDeltaMovement(v.x * drag, v.y * 0.98, v.z * drag);
        roll += (float) (v.horizontalDistance() * 170);
    }

    private static Vec3 handOf(Player player) {
        ApeState s = ApeState.peek(player);
        boolean right = player.getMainArm() == HumanoidArm.RIGHT;
        if (s.vr) return player.position().add(new Vec3(right ? s.right : s.left)).add(0, -0.15, 0);
        Vec3 look = Vec3.directionFromRotation(0, player.getYRot());
        double side = right ? 0.35 : -0.35;
        return player.position().add(look.scale(0.6)).add(-look.z * side, player.getEyeHeight() * 0.55, look.x * side);
    }

    @Override
    public InteractionResult interact(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND || ApeState.peek(player).monster) return InteractionResult.PASS;
        if (level().isClientSide) return InteractionResult.SUCCESS;
        if (entityData.get(CARRIER) == player.getId()) release(player);
        else if (carriedBy(player) == null) {
            entityData.set(CARRIER, player.getId());
            level().playSound(null, blockPosition(), GillaCraft.SQUELCH, SoundSource.PLAYERS, 0.7F, 1);
        }
        return InteractionResult.SUCCESS;
    }

    private void release(Player player) {
        entityData.set(CARRIER, -1);
        // VR throws keep the hand's own speed; on a keyboard a throw follows the view.
        if (!ApeState.peek(player).vr) setDeltaMovement(player.getLookAngle().scale(0.55).add(0, 0.12, 0));
    }

    static BodyPart carriedBy(Player player) {
        for (BodyPart part : player.level().getEntitiesOfClass(BodyPart.class, player.getBoundingBox().inflate(3)))
            if (part.entityData.get(CARRIER) == player.getId()) return part;
        return null;
    }

    @Override public boolean isPickable() { return !isRemoved(); }
    @Override protected void readAdditionalSaveData(CompoundTag tag) {}
    @Override protected void addAdditionalSaveData(CompoundTag tag) {}
}
