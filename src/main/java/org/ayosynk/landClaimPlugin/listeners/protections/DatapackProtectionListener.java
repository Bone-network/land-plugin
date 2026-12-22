package org.ayosynk.landClaimPlugin.listeners.protections;

import org.ayosynk.landClaimPlugin.managers.ClaimManager;
import org.ayosynk.landClaimPlugin.managers.ConfigManager;
import org.ayosynk.landClaimPlugin.managers.PermissionResolver;
import org.ayosynk.landClaimPlugin.managers.WildernessProtection;
import org.ayosynk.landClaimPlugin.models.ChunkPosition;
import org.ayosynk.landClaimPlugin.models.ClaimProfile;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Tag;
import org.bukkit.attribute.Attribute;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockCanBuildEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.BlockIterator;

import java.util.Iterator;

/**
 * Stops datapack custom blocks and tools (Crop &amp; Kettle and other packs using the {@code smithed.block} tag)
 * from bypassing claims. Datapack functions run off advancement triggers and use {@code setblock}, which fires no
 * Bukkit event, so the player's action has to be refused before the trigger can fire.
 */
public class DatapackProtectionListener implements Listener {

    private static final NamespacedKey SCYTHE_CROPS = new NamespacedKey("cnk", "crops");

    private final ClaimManager claimManager;
    private final ConfigManager configManager;

    public DatapackProtectionListener(ClaimManager claimManager, ConfigManager configManager) {
        this.claimManager = claimManager;
        this.configManager = configManager;
    }

    /**
     * BlockPlaceEvent is too late: the placed_block trigger has already run by then, so cancelling it returned the
     * item while the datapack kept (or dropped) its own copy of the block.
     */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onBlockCanBuild(BlockCanBuildEvent event) {
        Player player = event.getPlayer();
        if (player != null && event.isBuildable()
                && isDenied(player, new ChunkPosition(event.getBlock()), "BLOCK_PLACE")) {
            event.setBuildable(false);
            player.updateInventory(); // the client already predicted using up the item
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onItemUse(PlayerInteractEvent event) {
        if (event.getAction().isRightClick() && isToolUseDenied(event.getPlayer(), event.getItem(), event.getPlayer().getEyeLocation())) {
            event.setCancelled(true);
        }
    }

    /** The pack re-runs a held item every few ticks, so aiming at a claim after starting elsewhere must stop it too. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onAimWhileUsing(PlayerMoveEvent event) {
        Player player = event.getPlayer();
        if (!player.isHandRaised()) {
            return;
        }
        // The player object still holds the old position and rotation during this event.
        Location eye = event.getTo().clone().add(0, player.getEyeHeight(), 0);
        if (isToolUseDenied(player, player.getActiveItem(), eye)) {
            player.clearActiveItem();
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onHitCustomBlock(EntityDamageByEntityEvent event) {
        if (event.getDamager() instanceof Player player && isCustomBlock(event.getEntity())) {
            cancelIfDenied(event, player, event.getEntity(), "BLOCK_BREAK");
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onUseCustomBlock(PlayerInteractEntityEvent event) {
        Entity target = event.getRightClicked();
        if (isCustomBlock(target)) {
            boolean crop = target.getScoreboardTags().contains("cnk.crop_interaction"); // right-click harvests it
            cancelIfDenied(event, event.getPlayer(), target, crop ? "BLOCK_BREAK" : "USE_CONTAINERS");
        }
    }

    private static boolean isCustomBlock(Entity entity) {
        return entity instanceof Interaction && entity.getScoreboardTags().contains("smithed.block");
    }

    private void cancelIfDenied(Cancellable event, Player player, Entity target, String flag) {
        if (isDenied(player, new ChunkPosition(target.getLocation()), flag)) {
            event.setCancelled(true);
        }
    }

    /** Finds the block a Crop &amp; Kettle seed or scythe would act on and checks the claim there. */
    private boolean isToolUseDenied(Player player, ItemStack item, Location eye) {
        if (item == null || !item.hasItemMeta()) {
            return false;
        }
        String data = item.getItemMeta().getAsComponentString().replace(" ", "");
        if (!data.contains("cnk:{")) {
            return false;
        }
        boolean seed = data.contains("seed:1b");
        boolean scythe = data.contains("scythe:1b");
        if (!seed && !scythe) {
            return false;
        }

        // The pack's ray passes through everything except the blocks this tool works on.
        Material soil = data.contains("rice_seeds") ? Material.DIRT : Material.FARMLAND;
        Tag<Material> crops = Bukkit.getTag(Tag.REGISTRY_BLOCKS, SCYTHE_CROPS, Material.class);
        int reach = (int) Math.ceil(player.getAttribute(Attribute.BLOCK_INTERACTION_RANGE).getValue());
        Iterator<Block> ray = new BlockIterator(eye, 0, reach);
        while (ray.hasNext()) {
            Block block = ray.next();
            if (seed && block.getType() == soil) {
                return isDenied(player, new ChunkPosition(block), "BLOCK_PLACE");
            }
            if (scythe && crops != null && crops.isTagged(block.getType())) {
                return isHarvestDenied(player, block, data.contains("netherite:1b") ? 2 : 1);
            }
        }
        return false;
    }

    private boolean isHarvestDenied(Player player, Block center, int radius) {
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                Block block = center.getRelative(dx, 0, dz);
                if (!block.isEmpty() && isDenied(player, new ChunkPosition(block), "BLOCK_BREAK")) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean isDenied(Player player, ChunkPosition pos, String flag) {
        if (player.hasPermission("landclaim.admin")) {
            return false;
        }
        ClaimProfile profile = claimManager.getProfileAt(pos);
        if (profile != null) {
            if (PermissionResolver.hasPermission(profile, player.getUniqueId(), flag)) {
                return false;
            }
            configManager.sendDenied(player, "access-denied");
            return true;
        }
        if (WildernessProtection.isDenied(player.getWorld(), player, flag)) {
            configManager.sendDenied(player, "wilderness-protected");
            return true;
        }
        return false;
    }
}
