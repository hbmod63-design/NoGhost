package me.hitsync;

import net.citizensnpcs.api.CitizensAPI;
import net.citizensnpcs.api.npc.MemoryNPCDataStore;
import net.citizensnpcs.api.npc.NPC;
import net.citizensnpcs.api.npc.NPCRegistry;
import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.util.Vector;

import java.util.*;

public class BotManager implements Listener {

    private static class Bot {
        NPC npc;
        Vector dir;
        double speed; // blocks per second, 0 = not flying
    }

    private static class Menu implements InventoryHolder {
        final Bot bot;
        Inventory inv;
        Menu(Bot bot) { this.bot = bot; }
        public Inventory getInventory() { return inv; }
    }

    private final Hitsync plugin;
    private final NPCRegistry registry =
            CitizensAPI.createAnonymousNPCRegistry(new MemoryNPCDataStore());
    private final Map<UUID, Bot> bots = new HashMap<>();

    public BotManager(Hitsync plugin) {
        this.plugin = plugin;
        Bukkit.getScheduler().runTaskTimer(plugin, this::fly, 1L, 1L);
    }

    public void add(Player p) {
        remove(p.getUniqueId());
        Bot bot = new Bot();
        bot.npc = registry.createNPC(EntityType.PLAYER, "HitsyncBot");
        bot.npc.setProtected(false);
        bot.npc.spawn(p.getLocation().add(p.getLocation().getDirection().setY(0).multiply(2)));
        bots.put(p.getUniqueId(), bot);
    }

    public boolean remove(UUID owner) {
        Bot bot = bots.remove(owner);
        if (bot == null) return false;
        bot.npc.destroy();
        return true;
    }

    public void removeAll() {
        new ArrayList<>(bots.keySet()).forEach(this::remove);
    }

    private Bot find(Entity e) {
        for (Bot b : bots.values()) {
            if (b.npc.isSpawned() && b.npc.getEntity().equals(e)) return b;
        }
        return null;
    }

    // The bot never takes real damage
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDamage(EntityDamageEvent e) {
        if (find(e.getEntity()) != null) e.setDamage(0);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onKnockback(EntityDamageByEntityEvent e) {
        Bot bot = find(e.getEntity());
        if (bot == null || bot.speed > 0 || !(e.getDamager() instanceof Player p)) return;
        Entity target = e.getEntity();
        Vector kb = p.getLocation().getDirection().setY(0).normalize()
                .multiply(p.isSprinting() ? 0.8 : 0.4).setY(0.36);
        Bukkit.getScheduler().runTask(plugin, () -> target.setVelocity(kb));
    }

    @EventHandler
    public void onClickBot(PlayerInteractEntityEvent e) {
        if (e.getHand() != EquipmentSlot.HAND) return;
        Bot bot = find(e.getRightClicked());
        if (bot == null || !e.getPlayer().hasPermission("hitsync.admin")) return;
        e.setCancelled(true);
        Menu menu = create(bot, "Bot Menu");
        menu.inv.setItem(13, item(Material.ELYTRA, "&d&lEquip Elytra"));
        e.getPlayer().openInventory(menu.inv);
    }

    @EventHandler
    public void onMenu(InventoryClickEvent e) {
        if (!(e.getInventory().getHolder() instanceof Menu menu)) return;
        e.setCancelled(true);
        ItemStack it = e.getCurrentItem();
        if (it == null || e.getClickedInventory() != menu.inv) return;
        if (!menu.bot.npc.isSpawned()) return;
        Player p = (Player) e.getWhoClicked();
        Player body = (Player) menu.bot.npc.getEntity();

        if (it.getType() == Material.ELYTRA) {
            body.getInventory().setChestplate(new ItemStack(Material.ELYTRA));
            Menu speeds = create(menu.bot, "Flight Speed");
            int slot = 10;
            for (int s : new int[]{1, 5, 10, 15}) {
                speeds.inv.setItem(slot, item(Material.FIREWORK_ROCKET, "&bSpeed &l" + s));
                slot += 2;
            }
            speeds.inv.setItem(22, item(Material.BARRIER, "&cStop"));
            Bukkit.getScheduler().runTask(plugin, () -> p.openInventory(speeds.inv));
            return;
        }

        if (it.getType() == Material.BARRIER) {
            menu.bot.speed = 0;
            body.setGliding(false);
            body.setGravity(true);
        } else if (it.getType() == Material.FIREWORK_ROCKET) {
            if (menu.bot.speed == 0) body.teleport(body.getLocation().add(0, 1.5, 0));
            menu.bot.dir = p.getLocation().getDirection().setY(0).normalize();
            menu.bot.speed = new int[]{1, 5, 10, 15}[(e.getSlot() - 10) / 2];
            body.setGravity(false);
        }
        Bukkit.getScheduler().runTask(plugin, () -> p.closeInventory());
    }

    @EventHandler
    public void onGlide(EntityToggleGlideEvent e) {
        Bot bot = find(e.getEntity());
        if (bot != null && bot.speed > 0 && !e.isGliding()) e.setCancelled(true);
    }

    private void fly() {
        for (Bot bot : bots.values()) {
            if (bot.speed == 0 || !bot.npc.isSpawned()) continue;
            Player body = (Player) bot.npc.getEntity();
            Location next = body.getLocation().add(bot.dir.clone().multiply(bot.speed / 20.0));
            Location ahead = next.clone().add(bot.dir.clone().multiply(0.6));

            boolean blocked = !ahead.getWorld().isChunkLoaded(
                    ahead.getBlockX() >> 4, ahead.getBlockZ() >> 4)
                    || !ahead.getBlock().isPassable()
                    || !ahead.clone().add(0, 0.5, 0).getBlock().isPassable();
            if (blocked) {
                bot.dir.multiply(-1); // bounce back
                continue;
            }
            next.setDirection(bot.dir);
            body.teleport(next);
            body.setGliding(true);
        }
    }

    private Menu create(Bot bot, String title) {
        Menu m = new Menu(bot);
        m.inv = Bukkit.createInventory(m, 27, title);
        return m;
    }

    private ItemStack item(Material type, String name) {
        ItemStack i = new ItemStack(type);
        ItemMeta meta = i.getItemMeta();
        meta.setDisplayName(ChatColor.translateAlternateColorCodes('&', name));
        i.setItemMeta(meta);
        return i;
    }
}
