package nl.jdries.clanfix;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.plugin.Plugin;

import java.io.File;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

public class ChestSyncListener implements Listener {

    private final ClanChestFix plugin;
    // stripped title → the one shared Inventory object all viewers use
    private final Map<String, Inventory> openChests = new HashMap<>();
    // players currently being redirected — prevents InventoryOpenEvent re-entry
    private final Set<UUID> redirecting = new HashSet<>();

    // prefix (lowercase) → member count, refreshed async every 60s
    private final AtomicReference<Map<String, Integer>> memberCountCache = new AtomicReference<>(new HashMap<>());

    public ChestSyncListener(ClanChestFix plugin) {
        this.plugin = plugin;
        // Populate cache immediately (async) so first chest open is fast
        refreshCacheAsync();
        // Re-read clans.yml async every 60 seconds to pick up membership changes
        Bukkit.getScheduler().runTaskTimerAsynchronously(plugin, this::refreshCacheAsync, 1200L, 1200L);
    }

    private void refreshCacheAsync() {
        Plugin clansPlugin = Bukkit.getPluginManager().getPlugin("Clans");
        if (clansPlugin == null) return;
        File clansFile = new File(clansPlugin.getDataFolder(), "clans.yml");
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(clansFile);
        ConfigurationSection clans = yaml.getConfigurationSection("clans");
        if (clans == null) return;
        Map<String, Integer> cache = new HashMap<>();
        for (String key : clans.getKeys(false)) {
            ConfigurationSection clan = clans.getConfigurationSection(key);
            if (clan == null) continue;
            String prefix = clan.getString("prefix", "").toLowerCase();
            if (prefix.isEmpty()) continue;
            int count = clan.getString("leader", "").isEmpty() ? 0 : 1;
            List<?> coLeaders = clan.getList("co_leader");
            if (coLeaders != null) count += coLeaders.size();
            List<?> members = clan.getList("members");
            if (members != null) count += members.size();
            cache.put(prefix, count);
        }
        memberCountCache.set(cache);
    }

    /** Returns total member count from the in-memory cache (no disk I/O). */
    private int getClanMemberCount(String clanPrefix) {
        Integer count = memberCountCache.get().get(clanPrefix.toLowerCase());
        return count != null ? count : -1;
    }

    /**
     * Intercept clan chest opens at LOWEST priority (before any other plugin acts).
     * Blocks access for solo clans (< 2 members), then ensures all concurrent
     * viewers share one live Inventory object to eliminate dupe windows.
     */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onInventoryOpen(InventoryOpenEvent event) {
        if (!(event.getPlayer() instanceof Player player)) return;
        if (redirecting.contains(player.getUniqueId())) return;

        String title = ChatColor.stripColor(event.getView().getTitle());
        if (!title.endsWith(" Clan Chest")) return;

        // Block solo clan chests
        String clanPrefix = title.substring(0, title.length() - " Clan Chest".length());
        int memberCount = getClanMemberCount(clanPrefix);
        if (memberCount == 1) {
            event.setCancelled(true);
            player.sendMessage(ChatColor.RED + "The clan chest requires at least 2 clan members.");
            return;
        }

        Inventory existing = openChests.get(title);
        if (existing != null && existing != event.getInventory()) {
            // Another viewer already has this chest open — redirect to their shared inventory.
            event.setCancelled(true);
            redirecting.add(player.getUniqueId());
            Bukkit.getScheduler().runTask(plugin, () -> {
                redirecting.remove(player.getUniqueId());
                if (!player.isOnline()) return;
                // Re-register in case the last viewer closed during this one-tick delay.
                openChests.putIfAbsent(title, existing);
                player.openInventory(existing);
            });
        } else {
            // First viewer — register this inventory as the shared instance.
            openChests.put(title, event.getInventory());
        }
    }

    /**
     * Clean up the shared inventory reference once the last viewer closes.
     * Clans saves on InventoryCloseEvent at default priority; we run at MONITOR
     * (after Clans) and simply drop the map entry when nobody is left.
     */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onInventoryClose(InventoryCloseEvent event) {
        String title = ChatColor.stripColor(event.getView().getTitle());
        if (!title.endsWith(" Clan Chest")) return;

        boolean anyOtherViewer = event.getPlayer().getServer().getOnlinePlayers().stream()
                .filter(p -> !p.equals(event.getPlayer()))
                .anyMatch(p -> ChatColor.stripColor(p.getOpenInventory().getTitle()).equals(title));

        if (!anyOtherViewer) {
            openChests.remove(title);
        }
    }
}
