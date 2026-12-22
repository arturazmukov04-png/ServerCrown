package com.servercrown;

import org.bukkit.Bukkit;
import org.bukkit.command.*;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;

public final class CrownCommand implements CommandExecutor, TabCompleter {
    private final ServerCrownPlugin plugin;

    CrownCommand(ServerCrownPlugin plugin) { this.plugin = plugin; }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            sender.sendMessage("Использование: /crown <give|reset|info|reload>");
            return true;
        }
        switch (args[0].toLowerCase()) {
            case "give" -> {
                if (!admin(sender)) return true;
                if (args.length < 2) { sender.sendMessage("Использование: /crown give <игрок>"); return true; }
                Player target = Bukkit.getPlayerExact(args[1]);
                if (target == null) { plugin.send(sender, "not-found"); return true; }
                if (!plugin.crowns().give(target)) { plugin.send(sender, "already-exists"); return true; }
                plugin.send(sender, "given", "%player%", target.getName());
                target.sendMessage(plugin.message("given", "%player%", target.getName()));
            }
            case "reset" -> {
                if (!admin(sender)) return true;
                plugin.crowns().reset();
                plugin.send(sender, "reset");
            }
            case "info" -> {
                if (!plugin.crowns().exists()) { plugin.send(sender, "no-crown"); return true; }
                String ownerName = "неизвестно";
                boolean online = false;
                if (plugin.crowns().getOwner() != null) {
                    Player owner = Bukkit.getPlayer(plugin.crowns().getOwner());
                    if (owner != null) { ownerName = owner.getName(); online = true; }
                    else {
                        var offline = Bukkit.getOfflinePlayer(plugin.crowns().getOwner());
                        if (offline.getName() != null) ownerName = offline.getName();
                    }
                }
                String status = online ? "<green>в сети</green>" : "<red>не в сети / корона на земле</red>";
                Bukkit.broadcast(plugin.message("info", "%owner%", ownerName, "%status%", status));
            }
            case "reload" -> {
                if (!admin(sender)) return true;
                plugin.reloadConfig();
                sender.sendMessage("§aКонфигурация ServerCrown перезагружена.");
            }
            default -> sender.sendMessage("Использование: /crown <give|reset|info|reload>");
        }
        return true;
    }

    private boolean admin(CommandSender sender) {
        if (sender.hasPermission("crown.admin")) return true;
        sender.sendMessage("§cНедостаточно прав. Требуется crown.admin.");
        return false;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            List<String> options = sender.hasPermission("crown.admin")
                    ? List.of("give", "reset", "info", "reload") : List.of("info");
            return options.stream().filter(s -> s.startsWith(args[0].toLowerCase())).toList();
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("give") && sender.hasPermission("crown.admin")) {
            return Bukkit.getOnlinePlayers().stream().map(Player::getName)
                    .filter(name -> name.toLowerCase().startsWith(args[1].toLowerCase())).toList();
        }
        return new ArrayList<>();
    }
}
