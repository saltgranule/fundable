package com.saltgranule.smpcore.skills;

/** The numbers behind Repair and Salvage, kept apart from Bukkit so they can be tested. */
final class RepairMath {

    private RepairMath() { }

    /** Durability points one material restores: a share of the item's max durability, never more than it's missing. */
    static int repaired(int damage, int maxDamage, double share, boolean superRepair) {
        int amount = (int) Math.ceil(maxDamage * share * (superRepair ? 2 : 1));
        return Math.max(0, Math.min(damage, amount));
    }

    /**
     * Materials back from salvaging: the recipe's count, scaled by durability left and the player's share, rounded down.
     * Never more than the recipe used, so buying an item and salvaging it can't make money.
     */
    static int salvaged(int recipeCount, int damage, int maxDamage, double share) {
        if (maxDamage <= 0) return recipeCount;
        double left = Math.max(0, maxDamage - damage) / (double) maxDamage;
        return Math.min(recipeCount, (int) Math.floor(recipeCount * left * Math.min(1, share)));
    }
}
