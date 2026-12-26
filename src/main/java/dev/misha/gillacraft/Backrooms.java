package dev.misha.gillacraft;

import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ButtonBlock;
import net.minecraft.world.level.block.FaceAttachedHorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.phys.AABB;

/** Where night kills end up. Five minutes alone, then it comes down too. The lift is the way out. */
final class Backrooms {
    private Backrooms() {}

    private static final int CELLS = 10, CELL = 7, SPAN = CELLS * CELL, FLOOR = 32, HEIGHT = 4;
    private static final int GRACE = 20 * 60 * 5, LIFT_RIDE = 20 * 10, LIFT_OPEN = 20 * 12;

    // The lift stands in the last cell, doors facing north into the room.
    private static final int LX = SPAN - 4, LZ = SPAN - 3;
    private static final BlockPos PANEL = new BlockPos(LX - 2, FLOOR + 2, LZ - 2), BUTTON = PANEL.north();
    private static final AABB CAR = new AABB(LX - 1, FLOOR + 1, LZ - 1, LX + 2, FLOOR + 4, LZ + 2);

    private static int grace = -1, lift = -1;
    private static boolean open;

    static void reset() {
        grace = lift = -1;
        open = false;
    }

    static int ticksLeft(ServerPlayer p) {
        return p.level().dimension() == GillaCraft.BACKROOMS ? Math.max(grace, 0) : -1;
    }

    static void enter(ServerPlayer p) {
        ServerLevel level = p.server.getLevel(GillaCraft.BACKROOMS);
        if (level == null) return;
        build(p.server, level);
        if (survivors(level).isEmpty()) grace = GRACE;
        place(p, level, 0, CELLS / 2);
        p.sendSystemMessage(Component.translatable("gillacraft.rooms.enter").withStyle(ChatFormatting.YELLOW));
    }

    /** Random cell with x index in [from, to). */
    private static void place(ServerPlayer p, ServerLevel level, int from, int to) {
        int cx = from + level.random.nextInt(to - from), cz = level.random.nextInt(CELLS - 2);
        p.teleportTo(level, cx * CELL + CELL / 2 + 1, FLOOR + 1, cz * CELL + CELL / 2 + 1, level.random.nextFloat() * 360, 0);
    }

    static void leave(ServerPlayer p) {
        ServerLevel home = p.server.overworld();
        BlockPos bed = p.getRespawnDimension() == Level.OVERWORLD ? p.getRespawnPosition() : null;
        Round.dropNear(p, home, (bed != null ? bed : home.getSharedSpawnPos()).getCenter(), 3);
    }

    private static List<ServerPlayer> survivors(ServerLevel level) {
        return level.getPlayers(p -> p.isAlive() && !p.isSpectator() && !ApeState.of(p).monster);
    }

    static boolean pressed(Player player, Level level, BlockPos pos) {
        if (level.dimension() != GillaCraft.BACKROOMS || !pos.equals(BUTTON)) return false;
        if (level instanceof ServerLevel s && lift < 0 && !open) {
            lift = LIFT_RIDE;
            s.playSound(null, BUTTON, GillaCraft.ELEVATOR_HUM, SoundSource.BLOCKS, 1.5F, 1);
            player.displayClientMessage(Component.translatable("gillacraft.rooms.lift"), true);
        }
        return true;
    }

    static void tick(MinecraftServer server, ServerPlayer monster) {
        ServerLevel level = server.getLevel(GillaCraft.BACKROOMS);
        if (level == null || level.players().isEmpty()) {
            if (open && level != null) doors(level, false);
            grace = lift = -1;
            return;
        }
        List<ServerPlayer> trapped = survivors(level);
        if (grace > 0 && --grace == 0) {
            if (monster != null && !trapped.isEmpty()) {
                place(monster, level, CELLS / 2, CELLS);
                for (ServerPlayer p : trapped) p.sendSystemMessage(Component.translatable("gillacraft.rooms.hunt").withStyle(ChatFormatting.DARK_RED));
                level.playSound(null, monster.blockPosition(), GillaCraft.SCREAM, SoundSource.HOSTILE, 8, 0.8F);
            }
        }
        if (monster != null && monster.level() == level && trapped.isEmpty()) leave(monster);
        if (lift < 0) return;
        if (--lift % 50 == 0 && !open) level.playSound(null, BUTTON, GillaCraft.ELEVATOR_HUM, SoundSource.BLOCKS, 1.5F, 1);
        if (lift >= 0) return;
        if (!open) {
            doors(level, true);
            lift = LIFT_OPEN;
            level.playSound(null, BUTTON, GillaCraft.ELEVATOR_DING, SoundSource.BLOCKS, 2, 1);
        } else {
            doors(level, false);
            for (ServerPlayer p : trapped) if (CAR.intersects(p.getBoundingBox())) {
                leave(p);
                p.sendSystemMessage(Component.translatable("gillacraft.rooms.escape").withStyle(ChatFormatting.GREEN));
            }
        }
    }

    private static void doors(ServerLevel level, boolean opened) {
        open = opened;
        for (int dx = -1; dx <= 1; dx++) for (int h = 1; h <= 3; h++)
            level.setBlock(new BlockPos(LX + dx, FLOOR + h, LZ - 2), (opened ? Blocks.AIR : Blocks.IRON_BARS).defaultBlockState(), Block.UPDATE_ALL);
    }

    private static void build(MinecraftServer server, ServerLevel level) {
        WorldData data = WorldData.get(server);
        if (data.backroomsBuilt) return;
        RandomSource random = level.random;
        int[][] maze = Sites.carveMaze(CELLS, 0.42, random);
        BlockState wall = GillaCraft.WALLPAPER.defaultBlockState(), panel = GillaCraft.ELEVATOR.defaultBlockState();
        int flags = Block.UPDATE_CLIENTS;
        for (int x = 0; x <= SPAN; x++) for (int z = 0; z <= SPAN; z++) {
            level.setBlock(new BlockPos(x, FLOOR, z), GillaCraft.CARPET.defaultBlockState(), flags);
            boolean lamp = x % CELL == 3 && z % CELL == 3 && random.nextInt(8) > 0 || x % CELL == 4 && z % CELL == 3 && random.nextInt(3) > 0;
            level.setBlock(new BlockPos(x, FLOOR + HEIGHT + 1, z), (lamp ? GillaCraft.CEILING_LIGHT : GillaCraft.CEILING).defaultBlockState(), flags);
            boolean car = x >= LX - 2 && z >= LZ - 2 && x <= LX + 2 && z <= LZ + 2;
            boolean solid = car
                ? (x == LX - 2 || x == LX + 2 || z == LZ + 2)
                : Sites.isWall(maze, CELL, x, z);
            boolean edge = x == 0 || z == 0 || x == SPAN || z == SPAN;
            if (!solid && !edge) continue;
            for (int h = 1; h <= HEIGHT; h++) {
                boolean gem = !car && !edge && random.nextInt(260) == 0;
                level.setBlock(new BlockPos(x, FLOOR + h, z), gem ? Blocks.DIAMOND_ORE.defaultBlockState() : car ? panel : wall, flags);
            }
        }
        for (int dx = -1; dx <= 1; dx++) {
            level.setBlock(new BlockPos(LX + dx, FLOOR + 4, LZ - 2), panel, flags);
            for (int dz = -1; dz <= 1; dz++) level.setBlock(new BlockPos(LX + dx, FLOOR + 4, LZ + dz), dx == 0 && dz == 0 ? GillaCraft.CEILING_LIGHT.defaultBlockState() : panel, flags);
        }
        // Keep the approach to the lift clear whatever the maze did there.
        for (int x = LX - 2; x <= LX + 2; x++) for (int z = LZ - 4; z <= LZ - 3; z++) for (int h = 1; h <= HEIGHT; h++)
            level.setBlock(new BlockPos(x, FLOOR + h, z), Blocks.AIR.defaultBlockState(), flags);
        doors(level, false);
        level.setBlock(BUTTON, Blocks.POLISHED_BLACKSTONE_BUTTON.defaultBlockState()
            .setValue(FaceAttachedHorizontalDirectionalBlock.FACE, AttachFace.WALL)
            .setValue(ButtonBlock.FACING, Direction.NORTH), Block.UPDATE_ALL);
        data.backroomsBuilt = true;
        data.setDirty();
    }
}
