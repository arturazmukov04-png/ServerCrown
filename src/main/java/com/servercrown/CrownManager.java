package com.servercrown;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.*;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.io.File;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

public final class CrownManager {
    private final ServerCrownPlugin plugin;
    private final NamespacedKey markerKey, serialKey;
    private final File dataFile;
    private org.bukkit.configuration.file.YamlConfiguration data;
    private UUID owner;
    private String serial;
    private boolean exists;
    private final Map<UUID, Long> cooldowns = new HashMap<>();
    private final Map<UUID, Component> originalNames = new HashMap<>();

    CrownManager(ServerCrownPlugin plugin, NamespacedKey markerKey, NamespacedKey serialKey) {
        this.plugin = plugin;
        this.markerKey = markerKey;
        this.serialKey = serialKey;
        this.dataFile = new File(plugin.getDataFolder(), "data.yml");
    }

    void load() {
        if (!plugin.getDataFolder().exists()) plugin.getDataFolder().mkdirs();
        data = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(dataFile);
        serial = data.getString("crown.serial");
        if (serial == null || serial.isBlank()) serial = UUID.randomUUID().toString();
        String ownerText = data.getString("crown.owner");
        owner = ownerText == null || ownerText.isBlank() ? null : parseUuid(ownerText);
        exists = data.getBoolean("crown.exists", false);
        save();
    }

    private UUID parseUuid(String value) {
        try { return UUID.fromString(value); } catch (IllegalArgumentException ex) { return null; }
    }

    void save() {
        data.set("crown.serial", serial);
        data.set("crown.owner", owner == null ? null : owner.toString());
        data.set("crown.exists", exists);
        try { data.save(dataFile); } catch (Exception ex) {
            plugin.getLogger().severe("Не удалось сохранить data.yml: " + ex.getMessage());
        }
    }

    public String getSerial() { return serial; }
    public UUID getOwner() { return owner; }
    public boolean exists() { return exists; }

    public boolean isCrown(ItemStack item) {
        if (item == null || item.getType() != Material.GOLDEN_HELMET || !item.hasItemMeta()) return false;
        ItemMeta meta = item.getItemMeta();
        Byte marker = meta.getPersistentDataContainer().get(markerKey, PersistentDataType.BYTE);
        return marker != null && marker == (byte) 1;
    }

    public boolean isCurrentCrown(ItemStack item) {
        if (!isCrown(item)) return false;
        String itemSerial = item.getItemMeta().getPersistentDataContainer()
                .get(serialKey, PersistentDataType.STRING);
        return serial.equals(itemSerial);
    }

    public ItemStack createCrown() {
        ItemStack item = new ItemStack(Material.GOLDEN_HELMET);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(MiniMessage.miniMessage().deserialize("<gold><bold>Корона Правителя</bold></gold>"));
        meta.lore(List.of(
                MiniMessage.miniMessage().deserialize("<gray>Единственная корона этого сервера</gray>"),
                MiniMessage.miniMessage().deserialize("<gold>Серийный ID: " + serial + "</gold>")
        ));
        meta.setUnbreakable(true);
        meta.setCustomModelData(plugin.getConfig().getInt("crown.custom-model-data", 1005));
        meta.getPersistentDataContainer().set(markerKey, PersistentDataType.BYTE, (byte) 1);
        meta.getPersistentDataContainer().set(serialKey, PersistentDataType.STRING, serial);
        item.setItemMeta(meta);
        return item;
    }

    public boolean give(Player player) {
        if (exists) return false;
        exists = true;
        owner = player.getUniqueId();
        save();
        Map<Integer, ItemStack> leftovers = player.getInventory().addItem(createCrown());
        leftovers.values().forEach(stack -> player.getWorld().dropItemNaturally(player.getLocation(), stack));
        return true;
    }

    public void reset() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            removeFromInventory(player);
        }
        for (World world : Bukkit.getWorlds()) {
            for (Item entity : world.getEntitiesByClass(Item.class)) {
                if (isCrown(entity.getItemStack())) entity.remove();
            }
        }
        owner = null;
        exists = false;
        cooldowns.clear();
        save();
        refreshAllNames();
    }

    public void removeFromInventory(Player player) {
        for (int slot = 0; slot < player.getInventory().getSize(); slot++) {
            ItemStack item = player.getInventory().getItem(slot);
            if (isCrown(item)) player.getInventory().setItem(slot, null);
        }
        ItemStack cursor = player.getItemOnCursor();
        if (isCrown(cursor)) player.setItemOnCursor(null);
    }

    public boolean wearsCrown(Player player) {
        return isCurrentCrown(player.getInventory().getHelmet());
    }

    public boolean hasCrownInInventory(Player player) {
        for (ItemStack item : player.getInventory().getContents()) {
            if (isCurrentCrown(item)) return true;
        }
        return isCurrentCrown(player.getItemOnCursor());
    }

    public void setOwner(UUID uuid) {
        owner = uuid;
        exists = true;
        save();
    }

    public void clearOwner() {
        owner = null;
        save();
    }

    public void tick() {
        long now = System.currentTimeMillis();
        for (Player player : Bukkit.getOnlinePlayers()) {
            boolean wearing = wearsCrown(player);
            if (wearing) {
                rememberName(player);
                player.addPotionEffect(new PotionEffect(PotionEffectType.STRENGTH, 60, 0, true, false, true));
                player.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE, 60, 0, true, false, true));
                int interval = Math.max(1, plugin.getConfig().getInt("crown.passive-particle-interval-ticks", 10));
                if (Bukkit.getCurrentTick() % interval == 0) {
                    player.getWorld().spawnParticle(Particle.WAX_OFF, player.getLocation().add(0, 1.0, 0),
                            8, 0.35, 0.45, 0.35, 0.02);
                    player.getWorld().spawnParticle(Particle.DUST, player.getLocation().add(0, 1.2, 0),
                            5, 0.3, 0.4, 0.3, new Particle.DustOptions(Color.fromRGB(255, 190, 30), 1.0f));
                }
                Component base = originalNames.getOrDefault(player.getUniqueId(), Component.text(player.getName()));
                player.playerListName(MiniMessage.miniMessage().deserialize("<gold>👑 </gold>").append(base));
            } else {
                restoreName(player);
            }

            Long until = cooldowns.get(player.getUniqueId());
            if (until != null) {
                long seconds = Math.max(0, (until - now + 999) / 1000);
                if (seconds > 0) {
                    player.sendActionBar(MiniMessage.miniMessage().deserialize(
                            "<gold>Крик Правителя: <white>" + seconds + " сек.</white></gold>"));
                } else {
                    cooldowns.remove(player.getUniqueId());
                    player.sendActionBar(plugin.message("shout-ready"));
                }
            }
        }

        // Item entities are checked continuously so a crown cannot remain in the void.
        for (World world : Bukkit.getWorlds()) {
            for (Item item : world.getEntitiesByClass(Item.class)) {
                if (!isCurrentCrown(item.getItemStack())) continue;
                if (item.getLocation().getY() < -64) {
                    Location spawn = world.getSpawnLocation();
                    item.teleport(spawn.clone().add(0.5, 1, 0.5));
                    plugin.broadcast("void-return");
                }
            }
        }
    }

    private void rememberName(Player player) {
        originalNames.putIfAbsent(player.getUniqueId(), player.playerListName());
    }

    private void restoreName(Player player) {
        Component original = originalNames.remove(player.getUniqueId());
        if (original != null) player.playerListName(original);
    }

    public void refreshAllNames() {
        for (Player player : Bukkit.getOnlinePlayers()) restoreName(player);
    }

    public void restorePlayerListNames() { refreshAllNames(); }

    public boolean isOnCooldown(Player player) {
        Long until = cooldowns.get(player.getUniqueId());
        return until != null && until > System.currentTimeMillis();
    }

    public long cooldownRemaining(Player player) {
        Long until = cooldowns.get(player.getUniqueId());
        return until == null ? 0 : Math.max(0, (until - System.currentTimeMillis() + 999) / 1000);
    }

    public void startCooldown(Player player) {
        cooldowns.put(player.getUniqueId(), System.currentTimeMillis()
                + plugin.getConfig().getLong("crown.shout.cooldown-seconds", 45) * 1000L);
    }

    public boolean rollMidasDrop() {
        double chance = plugin.getConfig().getDouble("crown.midas.nugget-drop-chance", 0.25);
        return ThreadLocalRandom.current().nextDouble() < Math.max(0, Math.min(1, chance));
    }

    public boolean isSameTeam(Player a, Player b) {
        if (a.getScoreboard() == null || b.getScoreboard() == null) return false;
        org.bukkit.scoreboard.Team ta = a.getScoreboard().getEntryTeam(a.getName());
        org.bukkit.scoreboard.Team tb = b.getScoreboard().getEntryTeam(b.getName());
        return ta != null && ta.equals(tb);
    }
}
