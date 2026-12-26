package dev.misha.gillacraft;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

/** What has to survive a restart: chosen colours and where things were built. */
final class WorldData extends SavedData {
    private static final Factory<WorldData> FACTORY = new Factory<>(WorldData::new, WorldData::load, null);

    final Map<UUID, Integer> colors = new HashMap<>();
    boolean auto = true, backroomsBuilt;
    BlockPos maze, cave;

    static WorldData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY, "gillacraft");
    }

    void setAuto(boolean on) {
        auto = on;
        setDirty();
    }

    private static WorldData load(CompoundTag tag, HolderLookup.Provider registries) {
        WorldData d = new WorldData();
        CompoundTag colors = tag.getCompound("colors");
        for (String key : colors.getAllKeys()) d.colors.put(UUID.fromString(key), colors.getInt(key));
        d.auto = tag.getBoolean("auto");
        d.backroomsBuilt = tag.getBoolean("backrooms");
        if (tag.contains("maze")) d.maze = BlockPos.of(tag.getLong("maze"));
        if (tag.contains("cave")) d.cave = BlockPos.of(tag.getLong("cave"));
        return d;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        CompoundTag c = new CompoundTag();
        colors.forEach((id, rgb) -> c.putInt(id.toString(), rgb));
        tag.put("colors", c);
        tag.putBoolean("auto", auto);
        tag.putBoolean("backrooms", backroomsBuilt);
        if (maze != null) tag.putLong("maze", maze.asLong());
        if (cave != null) tag.putLong("cave", cave.asLong());
        return tag;
    }
}
