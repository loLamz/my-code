package dev.misha.gillacraft;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/** The hedge maze with the axes and the lantern cave. Built once per world, the first time a round is coming. */
final class Sites {
    private Sites() {}

    private static final int QUIET = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
    static final int CELLS = 11, CELL = 4, SPAN = CELLS * CELL + 1, WALL = 5;

    static void build(MinecraftServer server) {
        WorldData data = WorldData.get(server);
        if (data.maze != null) return;
        ServerLevel level = server.overworld();
        BlockPos spawn = level.getSharedSpawnPos();
        double angle = 0;
        double best = Double.MAX_VALUE;
        int mazeY = 0;
        // Flattest dry spot around spawn wins.
        for (int i = 0; i < 8; i++) {
            double a = i * Math.PI / 4;
            int cx = center(spawn.getX(), Math.cos(a)), cz = center(spawn.getZ(), Math.sin(a));
            int lo = 999, hi = -999, sum = 0, wet = 0;
            for (int sx = -1; sx <= 1; sx++) for (int sz = -1; sz <= 1; sz++) {
                int h = height(level, cx + sx * SPAN / 2, cz + sz * SPAN / 2);
                lo = Math.min(lo, h); hi = Math.max(hi, h); sum += h;
                if (!level.getFluidState(new BlockPos(cx + sx * SPAN / 2, h - 1, cz + sz * SPAN / 2)).isEmpty()) wet++;
            }
            double score = hi - lo + wet * 12;
            if (score < best) { best = score; angle = a; mazeY = Math.max(sum / 9, level.getSeaLevel() + 1); }
        }
        BlockPos maze = new BlockPos(center(spawn.getX(), Math.cos(angle)), mazeY, center(spawn.getZ(), Math.sin(angle)));
        maze(level, maze, level.random);
        double other = angle + Math.PI * 0.75;
        int x = spawn.getX() + (int) (Math.cos(other) * 60), z = spawn.getZ() + (int) (Math.sin(other) * 60);
        BlockPos cave = new BlockPos(x, height(level, x, z), z);
        cave(level, cave, other, level.random);

        data.maze = maze;
        data.cave = cave;
        data.setDirty();
        server.getPlayerList().broadcastSystemMessage(Component.translatable("gillacraft.sites",
            maze.getX() + ", " + maze.getZ(), cave.getX() + ", " + cave.getZ()).withStyle(ChatFormatting.GRAY), false);
    }

    private static int center(int spawn, double dir) {
        return spawn + (int) Math.round(dir * 75);
    }

    private static int height(ServerLevel level, int x, int z) {
        level.getChunk(x >> 4, z >> 4);
        return level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
    }

    /** Depth-first maze: open[x][z] has bit 1 for "east side open", bit 2 for "south side open". */
    static int[][] carveMaze(int n, double extra, RandomSource random) {
        int[][] open = new int[n][n];
        boolean[][] seen = new boolean[n][n];
        ArrayDeque<int[]> stack = new ArrayDeque<>();
        stack.push(new int[] {0, 0});
        seen[0][0] = true;
        while (!stack.isEmpty()) {
            int[] c = stack.peek();
            List<int[]> next = new ArrayList<>();
            for (int[] d : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                int x = c[0] + d[0], z = c[1] + d[1];
                if (x >= 0 && z >= 0 && x < n && z < n && !seen[x][z]) next.add(new int[] {x, z});
            }
            if (next.isEmpty()) { stack.pop(); continue; }
            int[] to = next.get(random.nextInt(next.size()));
            seen[to[0]][to[1]] = true;
            if (to[0] != c[0]) open[Math.min(to[0], c[0])][c[1]] |= 1;
            else open[c[0]][Math.min(to[1], c[1])] |= 2;
            stack.push(to);
        }
        for (int x = 0; x < n; x++) for (int z = 0; z < n; z++) {
            if (x < n - 1 && random.nextDouble() < extra) open[x][z] |= 1;
            if (z < n - 1 && random.nextDouble() < extra) open[x][z] |= 2;
        }
        return open;
    }

    static boolean isWall(int[][] open, int cell, int x, int z) {
        int n = open.length;
        boolean onX = x % cell == 0, onZ = z % cell == 0;
        if (!onX && !onZ) return false;
        if (onX && onZ || x == 0 || z == 0 || x == n * cell || z == n * cell) return true;
        return onX ? (open[x / cell - 1][z / cell] & 1) == 0 : (open[x / cell][z / cell - 1] & 2) == 0;
    }

    private static void maze(ServerLevel level, BlockPos center, RandomSource random) {
        int[][] open = carveMaze(CELLS, 0.10, random);
        int x0 = center.getX() - SPAN / 2, z0 = center.getZ() - SPAN / 2, y = center.getY(), mid = CELLS / 2;
        // Room in the middle, with a way in from every side it touches.
        for (int x = mid - 1; x <= mid + 1; x++) for (int z = mid - 1; z <= mid + 1; z++) {
            if (x < mid + 1) open[x][z] |= 1;
            if (z < mid + 1) open[x][z] |= 2;
        }
        BlockState hedge = Blocks.DARK_OAK_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true);
        BlockState hedge2 = Blocks.AZALEA_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true);
        for (int dx = -3; dx <= SPAN + 2; dx++) for (int dz = -3; dz <= SPAN + 2; dz++) {
            boolean inside = dx >= 0 && dz >= 0 && dx < SPAN && dz < SPAN;
            BlockPos base = new BlockPos(x0 + dx, y - 1, z0 + dz);
            level.getChunk(base);
            for (int top = Math.max(level.getHeight(Heightmap.Types.WORLD_SURFACE, base.getX(), base.getZ()), y + 9); top >= y; top--)
                level.setBlock(base.atY(top), Blocks.AIR.defaultBlockState(), QUIET);
            for (int down = 1; down < 24 && !level.getBlockState(base.below(down)).isSolidRender(level, base.below(down)); down++)
                level.setBlock(base.below(down), Blocks.DIRT.defaultBlockState(), QUIET);
            float r = random.nextFloat();
            level.setBlock(base, (r < 0.45F ? Blocks.PODZOL : r < 0.7F ? Blocks.COARSE_DIRT : r < 0.85F ? Blocks.MOSS_BLOCK : Blocks.GRASS_BLOCK).defaultBlockState(), QUIET);
            if (!inside) continue;
            int door = SPAN / 2;
            boolean gate = (dz == 0 || dz == SPAN - 1) && Math.abs(dx - door) <= 1;
            // The middle room swallows its own inner corner posts.
            boolean room = dx > (mid - 1) * CELL && dx < (mid + 2) * CELL && dz > (mid - 1) * CELL && dz < (mid + 2) * CELL;
            if (isWall(open, CELL, dx, dz) && !gate && !room)
                for (int h = 1; h <= WALL; h++) level.setBlock(base.above(h), random.nextInt(9) == 0 ? hedge2 : hedge, QUIET);
            level.setBlock(base.above(WALL + 4), Blocks.BARRIER.defaultBlockState(), QUIET);
            // Barrier skirt so the only way in is through a gate.
            if (dx == 0 || dz == 0 || dx == SPAN - 1 || dz == SPAN - 1)
                for (int h = WALL + 1; h < WALL + 4; h++) level.setBlock(base.above(h), Blocks.BARRIER.defaultBlockState(), QUIET);
            else if (!room && dx % CELL == 2 && dz % CELL == 2 && random.nextInt(9) == 0)
                level.setBlock(base.above(), Blocks.LANTERN.defaultBlockState(), QUIET);
        }
        BlockPos c = new BlockPos(x0 + SPAN / 2, y, z0 + SPAN / 2);
        for (int[] d : new int[][] {{3, 3}, {-3, 3}, {3, -3}, {-3, -3}}) {
            level.setBlock(c.offset(d[0], 0, d[1]), Blocks.MOSSY_COBBLESTONE_WALL.defaultBlockState(), Block.UPDATE_ALL);
            level.setBlock(c.offset(d[0], 1, d[1]), Blocks.LANTERN.defaultBlockState(), Block.UPDATE_ALL);
        }
        level.setBlock(c, Blocks.CHEST.defaultBlockState(), Block.UPDATE_ALL);
        if (level.getBlockEntity(c) instanceof ChestBlockEntity chest) {
            for (int i = 0; i < 4; i++) chest.setItem(9 + i * 2, new ItemStack(Items.STONE_AXE));
            chest.setItem(4, new ItemStack(Items.TORCH, 16));
            chest.setItem(22, new ItemStack(Items.BREAD, 8));
        }
    }

    private static void cave(ServerLevel level, BlockPos mouth, double heading, RandomSource random) {
        List<Vec3> path = new ArrayList<>();
        Vec3 at = Vec3.atCenterOf(mouth).add(0, 1, 0);
        int floor = Math.min(mouth.getY() - 26, 34);
        while (at.y > floor && path.size() < 130) {          // way down
            path.add(at);
            heading += (random.nextDouble() - 0.5) * 0.22;
            at = at.add(Math.cos(heading), -0.45, Math.sin(heading));
        }
        List<Vec3> rooms = new ArrayList<>();
        for (int i = 0; i < 6; i++) {                        // chain of rooms, bending
            rooms.add(at);
            heading += (random.nextDouble() - 0.5) * 1.6;
            for (int s = 0; s < 16; s++) {
                path.add(at);
                at = at.add(Math.cos(heading), (random.nextDouble() - 0.5) * 0.4, Math.sin(heading));
            }
        }
        List<BlockPos> shell = new ArrayList<>();
        for (Vec3 p : path) dig(level, p, 2.4, shell, mouth.getY());
        for (Vec3 r : rooms) dig(level, r, 5.2, shell, mouth.getY());
        Collections.shuffle(shell, new java.util.Random(random.nextLong()));
        int iron = 0, coal = 0;
        for (BlockPos p : shell) {
            BlockState s = level.getBlockState(p);
            if (s.isAir() || p.getY() > mouth.getY() - 10) continue;
            boolean deep = p.getY() < 0;
            if (iron < 70) { iron++; level.setBlock(p, (deep ? Blocks.DEEPSLATE_IRON_ORE : Blocks.IRON_ORE).defaultBlockState(), Block.UPDATE_CLIENTS); }
            else if (coal < 60) { coal++; level.setBlock(p, (deep ? Blocks.DEEPSLATE_COAL_ORE : Blocks.COAL_ORE).defaultBlockState(), Block.UPDATE_CLIENTS); }
            else break;
        }
        for (int i = 6; i < path.size(); i += 6) hang(level, BlockPos.containing(path.get(i)));
        nest(level, BlockPos.containing(rooms.get(rooms.size() - 1)), random);
    }

    private static void dig(ServerLevel level, Vec3 c, double r, List<BlockPos> shell, int surface) {
        int n = Mth.ceil(r) + 1;
        BlockPos o = BlockPos.containing(c);
        for (BlockPos p : BlockPos.betweenClosed(o.offset(-n, -n, -n), o.offset(n, n, n))) {
            double d = Math.sqrt(p.distToCenterSqr(c.x, c.y, c.z));
            BlockState s = level.getBlockState(p);
            if (s.is(Blocks.BEDROCK)) continue;
            if (d < r) level.setBlock(p, Blocks.CAVE_AIR.defaultBlockState(), QUIET);
            else if (d < r + 1.2) {
                // Hold back water, lava and loose sand around the tunnel.
                if (p.getY() < surface && (!s.getFluidState().isEmpty() || s.getBlock() instanceof net.minecraft.world.level.block.FallingBlock))
                    level.setBlock(p, Blocks.STONE.defaultBlockState(), QUIET);
                if (!s.isAir()) shell.add(p.immutable());
            }
        }
    }

    private static void hang(ServerLevel level, BlockPos p) {
        for (int i = 0; i < 9; i++, p = p.above()) {
            if (!level.getBlockState(p).isAir()) return;
            if (level.getBlockState(p.above()).isFaceSturdy(level, p.above(), Direction.DOWN)) {
                level.setBlock(p, Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, true), Block.UPDATE_ALL);
                return;
            }
        }
    }

    private static void nest(ServerLevel level, BlockPos c, RandomSource random) {
        for (int dx = -3; dx <= 3; dx++) for (int dz = -3; dz <= 3; dz++) {
            double d = Math.sqrt(dx * dx + dz * dz);
            if (d > 3.4) continue;
            BlockPos p = c.offset(dx, 0, dz);
            for (int i = 0; i < 8 && level.getBlockState(p.below()).isAir(); i++) p = p.below();
            level.setBlock(p.below(), (random.nextBoolean() ? Blocks.SOUL_SOIL : Blocks.ROOTED_DIRT).defaultBlockState(), Block.UPDATE_ALL);
            if (d > 2.4 && random.nextInt(3) > 0) level.setBlock(p, (random.nextBoolean() ? Blocks.BONE_BLOCK : Blocks.MANGROVE_ROOTS).defaultBlockState(), Block.UPDATE_ALL);
        }
    }
}
