package com.casper.ai.mind

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FactExtractorTest {
    @Test
    fun extractsHighConfidencePersonalFacts() {
        val facts = FactExtractor.extract("My phone is Samsung S24 and I live in Fort Worth, Texas.")
        assertTrue(facts.any { it.predicate == "phone" && it.value.contains("Samsung S24") })
        assertTrue(facts.any { it.predicate == "home_location" && it.value.contains("Fort Worth") })
    }

    @Test
    fun extractsFavoriteAsStableSlot() {
        val fact = FactExtractor.extract("My favorite color is purple.").single()
        assertEquals("favorite_color", fact.predicate)
        assertEquals("purple", fact.value)
    }

    @Test
    fun refusesCredentialLikeInput() {
        assertTrue(FactExtractor.extract("My API key is sk-example1234567890").isEmpty())
        assertTrue(FactExtractor.looksSensitive("client secret: dont-store-this"))
    }

    @Test
    fun doesNotTurnQuestionsIntoFacts() {
        assertTrue(FactExtractor.extract("What is my phone?").isEmpty())
        assertTrue(FactExtractor.extract("Could my current project be CASPER?").isEmpty())
    }

    @Test
    fun extractsRelationshipName() {
        val fact = FactExtractor.extract("My girlfriend's name is Liana.").single()
        assertEquals("girlfriend_name", fact.predicate)
        assertEquals("Liana", fact.value)
        assertEquals("person", fact.entityType)
    }

    @Test
    fun extractsExplicitRoutineFacts() {
        val facts = FactExtractor.extract("I usually wake up around 7 AM and I usually go to the gym at 7 PM.")
        assertTrue(facts.any { it.predicate == "usual_wake_time" && it.value.equals("7 AM", ignoreCase = true) })
        assertTrue(facts.any { it.predicate == "usual_gym_time" && it.value.equals("7 PM", ignoreCase = true) })
    }

    @Test
    fun oneOffScheduleDoesNotBecomeRoutine() {
        assertTrue(FactExtractor.extract("I wake up at 6 tomorrow.").none { it.predicate.startsWith("usual_") })
        assertTrue(FactExtractor.extract("I'm going to the gym at 8 tonight.").none { it.predicate.startsWith("usual_") })
    }
}
