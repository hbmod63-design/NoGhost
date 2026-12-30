package me.hitsync;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.plugin.java.JavaPlugin;

public class Hitsync extends JavaPlugin implements Listener {

    private BotManager bots;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        bots = new BotManager(this);
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getPluginManager().registerEvents(bots, this);
        applyAll();
    }

    @Override
    public void onDisable() {
        if (bots != null) bots.removeAll();
        Bukkit.getOnlinePlayers().forEach(p -> setAttackSpeed(p, 4.0));
    }

    private boolean active() {
        return getConfig().getBoolean("enabled") && getConfig().getInt("level") > 0;
    }

    private void apply(Player p) {
        boolean noCooldown = active() && getConfig().getBoolean("hitdamage");
        setAttackSpeed(p, noCooldown ? 1024.0 : 4.0);
    }

    private void applyAll() {
        Bukkit.getOnlinePlayers().forEach(this::apply);
    }

    private void setAttackSpeed(Player p, double value) {
        AttributeInstance a = p.getAttribute(Attribute.GENERIC_ATTACK_SPEED);
        if (a != null) a.setBaseValue(value);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) { apply(e.getPlayer()); }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        setAttackSpeed(e.getPlayer(), 4.0);
        bots.remove(e.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent e) {
        Bukkit.getScheduler().runTask(this, () -> apply(e.getPlayer()));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent e) {
        if (!active() || !(e.getDamager() instanceof Player)) return;
        if (e.getCause() != EntityDamageEvent.DamageCause.ENTITY_ATTACK) return;
        if (!(e.getEntity() instanceof LivingEntity victim)) return;
        if (!(victim instanceof Player) && !bots.isBot(victim)) return;

        int level = getConfig().getInt("level");
        // level 1 = 10 ticks between hits, level 9 = 2 ticks
        Bukkit.getScheduler().runTask(this, () -> victim.setNoDamageTicks(20 - level));
    }

    @EventHandler(ignoreCancelled = true)
    public void onSweep(EntityDamageByEntityEvent e) {
        if (active() && e.getCause() == EntityDamageEvent.DamageCause.ENTITY_SWEEP_ATTACK) {
            e.setCancelled(true);
        }
    }

    private void msg(CommandSender s, String text) {
        s.sendMessage(ChatColor.translateAlternateColorCodes('&',
                "&8[&b&lHit&d&lsync&8] &r" + text));
    }

    private void save(String key, Object value) {
        getConfig().set(key, value);
        saveConfig();
        applyAll();
    }

    @Override
    public boolean onCommand(CommandSender s, Command cmd, String label, String[] args) {
        String arg = args.length > 0 ? args[0].toLowerCase() : "";
        switch (cmd.getName()) {
            case "pvpsystem" -> {
                try {
                    int level = Integer.parseInt(arg);
                    if (level < 0 || level > 9) throw new NumberFormatException();
                    save("level", level);
                    msg(s, level == 0 ? "&eCombat restored to &fvanilla&e."
                            : "&aHit speed set to level &b" + level + "&a.");
                } catch (NumberFormatException ex) {
                    msg(s, "&cUsage: &f/pvpsystem <0-9>");
                }
            }
            case "hitsync" -> {
                if (arg.equals("reload")) {
                    reloadConfig();
                    applyAll();
                    msg(s, "&aConfiguration reloaded.");
                } else if (arg.equals("on") || arg.equals("off")) {
                    save("enabled", arg.equals("on"));
                    msg(s, arg.equals("on") ? "&aHitsync enabled." : "&cHitsync disabled.");
                } else msg(s, "&cUsage: &f/hitsync <on|off|reload>");
            }
            case "hitdamage" -> {
                if (arg.equals("on") || arg.equals("off")) {
                    save("hitdamage", arg.equals("on"));
                    msg(s, arg.equals("on") ? "&aFull damage on every hit: &lON"
                            : "&eCooldown-based damage restored.");
                } else msg(s, "&cUsage: &f/hitdamage <on|off>");
            }
            case "addbot", "removebot" -> {
                if (!(s instanceof Player p)) {
                    msg(s, "&cPlayers only.");
                } else if (cmd.getName().equals("addbot")) {
                    bots.add(p);
                    msg(p, "&aBot spawned. &7Right-click it for options.");
                } else {
                    msg(p, bots.remove(p.getUniqueId()) ? "&eBot removed." : "&cYou have no bot.");
                }
            }
        }
        return true;
    }
}
