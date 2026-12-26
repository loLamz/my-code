package dev.misha.gillacraft;

import java.util.function.Function;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;

public final class GillaCraft implements ModInitializer {
    public static final String ID = "gillacraft";

    public static final ResourceKey<Level> BACKROOMS = ResourceKey.create(Registries.DIMENSION, id("backrooms"));
    public static final ResourceKey<DamageType> ARM = damage("arm"), HEAD = damage("head"), TORN = damage("torn"), BLED = damage("bled");

    public static final Block WALLPAPER = block("backrooms_wallpaper", SoundType.WOOL, 0);
    public static final Block CARPET = block("backrooms_carpet", SoundType.WOOL, 0);
    public static final Block CEILING = block("backrooms_ceiling", SoundType.WOOL, 0);
    public static final Block CEILING_LIGHT = block("backrooms_light", SoundType.GLASS, 15);
    public static final Block ELEVATOR = block("elevator_panel", SoundType.METAL, 0);

    public static final SoundEvent IDLE = sound("listener_idle"), SCREAM = sound("listener_scream"), RIP = sound("rip"),
        SQUELCH = sound("squelch"), DRIP = sound("drip"), HEARTBEAT = sound("heartbeat"), SLAP = sound("slap"),
        ELEVATOR_HUM = sound("elevator_hum"), ELEVATOR_DING = sound("elevator_ding");

    public static final EntityType<BodyPart> BODY_PART = Registry.register(BuiltInRegistries.ENTITY_TYPE, id("body_part"),
        EntityType.Builder.<BodyPart>of(BodyPart::new, MobCategory.MISC).sized(0.45F, 0.35F).clientTrackingRange(6).updateInterval(2).noSave().build("body_part"));

    public static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(ID, path);
    }

    private static ResourceKey<DamageType> damage(String path) {
        return ResourceKey.create(Registries.DAMAGE_TYPE, id(path));
    }

    private static SoundEvent sound(String path) {
        return Registry.register(BuiltInRegistries.SOUND_EVENT, id(path), SoundEvent.createVariableRangeEvent(id(path)));
    }

    /** Backrooms blocks can't be broken, otherwise the exit is just "dig". */
    private static Block block(String path, SoundType sound, int light) {
        Function<BlockBehaviour.Properties, Block> make = Block::new;
        Block block = Registry.register(BuiltInRegistries.BLOCK, id(path),
            make.apply(BlockBehaviour.Properties.of().strength(-1, 3600000).noLootTable().sound(sound).lightLevel(s -> light)));
        Registry.register(BuiltInRegistries.ITEM, id(path), new BlockItem(block, new Item.Properties()));
        return block;
    }

    @Override
    public void onInitialize() {
        Net.register();
        Round.register();
        CommandRegistrationCallback.EVENT.register((dispatcher, access, env) -> Commands.register(dispatcher));
    }
}
