package com.servercrown;

import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.*;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;

public final class CrownListener implements Listener {
    private final ServerCrownPlugin plugin;
    private final CrownManager crowns;

    CrownListener(ServerCrownPlugin plugin) {
        this.plugin = plugin;
        this.crowns = plugin.crowns();
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        Bukkit.getScheduler().runTask(plugin, () -> {
            // Remove marked items from an obsolete serial; keep the one registered by data.yml.
            for (int slot = 0; slot < player.getInventory().getSize(); slot++) {
                ItemStack item = player.getInventory().getItem(slot);
                if (crowns.isCrown(item) && !crowns.isCurrentCrown(item)) {
                    player.getInventory().setItem(slot, null);
                }
            }
            deduplicateLoadedCopies();
            if (crowns.wearsCrown(player) || crowns.hasCrownInInventory(player)) {
                crowns.setOwner(player.getUniqueId());
            }
        });
    }

    @EventHandler
    public void onPickup(EntityPickupItemEvent event) {
        ItemStack stack = event.getItem().getItemStack();
        if (!crowns.isCrown(stack)) return;
        if (!crowns.exists() || !crowns.isCurrentCrown(stack)) {
            event.setCancelled(true);
            event.getItem().remove();
            return;
        }
        if (event.getEntity() instanceof Player player) {
            crowns.setOwner(player.getUniqueId());
            Bukkit.getScheduler().runTask(plugin, () -> deduplicate(player));
        } else {
            event.setCancelled(true);
        }
    }


    private void deduplicateLoadedCopies() {
        boolean kept = false;
        // Prefer an online player's copy, then remove every additional loaded copy.
        for (Player online : Bukkit.getOnlinePlayers()) {
            for (int slot = 0; slot < online.getInventory().getSize(); slot++) {
                ItemStack stack = online.getInventory().getItem(slot);
                if (!crowns.isCrown(stack)) continue;
                if (!crowns.isCurrentCrown(stack) || kept) online.getInventory().setItem(slot, null);
                else kept = true;
            }
        }
        for (World world : Bukkit.getWorlds()) {
            for (Item dropped : world.getEntitiesByClass(Item.class)) {
                if (!crowns.isCrown(dropped.getItemStack())) continue;
                if (!crowns.isCurrentCrown(dropped.getItemStack()) || kept) dropped.remove();
                else kept = true;
            }
        }
    }

    private void deduplicate(Player player) {
        boolean kept = false;
        for (int slot = 0; slot < player.getInventory().getSize(); slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (!crowns.isCrown(stack)) continue;
            if (!crowns.isCurrentCrown(stack) || kept) player.getInventory().setItem(slot, null);
            else kept = true;
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        Location location = player.getLocation().clone();
        List<ItemStack> crownItems = new ArrayList<>();
        for (int slot = 0; slot < player.getInventory().getSize(); slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (crowns.isCrown(stack)) {
                crownItems.add(stack.clone());
                player.getInventory().setItem(slot, null);
            }
        }
        if (crowns.isCrown(player.getItemOnCursor())) {
            crownItems.add(player.getItemOnCursor().clone());
            player.setItemOnCursor(null);
        }
        if (!crownItems.isEmpty()) {
            crownItems.forEach(item -> player.getWorld().dropItemNaturally(location, item));
            crowns.clearOwner();
            plugin.broadcast("quit-drop", "%world%", location.getWorld().getName(),
                    "%x%", String.valueOf(location.getBlockX()), "%y%", String.valueOf(location.getBlockY()),
                    "%z%", String.valueOf(location.getBlockZ()));
        }
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        Player player = event.getEntity();
        List<ItemStack> drops = event.getDrops();
        boolean found = false;
        for (ItemStack item : drops) if (crowns.isCurrentCrown(item)) found = true;

        if (crowns.isCurrentCrown(player.getInventory().getHelmet()) && !found) {
            drops.add(player.getInventory().getHelmet().clone());
            player.getInventory().setHelmet(null);
            found = true;
        }
        for (ItemStack item : new ArrayList<>(drops)) {
            if (crowns.isCrown(item) && !crowns.isCurrentCrown(item)) drops.remove(item);
        }
        if (found) {
            Location loc = player.getLocation();
            crowns.clearOwner();
            loc.getWorld().strikeLightningEffect(loc);
            plugin.broadcast("death-drop", "%world%", loc.getWorld().getName(),
                    "%x%", String.valueOf(loc.getBlockX()), "%y%", String.valueOf(loc.getBlockY()),
                    "%z%", String.valueOf(loc.getBlockZ()));
        }
    }

    @EventHandler
    public void onMobDeath(EntityDeathEvent event) {
        if (!(event.getEntity() instanceof Mob mob)) return;
        Player killer = mob.getKiller();
        if (killer == null || !crowns.wearsCrown(killer)) return;
        event.setDroppedExp(event.getDroppedExp() * 2);
        if (crowns.rollMidasDrop()) {
            event.getDrops().add(new ItemStack(Material.GOLD_NUGGET));
        }
    }

    @EventHandler
    public void onAbility(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_AIR && event.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        Player player = event.getPlayer();
        if (!player.isSneaking() || !crowns.wearsCrown(player)) return;
        event.setCancelled(true);
        if (crowns.isOnCooldown(player)) {
            plugin.send(player, "shout-cooldown", "%time%", String.valueOf(crowns.cooldownRemaining(player)));
            return;
        }
        useShout(player);
    }

    private void useShout(Player owner) {
        double radius = plugin.getConfig().getDouble("crown.shout.radius", 6.0);
        double knockback = plugin.getConfig().getDouble("crown.shout.knockback", 1.5);
        int weakness = plugin.getConfig().getInt("crown.shout.weakness-seconds", 4);
        for (Entity entity : owner.getNearbyEntities(radius, radius, radius)) {
            if (!(entity instanceof LivingEntity target) || target.equals(owner) || target.isDead()) continue;
            if (target instanceof Player other && crowns.isSameTeam(owner, other)) continue;
            Vector direction = target.getLocation().toVector().subtract(owner.getLocation().toVector());
            if (direction.lengthSquared() < 0.001) direction = owner.getLocation().getDirection();
            direction.normalize().multiply(knockback).setY(0.35);
            target.setVelocity(direction);
            target.addPotionEffect(new PotionEffect(PotionEffectType.WEAKNESS, weakness * 20, 0, true, true, true));
        }

        owner.addPotionEffect(new PotionEffect(PotionEffectType.ABSORPTION,
                plugin.getConfig().getInt("crown.shout.absorption-seconds", 10) * 20, 1, true, true, true));
        owner.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION,
                plugin.getConfig().getInt("crown.shout.regeneration-seconds", 4) * 20, 1, true, true, true));
        Location center = owner.getLocation().add(0, 1, 0);
        owner.getWorld().spawnParticle(Particle.DUST, center, 90, 2.5, 1.0, 2.5,
                new Particle.DustOptions(Color.fromRGB(255, 190, 25), 1.4f));
        owner.getWorld().spawnParticle(Particle.WAX_OFF, center, 45, 2, 1, 2, 0.1);
        owner.getWorld().playSound(owner.getLocation(), Sound.ENTITY_ENDER_DRAGON_GROWL, 0.65f, 1.35f);
        owner.getWorld().playSound(owner.getLocation(), Sound.BLOCK_BEACON_POWER_SELECT, 1f, 0.8f);
        crowns.startCooldown(owner);
        plugin.send(owner, "shout-used");
    }

    // Protect crown items from fire, lava, explosions and the normal despawn timer.
    @EventHandler
    public void onItemDamage(EntityDamageEvent event) {
        if (event.getEntity() instanceof Item item && crowns.isCrown(item.getItemStack())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onItemDespawn(ItemDespawnEvent event) {
        if (crowns.isCrown(event.getEntity().getItemStack())) event.setCancelled(true);
    }

    @EventHandler
    public void onCombust(EntityCombustEvent event) {
        if (event.getEntity() instanceof Item item && crowns.isCrown(item.getItemStack())) {
            event.setCancelled(true);
        }
    }

    // Stop moving crown items into storage inventories (including hopper transfers).
    @EventHandler(ignoreCancelled = true)
    public void onInventoryClick(InventoryClickEvent event) {
        if (crowns.isCrown(event.getCurrentItem()) || crowns.isCrown(event.getCursor())) {
            if (event.getClickedInventory() != null && event.getClickedInventory().equals(event.getView().getTopInventory())) {
                event.setCancelled(true);
            } else if (event.isShiftClick() && crowns.isCrown(event.getCurrentItem())) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onInventoryDrag(InventoryDragEvent event) {
        if (!crowns.isCrown(event.getOldCursor())) return;
        int topSize = event.getView().getTopInventory().getSize();
        if (event.getRawSlots().stream().anyMatch(slot -> slot < topSize)) event.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onHopperMove(InventoryMoveItemEvent event) {
        if (crowns.isCrown(event.getItem())) event.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onHopperPickup(InventoryPickupItemEvent event) {
        if (crowns.isCrown(event.getItem().getItemStack())) event.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onArmorStand(PlayerArmorStandManipulateEvent event) {
        if (crowns.isCrown(event.getPlayerItem())) event.setCancelled(true);
        if (crowns.isCrown(event.getArmorStandItem())) event.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onEntityInteract(PlayerInteractEntityEvent event) {
        if (crowns.isCrown(event.getPlayer().getInventory().getItemInMainHand())
                || crowns.isCrown(event.getPlayer().getInventory().getItemInOffHand())) {
            if (event.getRightClicked() instanceof ItemFrame || event.getRightClicked() instanceof GlowItemFrame) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) {
        ItemStack stack = event.getItemDrop().getItemStack();
        if (crowns.isCrown(stack) && !crowns.isCurrentCrown(stack)) event.setCancelled(true);
    }
}
