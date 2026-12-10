package com.saltgranule.smpcore.skills;

import org.bukkit.Material;

public enum Skill {
    MINING("Mining", Material.IRON_PICKAXE, "Mine stone and ores"),
    WOODCUTTING("Woodcutting", Material.IRON_AXE, "Chop logs"),
    EXCAVATION("Excavation", Material.IRON_SHOVEL, "Dig dirt, sand and gravel"),
    HERBALISM("Herbalism", Material.WHEAT, "Harvest fully grown crops"),
    FISHING("Fishing", Material.FISHING_ROD, "Catch fish"),
    SWORDS("Swords", Material.IRON_SWORD, "Kill mobs with a sword, spear or trident"),
    AXES("Axes", Material.STONE_AXE, "Kill mobs with an axe or mace"),
    UNARMED("Unarmed", Material.LEATHER, "Punch mobs and players"),
    ARCHERY("Archery", Material.BOW, "Hit with arrows"),
    ACROBATICS("Acrobatics", Material.FEATHER, "Take fall damage"),
    ENDURANCE("Endurance", Material.GOLDEN_APPLE, "Take damage and survive");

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
