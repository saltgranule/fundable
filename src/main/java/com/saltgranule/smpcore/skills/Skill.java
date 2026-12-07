package com.saltgranule.smpcore.skills;

import org.bukkit.Material;

public enum Skill {
    ACROBATICS("Acrobatics", Material.FEATHER, "Take fall damage"),
    BRAWLER("Brawler", Material.LEATHER, "Punch mobs and players"),
    MINING("Mining", Material.IRON_PICKAXE, "Mine stone and ores"),
    WOODCUTTING("Woodcutting", Material.IRON_AXE, "Chop logs"),
    FARMING("Farming", Material.WHEAT, "Harvest fully grown crops"),
    COMBAT("Combat", Material.IRON_SWORD, "Kill mobs with weapons"),
    ARCHERY("Archery", Material.BOW, "Hit with arrows"),
    FISHING("Fishing", Material.FISHING_ROD, "Catch fish"),
    EXCAVATION("Excavation", Material.IRON_SHOVEL, "Dig dirt, sand and gravel"),
    ENDURANCE("Endurance", Material.GOLDEN_APPLE, "Sprint and survive damage");

    public final String displayName;
    public final Material icon;
    public final String howToTrain;

    Skill(String displayName, Material icon, String howToTrain) {
        this.displayName = displayName;
        this.icon = icon;
        this.howToTrain = howToTrain;
    }

    /** Config section and database name. */
    public String key() {
        return name().toLowerCase();
    }
}
