package org.ayosynk.landClaimPlugin.managers;

import org.ayosynk.landClaimPlugin.LandClaimPlugin;
import org.ayosynk.landClaimPlugin.config.PluginConfig;
import org.ayosynk.landClaimPlugin.models.ChunkPosition;
import org.ayosynk.landClaimPlugin.util.FoliaScheduler;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * While a player is in combat (asked through {@link CombatManager}, so any combat plugin works):
 * <ul>
 *   <li>a wall of fake blocks is shown along every claim edge near them, and</li>
 *   <li>they can't walk or teleport into any claim - their own base or someone else's - until combat ends.</li>
 * </ul>
 * The wall only exists on their screen (sendBlockChange). Players with landclaim.admin or
 * landclaim.bypass.combat are not affected.
 */
public class CombatBorderManager implements Listener {
    private final LandClaimPlugin plugin;
    private final ClaimManager claims;

    /** Wall blocks each player currently sees, so we can take them away again. */
    private final Map<UUID, Set<Location>> shown = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastWarning = new ConcurrentHashMap<>();
    private FoliaScheduler.ScheduledHandle task;

    public CombatBorderManager(LandClaimPlugin plugin, ClaimManager claims) {
        this.plugin = plugin;
        this.claims = claims;
    }

    private PluginConfig.CombatBorderConfig config() {
        return plugin.getConfigManager().getPluginConfig().combatBorder;
    }

    public void start() {
        Bukkit.getPluginManager().registerEvents(this, plugin);
        task = FoliaScheduler.runPlayerTaskTimer(plugin, this::update, 10L, 5L);
    }

    public void shutdown() {
        if (task != null) {
            task.cancel();
        }
        for (Player player : Bukkit.getOnlinePlayers()) {
            clear(player);
        }
    }

    private boolean affected(Player player) {
        return plugin.getCombatManager().isInCombat(player)
                && !player.hasPermission("landclaim.admin")
                && !player.hasPermission("landclaim.bypass.combat");
    }

    private boolean isClaimed(String world, int chunkX, int chunkZ) {
        return claims.getProfileAt(ChunkPosition.of(world, chunkX, chunkZ)) != null;
    }

    // ---- the wall ----

    private void update(Player player) {
        if (!config().enabled || !player.isOnline() || !affected(player)) {
            clear(player);
            return;
        }

        World world = player.getWorld();
        Location at = player.getLocation();
        int range = Math.max(1, config().range);
        int minX = at.getBlockX() - range, maxX = at.getBlockX() + range;
        int minZ = at.getBlockZ() - range, maxZ = at.getBlockZ() + range;
        int minY = Math.max(world.getMinHeight(), at.getBlockY() - config().wallBelow);
        int maxY = Math.min(world.getMaxHeight() - 1, at.getBlockY() + config().wallAbove);

        Material material = Material.matchMaterial(config().material);
        BlockData fake = (material != null && material.isBlock() ? material : Material.RED_STAINED_GLASS).createBlockData();

        // Wall positions: the blocks just OUTSIDE each claimed chunk, along every side that touches unclaimed land.
        Set<Location> wanted = new HashSet<>();
        for (int cx = (minX >> 4); cx <= (maxX >> 4); cx++) {
            for (int cz = (minZ >> 4); cz <= (maxZ >> 4); cz++) {
                if (!isClaimed(world.getName(), cx, cz)) {
                    continue;
                }
                int x0 = cx << 4, z0 = cz << 4;
                if (!isClaimed(world.getName(), cx, cz - 1)) addLine(wanted, world, x0, z0 - 1, 1, 0, minX, maxX, minZ, maxZ, minY, maxY);
                if (!isClaimed(world.getName(), cx, cz + 1)) addLine(wanted, world, x0, z0 + 16, 1, 0, minX, maxX, minZ, maxZ, minY, maxY);
                if (!isClaimed(world.getName(), cx - 1, cz)) addLine(wanted, world, x0 - 1, z0, 0, 1, minX, maxX, minZ, maxZ, minY, maxY);
                if (!isClaimed(world.getName(), cx + 1, cz)) addLine(wanted, world, x0 + 16, z0, 0, 1, minX, maxX, minZ, maxZ, minY, maxY);
            }
        }

        Set<Location> before = shown.getOrDefault(player.getUniqueId(), Set.of());
        for (Location location : before) {
            if (!wanted.contains(location)) {
                player.sendBlockChange(location, location.getBlock().getBlockData()); // back to the real block
            }
        }
        for (Location location : wanted) {
            if (!before.contains(location)) {
                player.sendBlockChange(location, fake);
            }
        }
        shown.put(player.getUniqueId(), wanted);
    }

    /** Adds 16 columns (a chunk edge) of wall, cut to the area around the player and to blocks that are empty. */
    private void addLine(Set<Location> out, World world, int x, int z, int dx, int dz,
                         int minX, int maxX, int minZ, int maxZ, int minY, int maxY) {
        for (int i = 0; i < 16; i++) {
            int bx = x + dx * i, bz = z + dz * i;
            if (bx < minX || bx > maxX || bz < minZ || bz > maxZ || !world.isChunkLoaded(bx >> 4, bz >> 4)) {
                continue;
            }
            for (int by = minY; by <= maxY; by++) {
                Block block = world.getBlockAt(bx, by, bz);
                if (block.getType().isAir()) { // never hide real blocks
                    out.add(block.getLocation());
                }
            }
        }
    }

    private void clear(Player player) {
        Set<Location> old = shown.remove(player.getUniqueId());
        if (old == null || !player.isOnline()) {
            return;
        }
        for (Location location : old) {
            player.sendBlockChange(location, location.getBlock().getBlockData());
        }
    }

    // ---- keeping them out ----

    /** Should this step be stopped? Only when going from unclaimed land into a claim. */
    private boolean blocksEntry(Player player, Location from, Location to) {
        if (!config().blockEntry || to == null || to.getWorld() == null || !affected(player)) {
            return false;
        }
        String world = to.getWorld().getName();
        int toX = to.getBlockX() >> 4, toZ = to.getBlockZ() >> 4;
        if (from.getWorld() != null && from.getWorld().equals(to.getWorld())
                && (from.getBlockX() >> 4) == toX && (from.getBlockZ() >> 4) == toZ) {
            return false; // same chunk
        }
        if (!isClaimed(world, toX, toZ)) {
            return false;
        }
        // Already inside claimed land (they were fighting at home): moving around in it is fine.
        return from.getWorld() == null || !from.getWorld().equals(to.getWorld())
                || !isClaimed(world, from.getBlockX() >> 4, from.getBlockZ() >> 4);
    }

    private void warn(Player player) {
        long now = System.currentTimeMillis();
        Long last = lastWarning.get(player.getUniqueId());
        if (last == null || now - last > 1500) {
            lastWarning.put(player.getUniqueId(), now);
            player.sendMessage(plugin.getConfigManager().getMessage("combat-entry-blocked"));
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        if (!event.hasChangedBlock()) {
            return;
        }
        if (blocksEntry(event.getPlayer(), event.getFrom(), event.getTo())) {
            event.setCancelled(true);
            warn(event.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        if (blocksEntry(event.getPlayer(), event.getFrom(), event.getTo())) {
            event.setCancelled(true);
            warn(event.getPlayer());
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        shown.remove(event.getPlayer().getUniqueId());
        lastWarning.remove(event.getPlayer().getUniqueId());
    }
}
