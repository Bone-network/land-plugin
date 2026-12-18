package org.ayosynk.landClaimPlugin.hooks.economy;

import org.ayosynk.landClaimPlugin.LandClaimPlugin;
import org.ayosynk.landClaimPlugin.api.economy.EconomyBridge;
import org.ayosynk.landClaimPlugin.config.PluginConfig;
import org.ayosynk.landClaimPlugin.models.ClaimProfile;
import org.bukkit.entity.Player;
import org.goros.economyPlugin.api.EconomyService;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.util.UUID;

/**
 * Connects LandClaimPlugin to EconomyPlugin (our own economy) through the {@link EconomyBridge} interface,
 * so /claim buy, the placeholders and the chunk claim cost all use the same money.
 * Prices come from the "economyPlugin" section of config.yml, read live so a reload applies at once.
 * Only loaded when EconomyPlugin is installed (see HookManager).
 */
public class EconomyPluginBridge implements EconomyBridge {
    private final LandClaimPlugin plugin;
    private final EconomyService economy;

    public EconomyPluginBridge(LandClaimPlugin plugin, EconomyService economy) {
        this.plugin = plugin;
        this.economy = economy;
    }

    private PluginConfig.EconomyPluginConfig config() {
        return plugin.getConfigManager().getPluginConfig().economyPlugin;
    }

    @Override
    public boolean isLimitPurchasesEnabled() {
        return config().limitPurchases;
    }

    @Override
    public double getClaimBlockCost() {
        return config().claimBlockCost;
    }

    @Override
    public double getRoleSlotCost() {
        return config().roleSlotCost;
    }

    @Override
    public double getMemberSlotCost() {
        return config().memberSlotCost;
    }

    @Override
    public double getWarpSlotCost() {
        return config().warpSlotCost;
    }

    @Override
    public String format(double amount) {
        return "$" + new DecimalFormat("#,##0.##").format(amount);
    }

    @Override
    public double getBalance(Player player) {
        return economy.getBalance(player.getUniqueId()).orElse(BigDecimal.ZERO).doubleValue();
    }

    /** Takes the money. If the player can't pay they are told (cost and balance) and false is returned. */
    @Override
    public boolean chargePlayer(Player player, double amount, String actionType) {
        if (amount <= 0) {
            return true;
        }
        UUID id = player.getUniqueId();
        economy.ensureAccount(id);
        if (economy.withdraw(id, BigDecimal.valueOf(amount))) {
            return true;
        }
        player.sendMessage(plugin.getConfigManager().getMessage("economy.insufficient-funds",
                "<cost>", format(amount), "<balance>", format(getBalance(player))));
        return false;
    }

    /** There is no marketplace yet, so claims can't be listed for sale. */
    @Override
    public boolean listProfileForSale(Player seller, ClaimProfile profile, double price) {
        return false;
    }

    @Override
    public String getNextClaimCostFormatted(UUID playerId) {
        return format(config().chunkCost);
    }
}
