package com.nanatsu.nntz;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

import java.util.List;
import java.util.Locale;

/**
 * Test / admin commands for the biblical ranks (op level 2):
 * <ul>
 *   <li>{@code /nntz erase <targets> [DISCARD|FORCE|ERASE]}: removes any entity the way a SUPREME being does (players and nntz mobs are refused).</li>
 *   <li>{@code /nntz rank <target>}: shows the rank of an nntz mob and whether it is anchored; also tells which reflection lookups of the strong discard worked.</li>
 * </ul>
 */
@EventBusSubscriber(modid = NntzMod.MODID)
public final class NntzCommands {
    private NntzCommands() {}

    @SubscribeEvent
    public static void onRegisterCommands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("nntz")
                .requires(src -> src.hasPermission(2))
                .then(Commands.literal("erase")
                        .then(Commands.argument("targets", EntityArgument.entities())
                                .executes(ctx -> erase(ctx, NntzConfig.eraseMode()))
                                .then(Commands.argument("mode", StringArgumentType.word())
                                        .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(List.of("DISCARD", "FORCE", "ERASE"), builder))
                                        .executes(ctx -> {
                                            NntzConfig.EraseMode mode;
                                            try {
                                                mode = NntzConfig.EraseMode.valueOf(StringArgumentType.getString(ctx, "mode").toUpperCase(Locale.ROOT));
                                            } catch (IllegalArgumentException e) {
                                                ctx.getSource().sendFailure(Component.literal("Unknown mode, use DISCARD, FORCE or ERASE"));
                                                return 0;
                                            }
                                            return erase(ctx, mode);
                                        }))))
                .then(Commands.literal("rank")
                        .then(Commands.argument("target", EntityArgument.entity())
                                .executes(NntzCommands::rank)))
                .then(Commands.literal("biblical")
                        .executes(NntzCommands::biblicalStatus)
                        .then(Commands.literal("on").executes(ctx -> biblicalSet(ctx, Boolean.TRUE)))
                        .then(Commands.literal("off").executes(ctx -> biblicalSet(ctx, Boolean.FALSE)))
                        .then(Commands.literal("reset").executes(ctx -> biblicalSet(ctx, null))))
                .then(Commands.literal("angel")
                        .then(Commands.argument("player", EntityArgument.player())
                                .then(Commands.literal("bond")
                                        .then(Commands.argument("points", com.mojang.brigadier.arguments.IntegerArgumentType.integer(0, 100000))
                                                .executes(ctx -> {
                                                    ServerPlayer sp = EntityArgument.getPlayer(ctx, "player");
                                                    NntzAngelData.setBond(sp, com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "points"));
                                                    NntzAngelNet.send(sp, NntzGuardianAngel.stateOf(sp));
                                                    ctx.getSource().sendSuccess(() -> Component.literal(sp.getName().getString() + ": bond " + NntzAngelData.bond(sp)
                                                            + " (level " + NntzAngelData.level(sp) + ")"), true);
                                                    return 1;
                                                })))
                                .then(Commands.literal("unlock")
                                        .executes(ctx -> {
                                            ServerPlayer sp = EntityArgument.getPlayer(ctx, "player");
                                            NntzAngelData.setPrayed(sp, true);
                                            NntzAngelData.setArchangelUnlocked(sp, true);
                                            NntzAngelNet.send(sp, NntzGuardianAngel.stateOf(sp));
                                            ctx.getSource().sendSuccess(() -> Component.literal(sp.getName().getString() + ": archangel unlocked"), true);
                                            return 1;
                                        }))
                                .then(Commands.literal("reset")
                                        .executes(ctx -> {
                                            ServerPlayer sp = EntityArgument.getPlayer(ctx, "player");
                                            sp.getPersistentData().remove(NntzAngelData.ROOT);
                                            NntzAngelNet.send(sp, NntzGuardianAngel.stateOf(sp));
                                            ctx.getSource().sendSuccess(() -> Component.literal(sp.getName().getString() + ": guardian angel data cleared"), true);
                                            return 1;
                                        }))))
                );
    }

    private static int biblicalStatus(CommandContext<CommandSourceStack> ctx) {
        final String text = "biblical master switch: " + (NntzConfig.biblicalEnabled() ? "ON" : "OFF")
                + " | config file says " + NntzConfig.biblicalConfigValue()
                + (NntzConfig.hasBiblicalOverride() ? " | overridden by command until restart (/nntz biblical reset to follow the file)" : "");
        ctx.getSource().sendSuccess(() -> Component.literal(text), false);
        return 1;
    }

    private static int biblicalSet(CommandContext<CommandSourceStack> ctx, Boolean value) {
        NntzConfig.setBiblicalOverride(value);
        final String text = value == null
                ? "biblical master switch follows the config file again: " + (NntzConfig.biblicalEnabled() ? "ON" : "OFF")
                : "biblical master switch forced " + (value ? "ON" : "OFF") + " until restart";
        ctx.getSource().sendSuccess(() -> Component.literal(text), true);
        return 1;
    }

    private static int erase(CommandContext<CommandSourceStack> ctx, NntzConfig.EraseMode mode) throws CommandSyntaxException {
        int removed = 0;
        int refused = 0;
        for (Entity e : EntityArgument.getEntities(ctx, "targets")) {
            if (!(e.level() instanceof ServerLevel level) || NntzErase.isProtected(e)) {
                refused++;
                continue;
            }
            if (NntzErase.run(level, e, mode, ctx.getSource().getEntity())) removed++;
            else refused++;
        }
        final int ok = removed;
        final int no = refused;
        final NntzConfig.EraseMode used = mode;
        ctx.getSource().sendSuccess(() -> Component.literal("Erased " + ok + " entit" + (ok == 1 ? "y" : "ies") + " (" + used + ")"
                + (no > 0 ? ", " + no + " refused or still in the world (players and nntz mobs are never erased)" : "")), true);
        return ok;
    }

    private static int rank(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        Entity e = EntityArgument.getEntity(ctx, "target");
        if (e instanceof net.minecraft.world.entity.player.Player p) {
            var form = NntzForms.current(p);
            ctx.getSource().sendSuccess(() -> Component.literal(p.getName().getString() + ": form " + (form == null ? "none" : form.id())
                    + ", fighting rank " + NntzDivine.rankOf(p)), false);
            return 1;
        }
        if (!(e instanceof NntzEntity n)) {
            ctx.getSource().sendFailure(Component.literal("Not an nntz mob or player"));
            return 0;
        }
        ctx.getSource().sendSuccess(() -> Component.literal(n.getType().getDescriptionId() + ": rank " + n.rank()
                + ", anchored " + NntzDivine.isAnchored(n) + ", threat " + (n.threat() == null ? "none" : n.threat().getType().getDescriptionId()) + ", biblical " + (NntzDivine.enabled() ? "on" : "off")
                + " | strong-discard lookups " + NntzErase.describe()), false);
        return 1;
    }
}
