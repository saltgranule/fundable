package com.saltgranule.smpcore.skills;

import org.bukkit.Material;

public enum Skill {
    MINING("Mining", Material.IRON_PICKAXE, "Mine stone and ores", "Super Breaker"),
    WOODCUTTING("Woodcutting", Material.IRON_AXE, "Chop logs", "Tree Feller"),
    EXCAVATION("Excavation", Material.IRON_SHOVEL, "Dig dirt, sand and gravel", "Giga Drill Breaker"),
    HERBALISM("Herbalism", Material.WHEAT, "Harvest fully grown crops", "Green Terra"),
    FISHING("Fishing", Material.FISHING_ROD, "Catch fish", null),
    SWORDS("Swords", Material.IRON_SWORD, "Kill mobs with a sword, spear or trident", "Serrated Strikes"),
    AXES("Axes", Material.STONE_AXE, "Kill mobs with an axe or mace", "Skull Splitter"),
    UNARMED("Unarmed", Material.LEATHER, "Punch mobs and players", "Berserk"),
    ARCHERY("Archery", Material.BOW, "Hit with arrows", null),
    ACROBATICS("Acrobatics", Material.FEATHER, "Take fall damage", null),
    ENDURANCE("Endurance", Material.GOLDEN_APPLE, "Take damage and survive", null),
    REPAIR("Repair", Material.IRON_BLOCK, "Repair gear on an iron block", null),
    SALVAGE("Salvage", Material.GOLD_BLOCK, "Salvage gear on a gold block", null);

    public final String displayName;
    public final Material icon;
    public final String howToTrain;
    /** The active ability's name, or null if the skill has none. */
    public final String ability;

    Skill(String displayName, Material icon, String howToTrain, String ability) {
        this.ability = ability;
        this.displayName = displayName;
        this.icon = icon;
        this.howToTrain = howToTrain;
    }

    /** Config section and database name. */
    public String key() {
        return name().toLowerCase();
    }
}
