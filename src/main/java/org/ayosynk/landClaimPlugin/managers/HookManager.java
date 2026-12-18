package org.ayosynk.landClaimPlugin.managers;

import org.ayosynk.landClaimPlugin.util.FoliaScheduler;
import org.ayosynk.landClaimPlugin.LandClaimPlugin;
import org.ayosynk.landClaimPlugin.hooks.map.BlueMapHook;
import org.ayosynk.landClaimPlugin.hooks.map.DynmapHook;
import org.ayosynk.landClaimPlugin.hooks.map.Pl3xMapHook;
import org.ayosynk.landClaimPlugin.hooks.map.SquaremapHook;
import org.bukkit.Bukkit;

/**
 * Manages integrations with third-party plugins (Map plugins, WorldGuard,
 * etc.).
 */
public class HookManager {

    private final LandClaimPlugin plugin;
    private final ClaimManager claimManager;
    private final ConfigManager configManager;

    private boolean worldGuardEnabled = false;

    private BlueMapHook blueMapHook;
    private DynmapHook dynmapHook;
    private SquaremapHook squaremapHook;
    private Pl3xMapHook pl3xmapHook;

    public HookManager(LandClaimPlugin plugin, ClaimManager claimManager, ConfigManager configManager) {
        this.plugin = plugin;
        this.claimManager = claimManager;
        this.configManager = configManager;
    }

    public void init() {
        if (Bukkit.getPluginManager().isPluginEnabled("WorldGuard")) {
            worldGuardEnabled = true;
            plugin.getLogger().info("WorldGuard detected. Enabling region gap protection.");
        }

        registerEconomyPlugin();

        FoliaScheduler.runTask(plugin, () -> {
            if (Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) {
                new org.ayosynk.landClaimPlugin.hooks.papi.LandClaimExpansion(plugin).register();
                new org.ayosynk.landClaimPlugin.hooks.papi.ClaimPluginExpansion(plugin).register();
                plugin.getLogger().info("PlaceholderAPI detected. Expansions registered.");
            }
            if (configManager.getPluginConfig().maps.bluemap.enabled
                    && Bukkit.getPluginManager().getPlugin("BlueMap") != null) {
                blueMapHook = new BlueMapHook(plugin, claimManager);
                plugin.getLogger().info("BlueMap detected. Enabling map integration.");
            }
            if (configManager.getPluginConfig().maps.dynmap.enabled
                    && Bukkit.getPluginManager().getPlugin("dynmap") != null) {
                dynmapHook = new DynmapHook(plugin, claimManager);
                plugin.getLogger().info("Dynmap detected. Enabling map integration.");
            }
            if (configManager.getPluginConfig().maps.squaremap.enabled
                    && Bukkit.getPluginManager().getPlugin("squaremap") != null) {
                squaremapHook = new SquaremapHook(plugin, claimManager);
                plugin.getLogger().info("Squaremap detected. Enabling map integration.");
            }
            if (configManager.getPluginConfig().maps.pl3xmap.enabled
                    && Bukkit.getPluginManager().getPlugin("Pl3xMap") != null) {
                pl3xmapHook = new Pl3xMapHook(plugin, claimManager);
                plugin.getLogger().info("Pl3xMap detected. Enabling map integration.");
            }
        });
    }

    /** If EconomyPlugin is installed (and no other economy addon is registered), use it for all claim money. */
    private void registerEconomyPlugin() {
        if (!configManager.getPluginConfig().economyPlugin.enabled
                || Bukkit.getPluginManager().getPlugin("EconomyPlugin") == null) {
            return;
        }
        if (Bukkit.getServicesManager().load(org.ayosynk.landClaimPlugin.api.economy.EconomyBridge.class) != null) {
            plugin.getLogger().info("Another economy addon is registered; not using EconomyPlugin.");
            return;
        }
        var provider = Bukkit.getServicesManager().getRegistration(org.goros.economyPlugin.api.EconomyService.class);
        if (provider == null) {
            plugin.getLogger().warning("EconomyPlugin is installed but its EconomyService is not available.");
            return;
        }
        var bridge = new org.ayosynk.landClaimPlugin.hooks.economy.EconomyPluginBridge(plugin, provider.getProvider());
        Bukkit.getServicesManager().register(org.ayosynk.landClaimPlugin.api.economy.EconomyBridge.class, bridge,
                plugin, org.bukkit.plugin.ServicePriority.Normal);
        Bukkit.getPluginManager().registerEvents(
                new org.ayosynk.landClaimPlugin.hooks.economy.ChunkCostListener(plugin, bridge), plugin);
        plugin.getLogger().info("EconomyPlugin detected. Claim costs and /claim buy now use it.");
    }

    public boolean isWorldGuardEnabled() {
        return worldGuardEnabled;
    }

    public void refreshMapHooks() {
        if (blueMapHook != null && blueMapHook.isActive()) {
            blueMapHook.update();
        }
        if (dynmapHook != null && dynmapHook.isActive()) {
            dynmapHook.update();
        }
        if (squaremapHook != null && squaremapHook.isActive()) {
            squaremapHook.update();
        }
        if (pl3xmapHook != null && pl3xmapHook.isActive()) {
            pl3xmapHook.update();
        }
    }

    public BlueMapHook getBlueMapHook() {
        return blueMapHook;
    }

    public DynmapHook getDynmapHook() {
        return dynmapHook;
    }
}
