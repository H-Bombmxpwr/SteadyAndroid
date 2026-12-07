package com.hunter.steady.domain

import org.junit.Assert.*
import org.junit.Test

class FoodSearchTests {
    private fun item(name: String, brand: String? = null) = FoodItem(name = name, kcal100 = 100.0, protein100 = 1.0, fat100 = 1.0, carbs100 = 1.0, brand = brand)

    @Test fun punctuationNeverMatters() {
        assertTrue(FoodSearch.matches("Hebrew National, hot dog", "hebrew national hot dog"))
        assertTrue(FoodSearch.matches("Dave's Hot Chicken Slider", "daves hot chicken slider"))
        assertTrue(FoodSearch.matches("Daves Hot Chicken Slider", "dave's slider"))
    }

    @Test fun hotDogFindsFranks() {
        assertTrue(FoodSearch.matchesAll("Beef Franks", "hebrew national hot dog", brand = "Hebrew National"))
        assertTrue(FoodSearch.matches("Hot Dog, beef", "hotdog"))
        assertTrue(FoodSearch.matches("Hebrew National, Beef Franks", "hebrew national hot dogs"))
    }

    @Test fun pluralsPrefixesAndTypos() {
        assertTrue(FoodSearch.matches("Chicken Tenders", "chicken tender"))
        assertTrue(FoodSearch.matches("Strawberries", "strawberry"))
        assertTrue(FoodSearch.matches("Chicken breast", "chick breast"))
        assertTrue(FoodSearch.matches("Chicken breast", "chiken breast"))
        assertFalse(FoodSearch.matches("Popcorn", "soda")) // synonyms don't prefix-match
        assertFalse(FoodSearch.matches("Tortilla chips", "fries"))
    }

    @Test fun completeMatchesOutrankPartialOnes() {
        val ranked = FoodSearch.rank(listOf(item("Hot sauce"), item("Chicken slider"), item("Hot chicken slider"), item("Apple")), "daves hot chicken slider")
        assertEquals("Hot chicken slider", ranked.first().name)
        assertFalse(ranked.any { it.name == "Apple" })
    }

    @Test fun shorterSpecificNamesWinTies() {
        val ranked = FoodSearch.rank(listOf(item("Beef franks with mustard relish and onions in a bun"), item("Beef Franks")), "beef franks")
        assertEquals("Beef Franks", ranked.first().name)
    }

    @Test fun messyNamesAreCleaned() {
        assertEquals("Hebrew National, Beef Franks", FoodSearch.cleanName("Hebrew National, Beef Franks, Hebrew National, Beef Franks"))
        assertEquals("Plant Based chick'n tenders, Gardein", FoodSearch.cleanName("Plant Based chick'n tenders - Gardein - Gardein - Gardein"))
        assertEquals("Hot Dog", FoodSearch.cleanName("HOT DOG"))
        assertEquals("Beef Franks — Hebrew National", FoodSearch.displayName("Hebrew National, Beef Franks, Hebrew National, Beef Franks", "hebrew-national"))
        assertEquals("Beef salami — Hebrew National", FoodSearch.displayName("Hebrew national beef salami", "hebrew-national"))
        assertEquals("Greek Yogurt — Fage", FoodSearch.displayName("Greek Yogurt", "Fage"))
        assertEquals("Beef Franks — Hebrew National", FoodSearch.displayName("HEBREW NATIONAL Beef Franks, 12 OZ", "HEBREW NATIONAL"))
        assertEquals("Chunky Monkey — Ben & Jerry's", FoodSearch.displayName("Ben & Jerry's Chunky Monkey", "Ben & Jerry's"))
        assertEquals("BBQ Sauce", FoodSearch.cleanName("BBQ Sauce, 18 oz"))
    }

    @Test fun offQueries() {
        val strict = FoodSearch.offQuery("Hebrew National, hot dog", all = true)
        assertTrue(strict, strict.startsWith("(hebrew OR hebrews) (national OR nationals) ("))
        assertTrue(strict, strict.contains("franks") && strict.contains("\"hot dog\""))
        assertFalse(strict, strict.contains(","))
        assertTrue(FoodSearch.offQuery("dave's slider", all = false).contains(" OR "))
        assertFalse(FoodSearch.offQuery("dave's slider", all = true).contains("'"))
    }
}
