package org.ayosynk.landClaimPlugin.hooks.combat;

import org.bukkit.entity.Player;
import org.goros.combatPlugin.api.CombatService;

/** Asks our own CombatPlugin whether a player is in combat. Only loaded when CombatPlugin is installed. */
public class CombatPluginHook implements CombatHook {
    private final CombatService combat;

    public CombatPluginHook(CombatService combat) {
        this.combat = combat;
    }

    @Override
    public boolean isInCombat(Player player) {
        return combat.isInCombat(player.getUniqueId());
    }
}
