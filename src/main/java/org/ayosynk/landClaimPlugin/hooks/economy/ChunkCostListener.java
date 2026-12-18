package org.ayosynk.landClaimPlugin.hooks.economy;

import org.ayosynk.landClaimPlugin.LandClaimPlugin;
import org.ayosynk.landClaimPlugin.api.economy.EconomyBridge;
import org.ayosynk.landClaimPlugin.api.event.ClaimCreateEvent;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;

/**
 * Charges "economyPlugin.chunkCost" for every chunk a player claims.
 * The claim event is cancelled (and the chunk not claimed) when the player can't pay.
 */
public class ChunkCostListener implements Listener {
    private final LandClaimPlugin plugin;
    private final EconomyBridge bridge;

    public ChunkCostListener(LandClaimPlugin plugin, EconomyBridge bridge) {
        this.plugin = plugin;
        this.bridge = bridge;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onClaim(ClaimCreateEvent event) {
        double cost = plugin.getConfigManager().getPluginConfig().economyPlugin.chunkCost;
        if (cost <= 0 || event.getCreatorId() == null) {
            return;
        }
        Player player = Bukkit.getPlayer(event.getCreatorId());
        if (player == null || player.hasPermission("landclaim.admin") || player.hasPermission("landclaim.bypass.cost")) {
            return;
        }
        if (!bridge.chargePlayer(player, cost, "CLAIM_CHUNK")) {
            event.setCancelled(true);
            return;
        }
        player.sendMessage(plugin.getConfigManager().getMessage("economy.chunk-charged", "<cost>", bridge.format(cost)));
    }
}
