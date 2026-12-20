package com.example.offlinetransit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BRouterInstructionGeneratorTest {
    private val routePoints = listOf(
        31.7800 to 35.2200,
        31.7810 to 35.2210,
        31.7820 to 35.2220
    )

    @Test
    fun nativeVoiceHintsBecomeTurnStepsAndDestination() {
        val steps = BRouterInstructionGenerator.createFromVoiceHints(
            points = routePoints,
            voiceHints = listOf(
                BRouterVoiceHint(1, 5, 0, 120.0, 90), // right
                BRouterVoiceHint(2, 1, 0, 0.0, 0) // straight is intentionally not announced
            ),
            destinationName = "היעד",
            transportType = "CAR"
        )

        assertEquals(2, steps.size)
        assertEquals("פנה ימינה", steps.first().title)
        assertEquals("המשך אל היעד", steps.last().title)
        assertTrue(steps.last().isDestinationStep)
    }

    @Test
    fun pedestrianVoiceHintsProduceWalkingInstructions() {
        val steps = BRouterInstructionGenerator.createFromVoiceHints(
            points = routePoints,
            voiceHints = listOf(BRouterVoiceHint(1, 2, 0, 45.0, -90)),
            destinationName = "היעד",
            transportType = "FOOT"
        )

        assertEquals("פנה שמאלה", steps.first().title)
        assertEquals("FOOT", steps.first().transportType)
    }

    @Test
    fun routeInstructionsFollowSelectedLanguage() {
        val english = BRouterInstructionGenerator.createFromVoiceHints(
            points = routePoints,
            voiceHints = listOf(BRouterVoiceHint(1, 5, 0, 75.0, 90)),
            destinationName = "Central Station",
            transportType = "CAR",
            language = "en"
        )
        val french = BRouterInstructionGenerator.createFromVoiceHints(
            points = routePoints,
            voiceHints = listOf(BRouterVoiceHint(1, 2, 0, 75.0, -90)),
            destinationName = "Gare centrale",
            transportType = "CAR",
            language = "fr"
        )
        val spanish = BRouterInstructionGenerator.createFromVoiceHints(
            points = routePoints,
            voiceHints = listOf(BRouterVoiceHint(1, 5, 0, 75.0, 90)),
            destinationName = "Estación central",
            transportType = "CAR",
            language = "es"
        )

        assertEquals("Turn right", english.first().title)
        assertEquals("Tournez à gauche", french.first().title)
        assertEquals("Gira a la derecha", spanish.first().title)
        assertEquals("Continue to Central Station", english.last().title)
    }

    @Test
    fun roundaboutExitIsPreserved() {
        val steps = BRouterInstructionGenerator.createFromVoiceHints(
            points = routePoints,
            voiceHints = listOf(BRouterVoiceHint(1, 13, 3, 80.0, 0)),
            destinationName = "היעד",
            transportType = "BICYCLE"
        )

        assertEquals("בכיכר, צא ביציאה 3", steps.first().title)
    }
}
