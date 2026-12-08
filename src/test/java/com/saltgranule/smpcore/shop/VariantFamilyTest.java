package com.saltgranule.smpcore.shop;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class VariantFamilyTest {

    @Test
    void blocksAndTheirShapesShareAFamily() {
        for (String n : new String[]{"OAK_PLANKS", "OAK_STAIRS", "OAK_SLAB", "OAK_FENCE", "OAK_FENCE_GATE"}) assertEquals("OAK", ShopCatalog.family(n), n);
        for (String n : new String[]{"STONE_BRICKS", "STONE_BRICK_STAIRS", "STONE_BRICK_WALL"}) assertEquals("STONE_BRICK", ShopCatalog.family(n), n);
        assertEquals(ShopCatalog.family("PURPUR_BLOCK"), ShopCatalog.family("PURPUR_SLAB"));
        assertEquals(ShopCatalog.family("DEEPSLATE_TILES"), ShopCatalog.family("DEEPSLATE_TILE_WALL"));
        assertEquals(ShopCatalog.family("CUT_COPPER"), ShopCatalog.family("CUT_COPPER_STAIRS"));
        assertEquals("OAK_LOG", ShopCatalog.family("OAK_LOG"), "logs aren't planks");
    }
}
