package com.nanatsu.nntz;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * {@code /servant} and {@code /guardian}: usable by every player (the systems decide who may do what), admin parts need op level 2.
 * <pre>
 * /servant [list]                      your servants and the pacts open to you
 * /servant tame                        oath with the nntz being you are looking at
 * /servant contract &lt;servant&gt;          forge a pact without a wild being (config allowContract)
 * /servant summon [servant]            call one servant (or all)
 * /servant dismiss [servant|all]       send them to rest
 * /servant rally                       bring every servant that is out to your side
 * /servant mode &lt;servant|all&gt; &lt;follow|stay|passive|aggressive&gt;
 * /servant release &lt;servant&gt;           break a bond for good
 * /servant admin grant|revoke|level|reset ...
 *
 * /guardian [status]
 * /guardian choose &lt;seraph|cherub|warden&gt;   /guardian call   /guardian rest   /guardian pray
 * /guardian admin devotion|reset ...
 * </pre>
 */
@Mod.EventBusSubscriber(modid = NntzMod.MODID)
public final class NntzBondCommands {
    private NntzBondCommands() {}

    private static final SuggestionProvider<CommandSourceStack> BONDED = (ctx, b) -> {
        List<String> ids = new ArrayList<>();
        if (ctx.getSource().getEntity() instanceof ServerPlayer p) {
            NntzBondData.Owner o = NntzBondData.get(p.getServer()).peek(p.getUUID());
            if (o != null) ids.addAll(o.servants.keySet());
        }
        return SharedSuggestionProvider.suggest(ids, b);
    };
    private static final SuggestionProvider<CommandSourceStack> BONDED_OR_ALL = (ctx, b) -> {
        List<String> ids = new ArrayList<>(List.of("all"));
        if (ctx.getSource().getEntity() instanceof ServerPlayer p) {
            NntzBondData.Owner o = NntzBondData.get(p.getServer()).peek(p.getUUID());
            if (o != null) ids.addAll(o.servants.keySet());
        }
        return SharedSuggestionProvider.suggest(ids, b);
    };
    private static final SuggestionProvider<CommandSourceStack> OFFERS = (ctx, b) -> {
        List<String> ids = new ArrayList<>();
        if (ctx.getSource().getEntity() instanceof ServerPlayer p) {
            for (NntzServantDefs.Def d : NntzServantDefs.eligibleFor(p)) ids.add(d.id());
        }
        return SharedSuggestionProvider.suggest(ids, b);
    };
    private static final SuggestionProvider<CommandSourceStack> ALL_DEFS = (ctx, b) -> {
        List<String> ids = new ArrayList<>();
        for (NntzServantDefs.Def d : NntzServantDefs.ALL) ids.add(d.id());
        return SharedSuggestionProvider.suggest(ids, b);
    };
    private static final SuggestionProvider<CommandSourceStack> MODES = (ctx, b) -> SharedSuggestionProvider.suggest(NntzServants.MODES, b);
    private static final SuggestionProvider<CommandSourceStack> CREEDS = (ctx, b) -> SharedSuggestionProvider.suggest(List.of("seraph", "cherub", "warden"), b);

    @SubscribeEvent
    public static void onRegisterCommands(RegisterCommandsEvent event) {
        event.getDispatcher().register(servant());
        event.getDispatcher().register(guardian());
    }

    // ------------------------------------------------------------------------------------------------ /servant

    private static LiteralArgumentBuilder<CommandSourceStack> servant() {
        return Commands.literal("servant")
                .executes(ctx -> lines(ctx, NntzServants.describe(ctx.getSource().getPlayerOrException())))
                .then(Commands.literal("list").executes(ctx -> lines(ctx, NntzServants.describe(ctx.getSource().getPlayerOrException()))))
                .then(Commands.literal("tame").executes(ctx -> act(ctx, NntzServants::startTame)))
                .then(Commands.literal("contract")
                        .then(Commands.argument("servant", StringArgumentType.word()).suggests(OFFERS)
                                .executes(ctx -> {
                                    NntzServantDefs.Def def = NntzServantDefs.byId(StringArgumentType.getString(ctx, "servant"));
                                    if (def == null) return fail(ctx, "Unknown servant. See /servant list.");
                                    return act(ctx, p -> NntzServants.contract(p, def, false));
                                })))
                .then(Commands.literal("summon")
                        .executes(ctx -> act(ctx, NntzServants::summonAll))
                        .then(Commands.argument("servant", StringArgumentType.word()).suggests(BONDED)
                                .executes(ctx -> act(ctx, p -> NntzServants.summon(p, StringArgumentType.getString(ctx, "servant"))))))
                .then(Commands.literal("dismiss")
                        .executes(ctx -> act(ctx, p -> NntzServants.dismiss(p, "all")))
                        .then(Commands.argument("servant", StringArgumentType.word()).suggests(BONDED_OR_ALL)
                                .executes(ctx -> act(ctx, p -> NntzServants.dismiss(p, StringArgumentType.getString(ctx, "servant"))))))
                .then(Commands.literal("rally").executes(ctx -> act(ctx, NntzServants::rally)))
                .then(Commands.literal("mode")
                        .then(Commands.argument("servant", StringArgumentType.word()).suggests(BONDED_OR_ALL)
                                .then(Commands.argument("mode", StringArgumentType.word()).suggests(MODES)
                                        .executes(ctx -> act(ctx, p -> NntzServants.setMode(p, StringArgumentType.getString(ctx, "servant"), StringArgumentType.getString(ctx, "mode")))))))
                .then(Commands.literal("release")
                        .then(Commands.argument("servant", StringArgumentType.word()).suggests(BONDED)
                                .executes(ctx -> act(ctx, p -> NntzServants.release(p, StringArgumentType.getString(ctx, "servant"))))))
                .then(Commands.literal("admin").requires(src -> src.hasPermission(2))
                        .then(Commands.literal("grant")
                                .then(Commands.argument("player", EntityArgument.player())
                                        .then(Commands.argument("servant", StringArgumentType.word()).suggests(ALL_DEFS)
                                                .executes(ctx -> admin(ctx, (target, def) -> NntzServants.contract(target, def, true))))))
                        .then(Commands.literal("revoke")
                                .then(Commands.argument("player", EntityArgument.player())
                                        .then(Commands.argument("servant", StringArgumentType.word()).suggests(ALL_DEFS)
                                                .executes(ctx -> admin(ctx, (target, def) -> NntzServants.release(target, def.id()))))))
                        .then(Commands.literal("level")
                                .then(Commands.argument("player", EntityArgument.player())
                                        .then(Commands.argument("servant", StringArgumentType.word()).suggests(ALL_DEFS)
                                                .then(Commands.argument("level", IntegerArgumentType.integer(1, 100))
                                                        .executes(ctx -> {
                                                            int level = IntegerArgumentType.getInteger(ctx, "level");
                                                            return admin(ctx, (target, def) -> setLevel(target, def, level));
                                                        })))))
                        .then(Commands.literal("reset")
                                .then(Commands.argument("player", EntityArgument.player())
                                        .executes(ctx -> {
                                            ServerPlayer target = EntityArgument.getPlayer(ctx, "player");
                                            NntzServants.dismiss(target, "all");
                                            NntzBondData.Owner o = NntzBondData.get(target.getServer()).peek(target.getUUID());
                                            if (o != null) o.servants.clear();
                                            NntzBondData.get(target.getServer()).setDirty();
                                            ctx.getSource().sendSuccess(() -> Component.literal("All servant bonds of " + target.getName().getString() + " were erased."), true);
                                            return 1;
                                        }))));
    }

    private static NntzServants.Res setLevel(ServerPlayer target, NntzServantDefs.Def def, int level) {
        NntzBondData data = NntzBondData.get(target.getServer());
        NntzBondData.Owner o = data.peek(target.getUUID());
        NntzBondData.Servant s = o == null ? null : o.servants.get(def.id());
        if (s == null) return NntzServants.no(target.getName().getString() + " is not bonded to " + def.name() + ".");
        s.level = Math.min(level, NntzBondConfig.MAX_LEVEL.get());
        s.xp = 0;
        data.setDirty(); // a servant that is out picks the new level up within a second
        return NntzServants.yes(def.name() + " is now bond level " + s.level + " for " + target.getName().getString() + ".");
    }

    private interface AdminAction {
        NntzServants.Res run(ServerPlayer target, NntzServantDefs.Def def);
    }

    private static int admin(CommandContext<CommandSourceStack> ctx, AdminAction action) throws CommandSyntaxException {
        ServerPlayer target = EntityArgument.getPlayer(ctx, "player");
        NntzServantDefs.Def def = NntzServantDefs.byId(StringArgumentType.getString(ctx, "servant"));
        if (def == null) return fail(ctx, "Unknown servant.");
        return report(ctx, action.run(target, def));
    }

    // ------------------------------------------------------------------------------------------------ /guardian

    private static LiteralArgumentBuilder<CommandSourceStack> guardian() {
        return Commands.literal("guardian")
                .executes(ctx -> lines(ctx, NntzGuardianAngel.describe(ctx.getSource().getPlayerOrException())))
                .then(Commands.literal("status").executes(ctx -> lines(ctx, NntzGuardianAngel.describe(ctx.getSource().getPlayerOrException()))))
                .then(Commands.literal("choose")
                        .then(Commands.argument("creed", StringArgumentType.word()).suggests(CREEDS)
                                .executes(ctx -> act(ctx, p -> NntzGuardianAngel.choose(p, StringArgumentType.getString(ctx, "creed"))))))
                .then(Commands.literal("call").executes(ctx -> act(ctx, NntzGuardianAngel::call)))
                .then(Commands.literal("rest").executes(ctx -> act(ctx, NntzGuardianAngel::rest)))
                .then(Commands.literal("pray").executes(ctx -> act(ctx, NntzGuardianAngel::pray)))
                .then(Commands.literal("admin").requires(src -> src.hasPermission(2))
                        .then(Commands.literal("devotion")
                                .then(Commands.argument("player", EntityArgument.player())
                                        .then(Commands.argument("points", IntegerArgumentType.integer(0, 100000))
                                                .executes(ctx -> {
                                                    ServerPlayer target = EntityArgument.getPlayer(ctx, "player");
                                                    int points = IntegerArgumentType.getInteger(ctx, "points");
                                                    NntzBondData data = NntzBondData.get(target.getServer());
                                                    data.owner(target.getUUID()).guardian.devotion = points;
                                                    data.setDirty();
                                                    ctx.getSource().sendSuccess(() -> Component.literal("Devotion of " + target.getName().getString() + " set to " + points
                                                            + " (level " + NntzGuardianAngel.devotionLevel(points) + ")."), true);
                                                    return 1;
                                                }))))
                        .then(Commands.literal("reset")
                                .then(Commands.argument("player", EntityArgument.player())
                                        .executes(ctx -> {
                                            ServerPlayer target = EntityArgument.getPlayer(ctx, "player");
                                            NntzGuardianAngel.rest(target);
                                            NntzBondData data = NntzBondData.get(target.getServer());
                                            NntzBondData.Guardian g = data.owner(target.getUUID()).guardian;
                                            g.creed = "";
                                            g.devotion = 0;
                                            g.saves = 0;
                                            g.nextIntervention = 0L;
                                            g.nextPrayer = 0L;
                                            data.setDirty();
                                            ctx.getSource().sendSuccess(() -> Component.literal("Guardian of " + target.getName().getString() + " erased."), true);
                                            return 1;
                                        }))));
    }

    // ------------------------------------------------------------------------------------------------ plumbing

    private static int act(CommandContext<CommandSourceStack> ctx, Function<ServerPlayer, NntzServants.Res> action) throws CommandSyntaxException {
        return report(ctx, action.apply(ctx.getSource().getPlayerOrException()));
    }

    private static int report(CommandContext<CommandSourceStack> ctx, NntzServants.Res r) {
        if (r.success()) {
            ctx.getSource().sendSuccess(() -> Component.literal(r.message()).withStyle(ChatFormatting.GOLD), false);
            return 1;
        }
        return fail(ctx, r.message());
    }

    private static int fail(CommandContext<CommandSourceStack> ctx, String message) {
        ctx.getSource().sendFailure(Component.literal(message));
        return 0;
    }

    private static int lines(CommandContext<CommandSourceStack> ctx, List<Component> lines) {
        for (Component c : lines) ctx.getSource().sendSuccess(() -> c, false);
        return lines.size();
    }
}
