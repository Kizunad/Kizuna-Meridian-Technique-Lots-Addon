package dev.kizuna.meridian.lots;

import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;

/** 调试指令（OP）：{@code /meridian_technique_lots give <玩家>} 多给一次，{@code open <玩家>} 替他打开。 */
final class LotsCommand {
    private static final String PLAYER = "player";

    private LotsCommand() { }

    static void register(CommandDispatcher<CommandSourceStack> dispatcher, LotsService service) {
        dispatcher.register(Commands.literal(LotsMod.MOD_ID)
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .then(Commands.literal("give").then(Commands.argument(PLAYER, EntityArgument.player())
                        .executes(context -> {
                            var player = EntityArgument.getPlayer(context, PLAYER);
                            service.grant(player);
                            context.getSource().sendSuccess(() -> Component.translatable(
                                    "command." + LotsMod.MOD_ID + ".given", player.getDisplayName(),
                                    LotsStore.read(player).charges()), true /* allowLogging */);
                            return 1;
                        })))
                .then(Commands.literal("open").then(Commands.argument(PLAYER, EntityArgument.player())
                        .executes(context -> service.open(EntityArgument.getPlayer(context, PLAYER)) ? 1 : 0))));
    }
}
