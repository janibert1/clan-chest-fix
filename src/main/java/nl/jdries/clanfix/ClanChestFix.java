package nl.jdries.clanfix;

import org.bukkit.plugin.java.JavaPlugin;

public class ClanChestFix extends JavaPlugin {
    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(new ChestSyncListener(this), this);
        getLogger().info("ClanChestFix enabled.");
    }
}
