package com.gtnhautocrafter.core;

import com.gtnhautocrafter.core.RecipeFilterMatcher.RecipeSearchEntry;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class RecipeFilterMatcherTest {

    private static final RecipeSearchEntry STEEL_SMELTER = RecipeSearchEntry.of(
            List.of("Wrought Iron Ingot", "Coal Dust"),
            List.of("Steel Ingot"),
            List.of("gtceu", "minecraft"),
            "Alloy Smelter",
            "gtceu:alloy_smelter/steel_from_wrought_iron"
    );

    private static final RecipeSearchEntry COPPER_WIRE_WIREMILL = RecipeSearchEntry.of(
            List.of("Copper Ingot"),
            List.of("1x Copper Wire"),
            List.of("gtceu"),
            "Wiremill",
            "gtceu:wiremill/copper_wire"
    );

    private static final RecipeSearchEntry IRON_PLATE_HAMMER = RecipeSearchEntry.of(
            List.of("Iron Ingot", "Iron Hammer"),
            List.of("Iron Plate"),
            List.of("gtceu", "minecraft"),
            "Crafting",
            "gtceu:shaped/iron_plate"
    );

    @Test
    void blankQueryMatchesEverything() {
        RecipeFilterMatcher matcher = RecipeFilterMatcher.compile("   ");
        assertTrue(matcher.isEmpty());
        assertTrue(matcher.matches(STEEL_SMELTER));
        assertTrue(matcher.matches(COPPER_WIRE_WIREMILL));
    }

    @Test
    void multiWordAndQueryMatchesCaseInsensitively() {
        RecipeFilterMatcher matcher = RecipeFilterMatcher.compile("WROUGHT steel");
        assertTrue(matcher.matches(STEEL_SMELTER));
        assertFalse(matcher.matches(COPPER_WIRE_WIREMILL));
    }

    @Test
    void orOperatorMatchesEitherBranch() {
        RecipeFilterMatcher matcher = RecipeFilterMatcher.compile("wiremill | hammer");
        assertTrue(matcher.matches(COPPER_WIRE_WIREMILL));
        assertTrue(matcher.matches(IRON_PLATE_HAMMER));
        assertFalse(matcher.matches(STEEL_SMELTER));
    }

    @Test
    void negationExcludesMatchingRecipes() {
        RecipeFilterMatcher matcher = RecipeFilterMatcher.compile("iron -hammer");
        assertTrue(matcher.matches(STEEL_SMELTER));
        assertFalse(matcher.matches(IRON_PLATE_HAMMER));
    }

    @Test
    void outputAndInputPrefixFiltersDistinguishDirection() {
        RecipeFilterMatcher outSteel = RecipeFilterMatcher.compile(">steel");
        assertTrue(outSteel.matches(STEEL_SMELTER));
        assertFalse(outSteel.matches(IRON_PLATE_HAMMER));

        RecipeFilterMatcher inSteel = RecipeFilterMatcher.compile("<steel");
        assertFalse(inSteel.matches(STEEL_SMELTER));

        RecipeFilterMatcher inCoal = RecipeFilterMatcher.compile("in:coal out:steel");
        assertTrue(inCoal.matches(STEEL_SMELTER));
        assertFalse(inCoal.matches(COPPER_WIRE_WIREMILL));
    }

    @Test
    void modAndCategoryPrefixFiltersWork() {
        RecipeFilterMatcher modAndCat = RecipeFilterMatcher.compile("@gtceu $wiremill");
        assertTrue(modAndCat.matches(COPPER_WIRE_WIREMILL));
        assertFalse(modAndCat.matches(STEEL_SMELTER));

        RecipeFilterMatcher catAlias = RecipeFilterMatcher.compile("cat:alloy");
        assertTrue(catAlias.matches(STEEL_SMELTER));
        assertFalse(catAlias.matches(COPPER_WIRE_WIREMILL));
    }

    @Test
    void quotedPhraseMatchesExactSubstring() {
        RecipeFilterMatcher quoted = RecipeFilterMatcher.compile("\"iron plate\"");
        assertTrue(quoted.matches(IRON_PLATE_HAMMER));
        assertFalse(quoted.matches(STEEL_SMELTER));

        RecipeFilterMatcher prefixedQuoted = RecipeFilterMatcher.compile(">\"copper wire\"");
        assertTrue(prefixedQuoted.matches(COPPER_WIRE_WIREMILL));
        assertFalse(prefixedQuoted.matches(STEEL_SMELTER));
    }
}
