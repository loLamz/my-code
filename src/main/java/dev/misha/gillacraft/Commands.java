package dev.misha.gillacraft;

import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.BoolArgumentType;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

final class Commands {
    private Commands() {}

    static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(literal("gilla")
            .then(literal("color").executes(c -> {
                ServerPlayer p = c.getSource().getPlayerOrException();
                ServerPlayNetworking.send(p, new Net.OpenPicker(ApeState.of(p).color));
                return 1;
            }))
            .then(literal("start").requires(s -> s.hasPermission(2)).executes(c -> Round.start(c.getSource().getServer(), null) ? 1 : fail(c.getSource())))
            .then(literal("monster").requires(s -> s.hasPermission(2)).then(argument("player", EntityArgument.player())
                .executes(c -> Round.start(c.getSource().getServer(), EntityArgument.getPlayer(c, "player")) ? 1 : fail(c.getSource()))))
            .then(literal("stop").requires(s -> s.hasPermission(2)).executes(c -> {
                WorldData.get(c.getSource().getServer()).setAuto(false);
                Round.stop(c.getSource().getServer(), Component.translatable("gillacraft.round.stopped"));
                return 1;
            }))
            .then(literal("auto").requires(s -> s.hasPermission(2)).then(argument("on", BoolArgumentType.bool()).executes(c -> {
                boolean on = BoolArgumentType.getBool(c, "on");
                WorldData.get(c.getSource().getServer()).setAuto(on);
                c.getSource().sendSuccess(() -> Component.translatable(on ? "gillacraft.auto.on" : "gillacraft.auto.off"), true);
                return 1;
            }))));
    }

    private static int fail(CommandSourceStack source) {
        source.sendFailure(Component.translatable("gillacraft.round.nobody"));
        return 0;
    }
}
