package dev.misha.gillacraft;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import net.fabricmc.api.DedicatedServerModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Drives both clients through a whole round and prints CI PASS / CI FAIL lines. */
public final class PlaytestServer implements DedicatedServerModInitializer {
    private record Step(String name, int timeout, Runnable begin, BooleanSupplier done) {}

    private final List<Step> steps = new ArrayList<>();
    private MinecraftServer server;
    private int index = -1, age, failures;
    private BlockPos arena;
    private Vec3 mark;

    private ServerPlayer flat() { return server.getPlayerList().getPlayerByName("TesterA"); }
    private ServerPlayer vr() { return server.getPlayerList().getPlayerByName("TesterB"); }
    private void tell(String order) { server.getPlayerList().broadcastSystemMessage(Component.literal("PT:" + order), false); }
    private List<BodyPart> parts(BodyPart.Kind kind) {
        List<BodyPart> out = new ArrayList<>();
        for (var e : flat().serverLevel().getAllEntities()) if (e instanceof BodyPart b && b.kind() == kind) out.add(b);
        return out;
    }

    private void step(String name, int timeout, Runnable begin, BooleanSupplier done) { steps.add(new Step(name, timeout, begin, done)); }
    private void wait(int ticks) { step("wait", ticks + 5, () -> {}, () -> age >= ticks); }
    private void shot(String name) {
        step("shot", 60, () -> tell("shot " + name), () -> age >= 25);
    }

    private void put(ServerPlayer p, double dx, double dz, float yaw) {
        p.teleportTo(p.server.overworld(), arena.getX() + 0.5 + dx, arena.getY() + 0.1, arena.getZ() + 0.5 + dz, yaw, 10);
    }

    @Override
    public void onInitializeServer() {
        ServerTickEvents.END_SERVER_TICK.register(s -> {
            server = s;
            if (index < 0) {
                if (flat() == null || vr() == null) return;
                script();
                index = 0;
                begin();
                return;
            }
            if (index >= steps.size()) return;
            Step step = steps.get(index);
            age++;
            boolean ok = step.done.getAsBoolean();
            if (!ok && age < step.timeout) return;
            if (!step.name.equals("wait") && !step.name.equals("shot")) System.out.println("CI " + (ok ? "PASS " : "FAIL ") + step.name);
            if (!ok) failures++;
            index++;
            if (index < steps.size()) begin();
            else {
                System.out.println("CI DONE failures=" + failures);
                tell("quit");
                s.halt(false);
            }
        });
    }

    private void begin() {
        age = 0;
        steps.get(index).begin.run();
    }

    private void script() {
        ServerLevel world = server.overworld();
        step("both players answered the colour screen", 1200, () -> {}, () -> ApeState.of(flat()).ready && ApeState.of(vr()).ready);
        step("chosen colours reach the server", 20, () -> {}, () -> ApeState.of(flat()).color == 0xF07A1E && ApeState.of(vr()).color == 0x35A4EA);
        step("round starts by itself and picks a player", 20 * 45, () -> {}, () -> Round.isRunning() && (ApeState.of(flat()).monster ^ ApeState.of(vr()).monster));
        step("maze and cave were built", 5, () -> {}, () -> WorldData.get(server).maze != null && WorldData.get(server).cave != null);
        step("vr client reports real hands", 100, () -> {}, () -> ApeState.of(vr()).vr);

        step("arena", 200, () -> {
            Round.stop(server, null);
            WorldData.get(server).setAuto(false);
            world.setDayTime(1000);
            arena = new BlockPos(world.getSharedSpawnPos().getX(), 150, world.getSharedSpawnPos().getZ());
            for (int x = -12; x <= 12; x++) for (int z = -12; z <= 12; z++) world.setBlockAndUpdate(arena.offset(x, -1, z), Blocks.GRASS_BLOCK.defaultBlockState());
            for (int x = -6; x <= 6; x++) for (int y = 0; y < 7; y++) world.setBlockAndUpdate(arena.offset(x, y, 9), Blocks.STONE_BRICKS.defaultBlockState());
            put(flat(), 0, -2, 0);
            put(vr(), 0, 1.2, 180);
        }, () -> age > 60 && flat().getY() < arena.getY() + 0.5);
        step("vr body rests on the ground, not in it", 40, () -> {}, () -> Math.abs(vr().getBoundingBox().minY - arena.getY()) < 0.05);
        shot("01_two_apes");
        step("armour", 5, () -> {
            for (var e : new Object[][] {{EquipmentSlot.HEAD, Items.IRON_HELMET}, {EquipmentSlot.CHEST, Items.IRON_CHESTPLATE}, {EquipmentSlot.LEGS, Items.IRON_LEGGINGS}})
                vr().setItemSlot((EquipmentSlot) e[0], new ItemStack((net.minecraft.world.item.Item) e[1]));
            flat().setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.STONE_AXE));
        }, () -> true);
        shot("02_armour_and_axe");

        step("keyboard ape climbs a wall", 160, () -> { put(flat(), 3, 7.5, 0); tell("climb"); }, () -> flat().getY() > arena.getY() + 4);
        shot("03_climbing");
        step("falling does no damage", 120, () -> { tell("release"); flat().teleportTo(flat().getX(), arena.getY() + 40, arena.getZ() - 4); }, () -> flat().onGround() && age > 30 && flat().getHealth() == flat().getMaxHealth());
        step("keyboard mega launch", 60, () -> { put(flat(), -6, -8, 0); mark = flat().position(); tell("launch"); }, () -> flat().position().distanceTo(new Vec3(arena.getX() - 5.5, arena.getY(), arena.getZ() - 7.5)) > 4);

        step("vr arms walk the body forward", 260, () -> { put(vr(), 4, 6, 180); mark = null; tell("vrwalk"); }, () -> {
            if (age == 30) mark = vr().position();
            return mark != null && vr().position().subtract(mark).horizontalDistance() > 3;
        });
        step("vr hands pull the body up onto a block and hold it there", 200, () -> { world.setBlockAndUpdate(arena.offset(-3, 0, -9), Blocks.STONE_BRICKS.defaultBlockState()); put(vr(), -3, -8.12, 0); tell("vrclimb"); }, () -> age > 100 && vr().getBoundingBox().minY > arena.getY() + 0.5);
        shot("04_vr_hanging");
        step("(server view)", 5, () -> System.out.println("CI SRV hanging feet=" + (vr().getBoundingBox().minY - arena.getY())), () -> true);
        step("vr reset", 40, () -> { tell("vrstill"); put(vr(), 0, 1.2, 180); put(flat(), 0, -2, 0); flat().setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY); }, () -> age > 30);

        step("keyboard player becomes the monster", 10, () -> Round.start(server, flat()), () -> ApeState.of(flat()).monster && flat().getMaxHealth() == 100);
        step("back to the arena", 60, () -> { put(flat(), 0, -2, 0); put(vr(), 0, 0.6, 180); }, () -> age > 40);
        shot("05_monster");
        step("monster grabs", 80, () -> tell("grab"), () -> ApeState.of(vr()).heldBy == flat().getId());
        shot("06_grabbed");
        step("arm comes off and the victim lives", 80, () -> tell("rip arm"), () -> Integer.bitCount(ApeState.of(vr()).missing) == 1 && vr().isAlive() && parts(BodyPart.Kind.ARM_LEFT).size() + parts(BodyPart.Kind.ARM_RIGHT).size() == 1);
        wait(12);
        shot("07_arm_off");
        step("struggling breaks the grip", 140, () -> { ApeState.of(vr()).grabImmunity = 0; put(vr(), 0, 0.6, 180); tell("grab"); }, () -> {
            if (age == 40) tell("struggle");
            return age > 45 && ApeState.of(vr()).heldBy < 0;
        });
        step("heal", 5, () -> { vr().setHealth(20); ApeState.of(vr()).missing = 0; ApeState.of(vr()).bleed = 0; Net.sync(vr()); }, () -> true);
        step("monster grabs again", 120, () -> { ApeState.of(vr()).grabImmunity = 0; put(vr(), 0, 0.6, 180); put(flat(), 0, -2, 0); }, () -> { if (age == 20) tell("grab"); return ApeState.of(vr()).heldBy >= 0; });
        wait(20);
        step("head pops off", 80, () -> tell("rip head"), () -> !vr().isAlive() && parts(BodyPart.Kind.HEAD).size() == 1 && parts(BodyPart.Kind.HEADLESS).size() == 1);
        wait(15);
        shot("08_head_off");
        step("day kill respawns in the overworld", 200, () -> {}, () -> vr() != null && vr().isAlive() && vr().level().dimension() == Level.OVERWORLD && !ApeState.of(vr()).gibbed);

        step("villager and cow are left headless", 60, () -> {
            for (var type : List.of(EntityType.VILLAGER, EntityType.COW)) {
                var mob = type.spawn(world, arena.offset(type == EntityType.COW ? 3 : -3, 0, 1), MobSpawnType.COMMAND);
                mob.setYRot(0);
                mob.hurt(flat().damageSources().playerAttack(flat()), 500);
            }
        }, () -> parts(BodyPart.Kind.MOB).size() == 2 && !parts(BodyPart.Kind.HEART).isEmpty());
        wait(15);
        shot("09_killed_mobs");

        step("night grab", 160, () -> { world.setDayTime(18000); ApeState.of(vr()).grabImmunity = 0; put(vr(), 0, 0.6, 180); put(flat(), 0, -2, 0); }, () -> { if (age == 40) tell("grab"); return ApeState.of(vr()).heldBy >= 0; });
        wait(20);
        step("torn in half", 80, () -> tell("rip tear"), () -> !vr().isAlive() && parts(BodyPart.Kind.UPPER).size() == 1 && parts(BodyPart.Kind.LOWER).size() == 1);
        step("daylight for the photo", 40, () -> world.setDayTime(3000), () -> age > 15);
        shot("10_torn");
        step("night kill wakes up in the Backrooms", 300, () -> {}, () -> vr() != null && vr().isAlive() && vr().level().dimension() == GillaCraft.BACKROOMS);
        step("backrooms floor is solid", 220, () -> {}, () -> age > 160 && vr().getBoundingBox().minY > 32.5);
        step("(server view)", 5, () -> System.out.println("CI SRV rooms " + vr().position() + " box=" + vr().getBoundingBox() + " lift=" + ApeState.of(vr()).lift), () -> true);
        shot("11_backrooms");
        step("lift opens and takes them home", 20 * 40, () -> {
            Backrooms.pressed(vr(), vr().level(), new BlockPos(64, 34, 64));
        }, () -> {
            if (age == 40) vr().teleportTo(vr().serverLevel(), 66.5, 33.1, 67.5, 180, 0);
            return vr().level().dimension() == Level.OVERWORLD;
        });

        step("monster can be killed", 60, () -> flat().hurt(flat().damageSources().playerAttack(vr()), 1000), () -> !Round.isRunning() && !ApeState.of(flat()).monster);
        step("respawned", 200, () -> {}, () -> flat() != null && flat().isAlive() && flat().getMaxHealth() == 20);
        step("vr player becomes the monster", 60, () -> { Round.start(server, vr()); put(vr(), 0, 1.2, 180); put(flat(), 0, -2, 0); tell("vrstill"); }, () -> age > 50 && ApeState.of(vr()).monster);
        shot("12_vr_monster");
        step("hearing: a shout reaches the monster", 40, () -> tell("shot 13_noise_ring"), () -> { Round.noise(flat(), 0.9F, true); return age > 30; });
        step("maze view", 120, () -> {
            Round.stop(server, null);
            BlockPos m = WorldData.get(server).maze;
            flat().setGameMode(net.minecraft.world.level.GameType.SPECTATOR);
            flat().teleportTo(world, m.getX() + 0.5, m.getY() + 30, m.getZ() - 34.5, 0, 42);
            world.setDayTime(3000);
        }, () -> age > 110);
        shot("14_maze");
        step("maze inside", 80, () -> { BlockPos m = WorldData.get(server).maze; flat().teleportTo(world, m.getX() + 4.5, m.getY() + 1.6, m.getZ() - 4.5, 40, 18); }, () -> age > 60);
        shot("15_maze_room");
        step("chest has axes", 5, () -> {}, () -> world.getBlockEntity(WorldData.get(server).maze) instanceof net.minecraft.world.level.block.entity.ChestBlockEntity c && c.countItem(Items.STONE_AXE) == 4);
        step("cave", 100, () -> {
            BlockPos c = WorldData.get(server).cave;
            BlockPos best = c;
            for (BlockPos p : BlockPos.betweenClosed(c.offset(-90, -45, -90), c.offset(90, -20, 90)))
                if (world.getBlockState(p).is(Blocks.LANTERN) && p.getY() < c.getY() - 20) { best = p.immutable(); break; }
            flat().teleportTo(world, best.getX() + 0.5, best.getY() - 2, best.getZ() + 0.5, 60, 5);
        }, () -> age > 80);
        shot("16_cave");
        step("lift room", 160, () -> flat().teleportTo(server.getLevel(GillaCraft.BACKROOMS), 66.5, 33.4, 59.5, 0, 5), () -> age > 140);
        shot("17_lift");
        step("backrooms hall", 60, () -> flat().teleportTo(server.getLevel(GillaCraft.BACKROOMS), 31.5, 33.6, 31.5, 135, 5), () -> age > 40);
        shot("18_hall");
        wait(40);
    }
}
