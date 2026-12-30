package me.hitsync;

import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.util.Vector;

import java.util.*;

public class BotManager implements Listener {

    private static class Bot {
        Zombie body;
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
    private final Map<UUID, Bot> bots = new HashMap<>();

    public BotManager(Hitsync plugin) {
        this.plugin = plugin;
        Bukkit.getScheduler().runTaskTimer(plugin, this::fly, 1L, 1L);
    }

    public void add(Player p) {
        remove(p.getUniqueId());

        ItemStack head = new ItemStack(Material.PLAYER_HEAD);
        SkullMeta skull = (SkullMeta) head.getItemMeta();
        skull.setOwningPlayer(p);
        head.setItemMeta(skull);

        Location loc = p.getLocation().add(p.getLocation().getDirection().setY(0).multiply(2));
        Bot bot = new Bot();
        bot.body = p.getWorld().spawn(loc, Zombie.class, z -> {
            z.setAdult();
            z.setAware(false); // no thinking, but knockback still works
            z.setShouldBurnInDay(false);
            z.setPersistent(false);
            z.setSilent(true);
            z.setCanPickupItems(false);
            z.setCustomName(ChatColor.AQUA + "HitsyncBot");
            z.setCustomNameVisible(true);
            z.getEquipment().clear();
            z.getEquipment().setHelmet(head);
        });
        bots.put(p.getUniqueId(), bot);
    }

    public boolean remove(UUID owner) {
        Bot bot = bots.remove(owner);
        if (bot == null) return false;
        bot.body.remove();
        return true;
    }

    public void removeAll() {
        new ArrayList<>(bots.keySet()).forEach(this::remove);
    }

    public boolean isBot(Entity e) {
        return find(e) != null;
    }

    private Bot find(Entity e) {
        for (Bot b : bots.values()) {
            if (b.body.equals(e)) return b;
        }
        return null;
    }

    // The bot never takes real damage
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDamage(EntityDamageEvent e) {
        if (isBot(e.getEntity())) e.setDamage(0);
    }

    @EventHandler
    public void onTransform(EntityTransformEvent e) {
        if (isBot(e.getEntity())) e.setCancelled(true);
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
        Zombie body = menu.bot.body;
        if (!body.isValid()) return;
        Player p = (Player) e.getWhoClicked();

        if (it.getType() == Material.ELYTRA) {
            body.getEquipment().setChestplate(new ItemStack(Material.ELYTRA));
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
            if (bot.speed == 0 || !bot.body.isValid()) continue;
            Location next = bot.body.getLocation()
                    .add(bot.dir.clone().multiply(bot.speed / 20.0));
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
            bot.body.teleport(next);
            bot.body.setGliding(true);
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
