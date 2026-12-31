package com.kingyashi.powerascension;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.util.*;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

final class PaCommands {
    private static final String BOSSES = "Vorak, Nyxara, Zeroth, Thalmor, Aetherion, Gravex, Morvane, Krazul, Chronyx, Drakthul";
    private static final String[] KEYS = { "R", "G", "V" };

    private static void say(CommandContext<CommandSourceStack> c, String text) {
        c.getSource().sendSuccess(() -> Component.literal(text), false);
    }

    private static String skills(ServerPlayer p) {
        int id = Progress.power(p);
        if (id < 0) return "You have no power.";
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < 3; i++)
            s.append(KEYS[i]).append(": ").append(Powers.ALL[id].skill(i))
             .append(Progress.get(p).done() >= i * 20 ? " (unlocked)" : " (Stage " + (i + 1) + ")").append('\n');
        return s.toString().trim();
    }

    private static String status(ServerPlayer p) {
        int id = Progress.power(p);
        return id < 0 ? "You have no power." : Progress.describe(id, Progress.get(p));
    }

    /** The menu shows only this player's power, how to level up and the current task. */
    static void openMenu(ServerPlayer p) {
        String text = status(p);
        if (Progress.power(p) >= 0)
            text += "\n\n§6Your skills§r\n" + skills(p)
                    + "\n\n§6How to level up§r\nFinish your task to gain 1 level.\nEach level is harder.\n20 levels moves you to the next stage.";
        ServerPlayNetworking.send(p, new Net.Menu(text));
    }

    private static int playerCmd(CommandContext<CommandSourceStack> c, String which) throws CommandSyntaxException {
        ServerPlayer p = c.getSource().getPlayerOrException();
        switch (which) {
            case "menu" -> openMenu(p);
            case "skills" -> say(c, skills(p));
            case "info" -> say(c, status(p) + "\n§7Owner: " + p.getScoreboardName());
            case "tasks" -> say(c, status(p));
            default -> say(c, Progress.power(p) < 0 ? "You have no power." : "Levels completed: " + Progress.get(p).done() + "/60");
        }
        return 1;
    }

    private static String ownership(CommandContext<CommandSourceStack> c) {
        Map<String, Integer> owners = Progress.owners(c.getSource().getServer());
        Map<String, String> names = Progress.names(c.getSource().getServer());
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < Powers.ALL.length; i++) {
            int id = i;
            String owner = owners.entrySet().stream().filter(e -> e.getValue() == id)
                    .map(e -> names.getOrDefault(e.getKey(), e.getKey().substring(0, 8))).findFirst().orElse("§afree§r");
            s.append(Powers.ALL[i].name()).append(": ").append(owner).append('\n');
        }
        return s.toString().trim();
    }

    private static LiteralArgumentBuilder<CommandSourceStack> admin(String name) {
        return Commands.literal(name).requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS));
    }

    static void register() {
        CommandRegistrationCallback.EVENT.register((dispatcher, access, env) -> {
            var pa = Commands.literal("pa");
            for (String n : new String[] { "menu", "info", "skills", "tasks", "progress" })
                pa.then(Commands.literal(n).executes(c -> playerCmd(c, n)));
            pa.then(Commands.literal("help").executes(c -> {
                say(c, "/pa menu, info, skills, tasks, progress, powers, boss list\nOp: /pa admin, assign, reset, player, ownership, setlevel, reload");
                return 1;
            }));
            pa.then(Commands.literal("powers").executes(c -> { say(c, ownership(c)); return 1; }));
            pa.then(admin("ownership").executes(c -> { say(c, ownership(c)); return 1; }));
            pa.then(admin("admin").executes(c -> {
                say(c, "§6Admin§r\n/pa assign <player> <power>\n/pa reset <player>\n/pa player <player>\n/pa setlevel <0-60>\n\n" + ownership(c));
                return 1;
            }));
            pa.then(admin("assign").then(Commands.argument("player", EntityArgument.player())
                    .then(Commands.argument("power", StringArgumentType.word())
                            .suggests((c, b) -> SharedSuggestionProvider.suggest(
                                    Arrays.stream(Powers.ALL).map(x -> x.name().toLowerCase()), b))
                            .executes(c -> {
                                ServerPlayer p = EntityArgument.getPlayer(c, "player");
                                String wanted = StringArgumentType.getString(c, "power");
                                for (int i = 0; i < Powers.ALL.length; i++)
                                    if (Powers.ALL[i].name().equalsIgnoreCase(wanted)) {
                                        if (!Progress.setPower(p, i)) { c.getSource().sendFailure(Component.literal("That power is taken.")); return 0; }
                                        say(c, "Gave " + Powers.ALL[i].name() + " to " + p.getScoreboardName());
                                        openMenu(p);
                                        return 1;
                                    }
                                c.getSource().sendFailure(Component.literal("Unknown power."));
                                return 0;
                            }))));
            pa.then(admin("reset").then(Commands.argument("player", EntityArgument.player()).executes(c -> {
                ServerPlayer p = EntityArgument.getPlayer(c, "player");
                Progress.setPower(p, -1);
                p.removeAttached(Progress.TYPE);
                say(c, "Reset " + p.getScoreboardName() + ". They get a new power when they rejoin.");
                return 1;
            })));
            pa.then(admin("player").then(Commands.argument("player", EntityArgument.player()).executes(c -> {
                say(c, status(EntityArgument.getPlayer(c, "player")));
                return 1;
            })));
            pa.then(admin("setlevel").then(Commands.argument("done", IntegerArgumentType.integer(0, 60)).executes(c -> {
                Progress.assign(c.getSource().getPlayerOrException(), IntegerArgumentType.getInteger(c, "done"), "");
                return 1;
            })));
            pa.then(admin("reload").executes(c -> { say(c, "No config file yet, nothing to reload."); return 1; }));

            var boss = Commands.literal("boss");
            boss.then(Commands.literal("list").executes(c -> { say(c, BOSSES); return 1; }));
            boss.then(Commands.literal("status").executes(c -> { say(c, Bosses.status()); return 1; }));
            boss.then(admin("stop").executes(c -> { Bosses.stop(); say(c, "Boss event ended."); return 1; }));
            boss.then(admin("reload").executes(c -> { say(c, "No boss config file yet."); return 1; }));
            boss.then(admin("spawn").then(Commands.argument("boss", StringArgumentType.word())
                    .suggests((c, b) -> SharedSuggestionProvider.suggest(
                            Arrays.stream(Bosses.ALL).map(x -> x.name().toLowerCase()), b))
                    .executes(c -> {
                        ServerPlayer p = c.getSource().getPlayerOrException();
                        String wanted = StringArgumentType.getString(c, "boss");
                        for (int i = 0; i < Bosses.ALL.length; i++)
                            if (Bosses.ALL[i].name().equalsIgnoreCase(wanted)) {
                                if (Bosses.spawn(i, p, false)) return 1;
                                c.getSource().sendFailure(Component.literal("A boss is already active, or there is no safe spot here."));
                                return 0;
                            }
                        c.getSource().sendFailure(Component.literal("Unknown boss."));
                        return 0;
                    })));
            pa.then(boss);
            dispatcher.register(pa);
        });
    }
}
