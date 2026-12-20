package com.example.offlinetransit

import android.content.Context
import android.location.Location
import btools.router.OsmNodeNamed
import btools.router.RoutingContext
import btools.router.RoutingEngine
import btools.router.FormatJson
import btools.router.RoutingParamCollector
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A route calculated by the embedded BRouter engine, ready for MapLibre rendering. */
data class BRouterVoiceHint(
    val pointIndex: Int,
    val command: Int,
    val roundaboutExit: Int,
    val distanceToNextMeters: Double,
    val angleDegrees: Int
)

data class BRouterRoute(
    val points: List<Pair<Double, Double>>, // latitude, longitude, in BRouter track order (start -> destination)
    val distanceMeters: Int,
    val durationSeconds: Int,
    val voiceHints: List<BRouterVoiceHint>,
    val profileName: String
)

/**
 * Installs upstream BRouter profiles and invokes the BRouter Java routing core
 * directly in this app process. RD5 data and profiles remain in app-private storage.
 */
class BRouterEngine(context: Context) {
    private val appContext = context.applicationContext
    private val baseDir = File(appContext.filesDir, "brouter")
    private val segmentDir = File(baseDir, "segments4")
    private val profileDir = File(baseDir, "profiles2")

    enum class Mode(val profileFile: String, val displayName: String) {
        CAR("car-vario.brf", "רכב"),
        BICYCLE("trekking.brf", "אופניים"),
        // Upstream BRouter hiking profile declares validForFoot=1 and is a real
        // pedestrian profile (not a bicycle profile relabelled as walking).
        FOOT("hiking-mountain.brf", "הליכה")
    }

    data class InstallResult(val profilesDirectory: File, val installedProfiles: List<String>)

    suspend fun installProfiles(): InstallResult = withContext(Dispatchers.IO) {
        profileDir.mkdirs()
        // lookups.dat is part of the BRouter profile environment. Without it,
        // some profile expressions cannot resolve OSM tag lookup tables.
        val profiles = listOf(
            "car-vario.brf",
            "trekking.brf",
            "hiking-mountain.brf",
            "lookups.dat"
        )
        profiles.forEach { name ->
            val destination = File(profileDir, name)
            if (!destination.exists() || destination.length() == 0L) {
                downloadToFile(
                    "https://raw.githubusercontent.com/abrensch/brouter/v1.7.10/misc/profiles2/$name",
                    destination
                )
            }
        }
        InstallResult(profileDir, profiles)
    }

    suspend fun calculate(
        startLatitude: Double,
        startLongitude: Double,
        endLatitude: Double,
        endLongitude: Double,
        mode: Mode
    ): BRouterRoute = withContext(Dispatchers.IO) {
        require(startLatitude in -90.0..90.0 && endLatitude in -90.0..90.0) {
            "קואורדינטות קו הרוחב אינן תקינות"
        }
        require(startLongitude in -180.0..180.0 && endLongitude in -180.0..180.0) {
            "קואורדינטות קו האורך אינן תקינות"
        }
        check(segmentDir.isDirectory && segmentDir.listFiles()?.any { it.extension.equals("rd5", true) } == true) {
            "נתוני הכבישים של BRouter עדיין לא הותקנו. יש להוריד תחילה את נתוני RD5 של ישראל."
        }
        val profile = File(profileDir, mode.profileFile)
        check(profile.isFile && profile.length() > 0L) {
            "פרופיל ${mode.displayName} חסר. יש להתקין תחילה את פרופילי BRouter."
        }

        // BRouter reads these standard base-directory properties when resolving profiles and segments.
        synchronized(BROUTER_LOCK) {
            System.setProperty("segmentBaseDir", segmentDir.absolutePath)
            System.setProperty("profileBaseDir", profileDir.absolutePath)

            val waypoints: List<OsmNodeNamed> = RoutingParamCollector().getWayPointList(
                "$startLongitude,$startLatitude;$endLongitude,$endLatitude"
            )
            val routingContext = RoutingContext().apply {
                localFunction = profile.absolutePath
            }
            val engine = RoutingEngine(
                null,
                null,
                segmentDir,
                waypoints,
                routingContext
            )
            engine.doRun(0L)
            engine.errorMessageOrNull()?.let { error("BRouter: $it") }
            val track = engine.foundTrackOrNull()
                ?: error("BRouter לא הצליח למצוא מסלול בין הנקודות שנבחרו.")

            // OsmTrack.nodes is already ordered from origin to destination. BRouter's
            // own FormatJson exporter iterates this list in the same order; reversing
            // it here would draw and narrate the route backwards.
            val points = track.nodes.map { node ->
                val longitude = node.getILon() / 1_000_000.0 - 180.0
                val latitude = node.getILat() / 1_000_000.0 - 90.0
                latitude to longitude
            }
            check(points.size >= 2) { "BRouter החזיר מסלול קצר או לא תקין." }

            // Use BRouter's native JSON formatter as the public bridge to its
            // otherwise package-private VoiceHint internals. This preserves the
            // engine's own maneuver classification instead of guessing from bends.
            val exported = JSONObject(FormatJson(routingContext).format(track))
            val properties = exported.getJSONArray("features").getJSONObject(0).getJSONObject("properties")
            val hintsJson = properties.optJSONArray("voicehints")
            val hints = buildList {
                if (hintsJson != null) {
                    for (index in 0 until hintsJson.length()) {
                        val item = hintsJson.optJSONArray(index) ?: continue
                        if (item.length() < 5) continue
                        val pointIndex = item.optInt(0, -1)
                        if (pointIndex !in points.indices) continue
                        add(
                            BRouterVoiceHint(
                                pointIndex = pointIndex,
                                command = item.optInt(1, 0),
                                roundaboutExit = item.optInt(2, 0),
                                distanceToNextMeters = item.optDouble(3, 0.0),
                                angleDegrees = item.optInt(4, 0)
                            )
                        )
                    }
                }
            }
            val durationSeconds = properties.optString("total-time", "0").toIntOrNull() ?: 0
            val distanceMeters = track.distance.takeIf { it > 0 } ?: run {
                var distance = 0f
                for (index in 1 until points.size) {
                    val previous = points[index - 1]
                    val current = points[index]
                    val result = FloatArray(1)
                    Location.distanceBetween(previous.first, previous.second, current.first, current.second, result)
                    distance += result[0]
                }
                distance.toInt()
            }
            BRouterRoute(points, distanceMeters, durationSeconds, hints, mode.displayName)
        }
    }

    private fun downloadToFile(url: String, destination: File) {
        destination.parentFile?.mkdirs()
        val partial = File(destination.parentFile, destination.name + ".part")
        partial.delete()
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "NavGo-Android")
        }
        try {
            check(connection.responseCode == HttpURLConnection.HTTP_OK) {
                "הורדת פרופיל BRouter נכשלה (HTTP ${connection.responseCode})"
            }
            connection.inputStream.use { input -> partial.outputStream().use { output -> input.copyTo(output) } }
            check(partial.length() > 100L) { "קובץ פרופיל/טבלאות BRouter שהתקבל אינו תקין: ${destination.name}" }
            if (!partial.renameTo(destination)) {
                destination.delete()
                check(partial.renameTo(destination)) { "לא ניתן לשמור את פרופיל BRouter" }
            }
        } finally {
            connection.disconnect()
            partial.delete()
        }
    }

    private fun RoutingEngine.errorMessageOrNull(): String? = getErrorMessage()
    private fun RoutingEngine.foundTrackOrNull() = getFoundTrack()

    companion object {
        private val BROUTER_LOCK = Any()
    }
}
