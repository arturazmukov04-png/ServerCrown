package com.servercrown;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.java.JavaPlugin;

public final class ServerCrownPlugin extends JavaPlugin {
    private CrownManager crownManager;
    private NamespacedKey markerKey;
    private NamespacedKey serialKey;
    private final MiniMessage miniMessage = MiniMessage.miniMessage();

    @Override
    public void onEnable() {
        saveDefaultConfig();
        markerKey = new NamespacedKey(this, "server_crown");
        serialKey = new NamespacedKey(this, "crown_serial");
        crownManager = new CrownManager(this, markerKey, serialKey);
        crownManager.load();

        getServer().getPluginManager().registerEvents(new CrownListener(this), this);
        CrownCommand crownCommand = new CrownCommand(this);
        PluginCommand command = getCommand("crown");
        if (command != null) {
            command.setExecutor(crownCommand);
            command.setTabCompleter(crownCommand);
        }

        Bukkit.getScheduler().runTaskTimer(this, crownManager::tick, 20L, 20L);
        getLogger().info("ServerCrown enabled. Serial: " + crownManager.getSerial());
    }

    @Override
    public void onDisable() {
        if (crownManager != null) crownManager.restorePlayerListNames();
    }

    public CrownManager crowns() { return crownManager; }
    public NamespacedKey markerKey() { return markerKey; }
    public NamespacedKey serialKey() { return serialKey; }

    public Component message(String key) {
        String raw = getConfig().getString("messages." + key, "");
        return miniMessage.deserialize(raw);
    }

    public Component message(String key, String... replacements) {
        String raw = getConfig().getString("messages." + key, "");
        for (int i = 0; i + 1 < replacements.length; i += 2) {
            raw = raw.replace(replacements[i], replacements[i + 1]);
        }
        return miniMessage.deserialize(raw);
    }

    public void broadcast(String key, String... replacements) {
        Bukkit.broadcast(message(key, replacements));
    }

    public void send(org.bukkit.command.CommandSender sender, String key, String... replacements) {
        sender.sendMessage(message(key, replacements));
    }
}
