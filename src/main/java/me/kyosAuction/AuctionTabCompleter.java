package me.kyosAuction;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.util.StringUtil;

import java.util.ArrayList;
import java.util.List;

public class AuctionTabCompleter implements TabCompleter {

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> completions = new ArrayList<>();
        List<String> commands = new ArrayList<>();

        if (args.length == 1) {
            commands.add("sell");
            commands.add("help");
            commands.add("claim");
            commands.add("search");

            StringUtil.copyPartialMatches(args[0], commands, completions);
            return completions;
        }

        if (args.length == 2 && args[0].equalsIgnoreCase("sell")) {
            commands.add("0.001");

            StringUtil.copyPartialMatches(args[1], commands, completions);
            return completions;
        }

        return completions;
    }
}