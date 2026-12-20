package com.example.offlinetransit

import android.location.Location
import kotlin.math.abs

/** Creates practical turn-by-turn prompts from the actual BRouter route geometry. */
object BRouterInstructionGenerator {
    /** Builds turn instructions from BRouter's native VoiceHints, preserving roundabout exits. */
    fun createFromVoiceHints(
        points: List<Pair<Double, Double>>,
        voiceHints: List<BRouterVoiceHint>,
        destinationName: String,
        transportType: String,
        language: String = "iw"
    ): List<RouteStep> {
        if (points.size < 2 || voiceHints.isEmpty()) return emptyList()
        val steps = mutableListOf<RouteStep>()
        voiceHints.forEach { hint ->
            val title = commandTitle(hint.command, hint.roundaboutExit, language) ?: return@forEach
            // Straight-through markers are useful in the engine output but create
            // noisy spoken prompts; only announce decisions and route recovery.
            if (hint.command == 1) return@forEach
            val point = points[hint.pointIndex]
            val distanceText = hint.distanceToNextMeters.takeIf { it > 0.0 }?.let { tr(language, " · ${it.toInt()} מ׳ עד ההוראה הבאה", " · ${it.toInt()} m to the next instruction", " · ${it.toInt()} m avant la prochaine instruction", " · ${it.toInt()} m hasta la siguiente indicación") }.orEmpty()
            steps += RouteStep(
                title = title,
                subtitle = "$title$distanceText",
                transportType = transportType,
                targetLat = point.first,
                targetLon = point.second
            )
        }
        val destination = points.last()
        steps += RouteStep(
            title = tr(language, "המשך אל $destinationName", "Continue to $destinationName", "Continuez vers $destinationName", "Continúa hacia $destinationName"),
            subtitle = tr(language, "לאחר ההוראה האחרונה, המשך אל היעד", "After the last instruction, continue to your destination", "Après la dernière instruction, continuez jusqu’à votre destination", "Después de la última indicación, continúa hasta tu destino"),
            transportType = transportType,
            targetLat = destination.first,
            targetLon = destination.second,
            isDestinationStep = true
        )
        return steps
    }

    private fun commandTitle(command: Int, exit: Int, language: String): String? {
        val n = exit.coerceAtLeast(1)
        val leftExit = kotlin.math.abs(exit).coerceAtLeast(1)
        return when (command) {
            2 -> tr(language, "פנה שמאלה", "Turn left", "Tournez à gauche", "Gira a la izquierda")
            3 -> tr(language, "פנה מעט שמאלה", "Bear slightly left", "Obliquez légèrement à gauche", "Gira ligeramente a la izquierda")
            4 -> tr(language, "פנה בחדות שמאלה", "Turn sharply left", "Tournez franchement à gauche", "Gira bruscamente a la izquierda")
            5 -> tr(language, "פנה ימינה", "Turn right", "Tournez à droite", "Gira a la derecha")
            6 -> tr(language, "פנה מעט ימינה", "Bear slightly right", "Obliquez légèrement à droite", "Gira ligeramente a la derecha")
            7 -> tr(language, "פנה בחדות ימינה", "Turn sharply right", "Tournez franchement à droite", "Gira bruscamente a la derecha")
            8 -> tr(language, "היצמד לשמאל", "Keep left", "Restez à gauche", "Mantente a la izquierda")
            9 -> tr(language, "היצמד לימין", "Keep right", "Restez à droite", "Mantente a la derecha")
            10 -> tr(language, "בצע פניית פרסה שמאלה", "Make a U-turn to the left", "Faites demi-tour à gauche", "Haz un cambio de sentido a la izquierda")
            11 -> tr(language, "בצע פניית פרסה ימינה", "Make a U-turn to the right", "Faites demi-tour à droite", "Haz un cambio de sentido a la derecha")
            12 -> tr(language, "חזור למסלול", "Return to the route", "Reprenez l’itinéraire", "Vuelve a la ruta")
            13 -> tr(language, "בכיכר, צא ביציאה $n", "At the roundabout, take exit $n", "Au rond-point, prenez la sortie $n", "En la rotonda, toma la salida $n")
            14 -> tr(language, "בכיכר, צא ביציאה $leftExit שמאלה", "At the roundabout, take exit $leftExit to the left", "Au rond-point, prenez la sortie $leftExit à gauche", "En la rotonda, toma la salida $leftExit a la izquierda")
            15 -> tr(language, "בצע פניית פרסה", "Make a U-turn", "Faites demi-tour", "Haz un cambio de sentido")
            16 -> tr(language, "המשך לפי קו הניווט", "Continue along the route", "Continuez en suivant l’itinéraire", "Continúa siguiendo la ruta")
            17 -> tr(language, "צא שמאלה", "Take the left exit", "Prenez la sortie à gauche", "Toma la salida de la izquierda")
            18 -> tr(language, "צא ימינה", "Take the right exit", "Prenez la sortie à droite", "Toma la salida de la derecha")
            else -> null
        }
    }

    fun create(
        points: List<Pair<Double, Double>>,
        destinationName: String,
        transportType: String,
        language: String = "iw"
    ): List<RouteStep> {
        if (points.size < 2) return emptyList()
        val steps = mutableListOf<RouteStep>()
        var previousBearing = bearing(points[0], points[1])
        var distanceSinceInstruction = 0.0
        val minimumSpacingMeters = when (transportType) {
            "CAR" -> 65.0
            "FOOT" -> 22.0
            else -> 35.0
        }

        for (index in 1 until points.lastIndex) {
            val segment = distance(points[index - 1], points[index])
            distanceSinceInstruction += segment
            val nextBearing = bearing(points[index], points[index + 1])
            val delta = normalizeAngle(nextBearing - previousBearing)
            if (distanceSinceInstruction >= minimumSpacingMeters && abs(delta) >= 32.0) {
                val direction = when {
                    delta >= 145.0 || delta <= -145.0 -> tr(language, "בצע פניית פרסה", "Make a U-turn", "Faites demi-tour", "Haz un cambio de sentido")
                    delta >= 32.0 -> tr(language, "פנה ימינה", "Turn right", "Tournez à droite", "Gira a la derecha")
                    else -> tr(language, "פנה שמאלה", "Turn left", "Tournez à gauche", "Gira a la izquierda")
                }
                val approach = if (steps.isEmpty()) tr(language, "המשך ישר כ-${distanceSinceInstruction.toInt()} מטר, ואז $direction", "Continue straight for ${distanceSinceInstruction.toInt()} meters, then $direction", "Continuez tout droit pendant ${distanceSinceInstruction.toInt()} mètres, puis : $direction", "Sigue recto ${distanceSinceInstruction.toInt()} metros y luego $direction") else tr(language, "בעוד כ-${distanceSinceInstruction.toInt()} מטר, $direction", "In about ${distanceSinceInstruction.toInt()} meters, $direction", "Dans environ ${distanceSinceInstruction.toInt()} mètres, $direction", "En unos ${distanceSinceInstruction.toInt()} metros, $direction")
                steps += RouteStep(
                    title = direction,
                    subtitle = approach,
                    transportType = transportType,
                    targetLat = points[index].first,
                    targetLon = points[index].second
                )
                distanceSinceInstruction = 0.0
            }
            previousBearing = nextBearing
        }

        val remaining = distanceSinceInstruction + distance(points[points.lastIndex - 1], points.last())
        steps += RouteStep(
            title = tr(language, "המשך אל $destinationName", "Continue to $destinationName", "Continuez vers $destinationName", "Continúa hacia $destinationName"),
            subtitle = if (steps.isEmpty()) tr(language, "המשך לאורך המסלול כ-${remaining.toInt()} מטר", "Continue along the route for about ${remaining.toInt()} meters", "Continuez sur l’itinéraire pendant environ ${remaining.toInt()} mètres", "Continúa por la ruta unos ${remaining.toInt()} metros") else tr(language, "לאחר הפנייה האחרונה, המשך כ-${remaining.toInt()} מטר אל היעד", "After the last turn, continue about ${remaining.toInt()} meters to the destination", "Après le dernier virage, continuez environ ${remaining.toInt()} mètres jusqu’à destination", "Después del último giro, continúa unos ${remaining.toInt()} metros hasta el destino"),
            transportType = transportType,
            targetLat = points.last().first,
            targetLon = points.last().second,
            isDestinationStep = true
        )
        return steps
    }

    private fun distance(a: Pair<Double, Double>, b: Pair<Double, Double>): Double {
        val out = FloatArray(1)
        Location.distanceBetween(a.first, a.second, b.first, b.second, out)
        return out[0].toDouble()
    }

    private fun bearing(a: Pair<Double, Double>, b: Pair<Double, Double>): Double {
        val lat1 = Math.toRadians(a.first)
        val lat2 = Math.toRadians(b.first)
        val dLon = Math.toRadians(b.second - a.second)
        val y = kotlin.math.sin(dLon) * kotlin.math.cos(lat2)
        val x = kotlin.math.cos(lat1) * kotlin.math.sin(lat2) - kotlin.math.sin(lat1) * kotlin.math.cos(lat2) * kotlin.math.cos(dLon)
        return (Math.toDegrees(kotlin.math.atan2(y, x)) + 360.0) % 360.0
    }

    private fun normalizeAngle(angle: Double): Double = ((angle + 540.0) % 360.0) - 180.0
}
