package com.example.offlinetransit

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** A public-transport stop from the locally installed Israeli GTFS-derived database. */
data class TransitStop(
    val id: Int,
    val code: String,
    val name: String,
    val lat: Double,
    val lon: Double,
    var isFavorite: Boolean = false
)

data class BusArrival(
    val lineNumber: String,
    val operatorName: String,
    val arrivalTimeText: String,
    val minutesLeft: Int,
    val transportType: String
)

data class OfflinePlace(
    val name: String,
    val city: String,
    val lat: Double,
    val lon: Double,
    val isStation: Boolean
)


data class DirectTransitRoute(
    val lineNumber: String,
    val operatorName: String,
    val routeType: String,
    val originStopName: String,
    val originLat: Double,
    val originLon: Double,
    val destinationStopName: String,
    val destinationLat: Double,
    val destinationLon: Double,
    val departureMinutes: Int,
    val destinationMinutes: Int
)

/** One scheduled ride on a single GTFS trip. Times are minutes from the service-day midnight. */
data class TransitLeg(
    val routeId: String,
    val tripId: String,
    val lineNumber: String,
    val operatorName: String,
    val routeType: String,
    val originStopId: Int,
    val originStopName: String,
    val originLat: Double,
    val originLon: Double,
    val destinationStopId: Int,
    val destinationStopName: String,
    val destinationLat: Double,
    val destinationLon: Double,
    val departureMinutes: Int,
    val arrivalMinutes: Int
)

data class TransitWalkTransfer(
    val fromStopId: Int,
    val toStopId: Int,
    val fromStopName: String,
    val toStopName: String,
    val fromLat: Double,
    val fromLon: Double,
    val toLat: Double,
    val toLon: Double,
    val distanceMeters: Int
)

data class TransitItinerary(
    val legs: List<TransitLeg>,
    val walkingToOriginMeters: Int,
    val walkingFromDestinationMeters: Int,
    val arrivalMinutes: Int,
    /** Estimated straight-line connector distance between different stop IDs. */
    val walkingTransferMeters: Int = 0,
    val walkingConnections: List<TransitWalkTransfer> = emptyList()
) {
    val transferCount: Int get() = (legs.size - 1).coerceAtLeast(0)
}

data class FavoriteRoute(
    val id: Int,
    val title: String,
    val originName: String,
    val destName: String,
    val originLat: Double,
    val originLon: Double,
    val destLat: Double,
    val destLon: Double
)

/**
 * Reads the downloaded timetable database. Its schema is:
 * offline_transit_db.db / stops(stopId, stopCode, stopName, lat, lon, isTrainStation),
 * routes(routeId, lineNumber, operatorName, routeType),
 * stop_times(routeId, stopId, stopSequence, departureMinutesFromMidnight).
 * User favourites are stored separately so the downloaded source remains unchanged.
 */
class OfflineTransitHelper(private val context: Context) :
    SQLiteOpenHelper(context, DATABASE_NAME, null, DATABASE_VERSION) {

    init {
        val installedDatabase = context.getDatabasePath(DATABASE_NAME)
        check(installedDatabase.exists() && installedDatabase.length() > 0L) {
            "נתוני התחבורה עדיין לא הותקנו. יש להוריד אותם במסך הפתיחה."
        }
        writableDatabase.execSQL(
            "CREATE TABLE IF NOT EXISTS favorite_stops (stop_id TEXT PRIMARY KEY NOT NULL)"
        )
        writableDatabase.execSQL(
            "CREATE TABLE IF NOT EXISTS saved_routes (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT NOT NULL, " +
                "origin_name TEXT NOT NULL, dest_name TEXT NOT NULL, " +
                "o_lat REAL NOT NULL, o_lon REAL NOT NULL, " +
                "d_lat REAL NOT NULL, d_lon REAL NOT NULL)"
        )
    }


    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS stops (" +
                "stopId TEXT PRIMARY KEY NOT NULL, stopCode TEXT NOT NULL, " +
                "stopName TEXT NOT NULL, lat REAL NOT NULL, lon REAL NOT NULL, " +
                "isTrainStation INTEGER NOT NULL)"
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS routes (" +
                "routeId TEXT PRIMARY KEY NOT NULL, lineNumber TEXT NOT NULL, " +
                "operatorName TEXT NOT NULL, routeType TEXT NOT NULL)"
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS stop_times (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, routeId TEXT NOT NULL, " +
                "stopId TEXT NOT NULL, stopSequence INTEGER NOT NULL, " +
                "departureMinutesFromMidnight INTEGER NOT NULL)"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS index_stop_times_stopId ON stop_times(stopId)")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_stop_times_routeId ON stop_times(routeId)")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_stops_stopCode ON stops(stopCode)")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_stops_stopName ON stops(stopName)")
        db.execSQL("CREATE TABLE IF NOT EXISTS favorite_stops (stop_id TEXT PRIMARY KEY NOT NULL)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS saved_routes (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT NOT NULL, " +
                "origin_name TEXT NOT NULL, dest_name TEXT NOT NULL, " +
                "o_lat REAL NOT NULL, o_lon REAL NOT NULL, " +
                "d_lat REAL NOT NULL, d_lon REAL NOT NULL)"
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("CREATE TABLE IF NOT EXISTS favorite_stops (stop_id TEXT PRIMARY KEY NOT NULL)")
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS saved_routes (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT NOT NULL, " +
                    "origin_name TEXT NOT NULL, dest_name TEXT NOT NULL, " +
                    "o_lat REAL NOT NULL, o_lon REAL NOT NULL, " +
                    "d_lat REAL NOT NULL, d_lon REAL NOT NULL)"
            )
        }
    }

    fun getNearbyStops(lat: Double, lon: Double, limit: Int = 30): List<TransitStop> {
        val db = readableDatabase
        // A rectangular pre-filter keeps the query small; exact distance is calculated below.
        // Roughly a 5–6 km search window around the fix. The previous 0.18° / 0.22°
        // rectangle could scan a region tens of kilometres wide on every GPS update.
        val latDelta = 0.05
        val lonDelta = 0.06
        val cursor = db.rawQuery(
            "SELECT s.stopId, s.stopCode, s.stopName, s.lat, s.lon, " +
                "EXISTS(SELECT 1 FROM favorite_stops f WHERE f.stop_id = s.stopId) " +
                "FROM stops s WHERE s.lat BETWEEN ? AND ? AND s.lon BETWEEN ? AND ?",
            arrayOf(
                (lat - latDelta).toString(), (lat + latDelta).toString(),
                (lon - lonDelta).toString(), (lon + lonDelta).toString()
            )
        )
        val stops = mutableListOf<TransitStop>()
        cursor.use {
            while (it.moveToNext()) {
                val id = it.getString(0).toIntOrNull() ?: continue
                stops += TransitStop(
                    id = id,
                    code = it.getString(1),
                    name = it.getString(2),
                    lat = it.getDouble(3),
                    lon = it.getDouble(4),
                    isFavorite = it.getInt(5) == 1
                )
            }
        }
        return stops.sortedBy { distanceMeters(lat, lon, it.lat, it.lon) }.take(limit)
    }

    /** Returns the ordered GTFS shape segment between the selected boarding and alighting stops. */
    fun getTransitLegGeometry(leg: TransitLeg): List<Pair<Double, Double>> {
        val db = readableDatabase
        val hasShapes = db.rawQuery(
            "SELECT 1 FROM sqlite_master WHERE type='table' AND name='shapes' LIMIT 1", null
        ).use { it.moveToFirst() }
        if (!hasShapes) return emptyList()
        val shapeId = db.rawQuery(
            "SELECT shapeId FROM trips WHERE tripId = ? LIMIT 1", arrayOf(leg.tripId)
        ).use { if (it.moveToFirst()) it.getString(0) else null }?.takeIf { it.isNotBlank() }
            ?: return emptyList()
        val points = ArrayList<Pair<Double, Double>>()
        db.rawQuery(
            "SELECT shapePtLat, shapePtLon FROM shapes WHERE shapeId = ? ORDER BY shapePtSequence",
            arrayOf(shapeId)
        ).use { cursor ->
            while (cursor.moveToNext()) points += cursor.getDouble(0) to cursor.getDouble(1)
        }
        if (points.size < 2) return emptyList()
        fun nearestIndex(lat: Double, lon: Double): Int {
            var bestIndex = 0
            var bestDistance = Double.MAX_VALUE
            points.forEachIndexed { index, point ->
                val latScale = 111_000.0
                val lonScale = 111_000.0 * kotlin.math.cos(Math.toRadians(lat))
                val dy = (point.first - lat) * latScale
                val dx = (point.second - lon) * lonScale
                val distance = dx * dx + dy * dy
                if (distance < bestDistance) { bestDistance = distance; bestIndex = index }
            }
            return bestIndex
        }
        val start = nearestIndex(leg.originLat, leg.originLon)
        val end = nearestIndex(leg.destinationLat, leg.destinationLon)
        val clipped = if (start <= end) points.subList(start, end + 1).toList()
            else points.subList(end, start + 1).asReversed()
        if (clipped.size < 2) return emptyList()
        return clipped
    }

    fun getFavoriteStops(): List<TransitStop> {
        val cursor = readableDatabase.rawQuery(
            "SELECT s.stopId, s.stopCode, s.stopName, s.lat, s.lon " +
                "FROM stops s INNER JOIN favorite_stops f ON f.stop_id = s.stopId " +
                "ORDER BY s.stopName COLLATE NOCASE",
            null
        )
        val result = mutableListOf<TransitStop>()
        cursor.use {
            while (it.moveToNext()) {
                val id = it.getString(0).toIntOrNull() ?: continue
                result += TransitStop(id, it.getString(1), it.getString(2), it.getDouble(3), it.getDouble(4), true)
            }
        }
        return result
    }

    private data class ServiceDay(val date: String, val dayInWeek: Int, val calendarColumn: String)

    /** GTFS calendar uses Sunday..Saturday columns; TripIdToDate numbers Sunday=1..Saturday=7. */
    private fun currentServiceDay(): ServiceDay {
        val today = LocalDate.now(ZoneId.of("Asia/Jerusalem"))
        val tripDay = today.dayOfWeek.value % 7 + 1
        val calendarColumn = when (today.dayOfWeek.value) {
            1 -> "monday"; 2 -> "tuesday"; 3 -> "wednesday"; 4 -> "thursday"
            5 -> "friday"; 6 -> "saturday"; else -> "sunday"
        }
        return ServiceDay(today.toString(), tripDay, calendarColumn)
    }

    /**
     * A trip is active when either the GTFS weekly calendar says so, or the exact
     * route descriptor + base TripId + date + weekday match TripIdToDate. The
     * latter is supplemental; no fuzzy trip-ID matching is performed.
     */
    private fun activeServiceSql(calendarColumn: String): String =
        "((c.serviceId IS NOT NULL AND c.startDate <= ? AND c.endDate >= ? AND c.$calendarColumn = 1) " +
            "OR EXISTS (SELECT 1 FROM trip_id_to_date x WHERE x.routeKey = r.routeDesc " +
            "AND x.tripBaseId = t.tripBaseId AND x.fromDate <= ? AND x.toDate >= ? AND x.dayInWeek = ?))"

    private fun activeServiceArgs(day: ServiceDay): List<String> =
        listOf(day.date, day.date, day.date, day.date, day.dayInWeek.toString())

    /** Finds a direct public-transport service between nearby stops using stop order in GTFS. */
    fun findDirectTransitRoute(
        originLat: Double,
        originLon: Double,
        destinationLat: Double,
        destinationLon: Double,
        selectedMode: String
    ): DirectTransitRoute? {
        val originStops = getNearbyStops(originLat, originLon, 8)
        val destinationStops = getNearbyStops(destinationLat, destinationLon, 8)
        if (originStops.isEmpty() || destinationStops.isEmpty()) return null

        val originPlaceholders = originStops.joinToString(",") { "?" }
        val destinationPlaceholders = destinationStops.joinToString(",") { "?" }
        val typeFilter = when (selectedMode) {
            "אוטובוס" -> " AND r.routeType = 'BUS'"
            "רכבת" -> " AND r.routeType = 'TRAIN'"
            "רכבת קלה" -> " AND r.routeType IN ('LIGHT_RAIL','SUBWAY')"
            else -> ""
        }
        val serviceDay = currentServiceDay()
        val currentMinute = LocalTime.now(ZoneId.of("Asia/Jerusalem")).let { it.hour * 60 + it.minute }
        val args = buildList {
            originStops.forEach { add(it.id.toString()) }
            destinationStops.forEach { add(it.id.toString()) }
            addAll(activeServiceArgs(serviceDay))
            add(currentMinute.toString())
        }.toTypedArray()

        val sql = "SELECT DISTINCT r.lineNumber, r.operatorName, r.routeType, " +
            "os.stopName, os.lat, os.lon, ds.stopName, ds.lat, ds.lon, " +
            "o.departureMinutesFromMidnight, d.departureMinutesFromMidnight " +
            "FROM stop_times o " +
            "INNER JOIN stop_times d ON d.tripId = o.tripId AND d.stopSequence > o.stopSequence " +
            "INNER JOIN trips t ON t.tripId = o.tripId " +
            "INNER JOIN routes r ON r.routeId = t.routeId " +
            "LEFT JOIN calendar c ON c.serviceId = t.serviceId " +
            "INNER JOIN stops os ON os.stopId = o.stopId " +
            "INNER JOIN stops ds ON ds.stopId = d.stopId " +
            "WHERE o.stopId IN ($originPlaceholders) " +
            "AND d.stopId IN ($destinationPlaceholders) " +
            "AND " + activeServiceSql(serviceDay.calendarColumn) + " " +
            "AND o.departureMinutesFromMidnight >= ? " +
            "AND d.departureMinutesFromMidnight >= o.departureMinutesFromMidnight " +
            typeFilter +
            " ORDER BY d.departureMinutesFromMidnight, o.departureMinutesFromMidnight LIMIT 1"

        val cursor = readableDatabase.rawQuery(sql, args)
        return cursor.use {
            if (!it.moveToFirst()) return@use null
            DirectTransitRoute(
                lineNumber = it.getString(0),
                operatorName = it.getString(1),
                routeType = it.getString(2),
                originStopName = it.getString(3),
                originLat = it.getDouble(4),
                originLon = it.getDouble(5),
                destinationStopName = it.getString(6),
                destinationLat = it.getDouble(7),
                destinationLon = it.getDouble(8),
                departureMinutes = it.getInt(9),
                destinationMinutes = it.getInt(10)
            )
        }
    }

    /**
     * Time-dependent, bounded earliest-arrival search over the GTFS stop graph.
     * Supports up to three rides (two transfers), a five-minute transfer buffer,
     * and short walking connectors between distinct nearby stop IDs. Connector
     * distances are straight-line estimates; BRouter geometry is calculated separately.
     */
    fun findTransitItinerary(
        originLat: Double,
        originLon: Double,
        destinationLat: Double,
        destinationLon: Double,
        selectedMode: String,
        preference: String = "הכי מהיר"
    ): TransitItinerary? {
        val origins = getNearbyStops(originLat, originLon, 8)
        // A destination may be a few blocks from a major terminal. Search a wider
        // final-walk catchment so an intercity station is not missed just because
        // hundreds of local stops are geographically closer.
        val destinations = getNearbyStops(destinationLat, destinationLon, 500).filter {
            distanceMeters(destinationLat, destinationLon, it.lat, it.lon) <= 1_500
        }
        if (origins.isEmpty() || destinations.isEmpty()) return null
        val destinationById = destinations.associateBy { it.id }
        val destinationIds = destinationById.keys
        val day = currentServiceDay()
        val now = LocalTime.now(ZoneId.of("Asia/Jerusalem"))
        val nowMinute = now.hour * 60 + now.minute
        val typeFilter = when (selectedMode) {
            "אוטובוס" -> " AND r.routeType = 'BUS'"
            "רכבת" -> " AND r.routeType = 'TRAIN'"
            "רכבת קלה" -> " AND r.routeType IN ('LIGHT_RAIL','SUBWAY')"
            else -> ""
        }

        data class SearchState(
            val stopId: Int,
            val arrival: Int,
            val legs: List<TransitLeg>,
            val visitedStops: Set<Int>,
            val walkingToOrigin: Int,
            val walkingTransfers: Int,
            val walkingConnections: List<TransitWalkTransfer>
        )

        val queue = java.util.PriorityQueue<SearchState>(compareBy { it.arrival })
        origins.forEach { stop ->
            queue.add(SearchState(
                stop.id, nowMinute, emptyList(), setOf(stop.id),
                distanceMeters(originLat, originLon, stop.lat, stop.lon), 0, emptyList()
            ))
        }
        val bestArrival = HashMap<String, Int>()
        val candidates = mutableListOf<TransitItinerary>()
        val db = readableDatabase
        var expansions = 0

        // Nearby stop IDs are connected as walk transfers, not treated as the same stop.
        // Use a small geographic pre-filter and then exact distance to avoid a full-table scan.
        val transferStopCache = HashMap<Int, List<TransitWalkTransfer>>()
        fun nearbyWalkingStops(stopId: Int): List<TransitWalkTransfer> =
            transferStopCache.getOrPut(stopId) {
                val origin = db.rawQuery(
                    "SELECT lat, lon, stopName FROM stops WHERE stopId = ? LIMIT 1",
                    arrayOf(stopId.toString())
                ).use { cursor ->
                    if (cursor.moveToFirst()) Triple(cursor.getDouble(0), cursor.getDouble(1), cursor.getString(2)) else null
                } ?: return@getOrPut emptyList()
                val coordinate = origin.first to origin.second
                val latDelta = 250.0 / 111_000.0
                val lonDelta = 250.0 / (111_000.0 * kotlin.math.cos(Math.toRadians(coordinate.first)).coerceAtLeast(0.1))
                val candidates = db.rawQuery(
                    "SELECT stopId, stopName, lat, lon FROM stops WHERE stopId != ? AND lat BETWEEN ? AND ? AND lon BETWEEN ? AND ? LIMIT 100",
                    arrayOf(
                        stopId.toString(),
                        (coordinate.first - latDelta).toString(),
                        (coordinate.first + latDelta).toString(),
                        (coordinate.second - lonDelta).toString(),
                        (coordinate.second + lonDelta).toString()
                    )
                ).use { cursor ->
                    buildList {
                        while (cursor.moveToNext()) {
                            val id = cursor.getString(0).toIntOrNull() ?: continue
                            val targetLat = cursor.getDouble(2)
                            val targetLon = cursor.getDouble(3)
                            val meters = distanceMeters(coordinate.first, coordinate.second, targetLat, targetLon)
                            if (meters in 1..250) {
                                add(
                                    TransitWalkTransfer(
                                        fromStopId = stopId,
                                        toStopId = id,
                                        fromStopName = origin.third,
                                        toStopName = cursor.getString(1),
                                        fromLat = coordinate.first,
                                        fromLon = coordinate.second,
                                        toLat = targetLat,
                                        toLon = targetLon,
                                        distanceMeters = meters
                                    )
                                )
                            }
                        }
                    }
                }
                candidates.sortedBy { it.distanceMeters }.take(12)
            }

        fun nextLegs(stopId: Int, earliest: Int): List<TransitLeg> {
            val args = buildList {
                add(stopId.toString())
                addAll(activeServiceArgs(day))
                add(earliest.toString())
            }.toTypedArray()
            val sql = "WITH candidate_boardings AS (" +
                " SELECT b.tripId, b.stopSequence, b.departureMinutesFromMidnight, " +
                " t.routeId, r.lineNumber, r.operatorName, r.routeType " +
                " FROM stop_times b " +
                " JOIN trips t ON t.tripId = b.tripId " +
                " JOIN routes r ON r.routeId = t.routeId " +
                " LEFT JOIN calendar c ON c.serviceId = t.serviceId " +
                " WHERE b.stopId = ? AND " + activeServiceSql(day.calendarColumn) +
                " AND b.departureMinutesFromMidnight >= ? " + typeFilter +
                " ORDER BY b.departureMinutesFromMidnight LIMIT 24" +
                ") " +
                "SELECT cb.routeId, cb.tripId, cb.lineNumber, cb.operatorName, cb.routeType, " +
                " os.stopId, os.stopName, os.lat, os.lon, ds.stopId, ds.stopName, ds.lat, ds.lon, " +
                " cb.departureMinutesFromMidnight, a.arrivalMinutesFromMidnight " +
                "FROM candidate_boardings cb " +
                "JOIN stop_times a ON a.tripId = cb.tripId AND a.stopSequence > cb.stopSequence " +
                "JOIN stop_times b ON b.tripId = cb.tripId AND b.stopSequence = cb.stopSequence " +
                "JOIN stops os ON os.stopId = b.stopId " +
                "JOIN stops ds ON ds.stopId = a.stopId " +
                "WHERE a.arrivalMinutesFromMidnight >= cb.departureMinutesFromMidnight " +
                "AND a.arrivalMinutesFromMidnight <= ? " +
                "ORDER BY cb.departureMinutesFromMidnight, a.arrivalMinutesFromMidnight LIMIT 1600"
            val queryArgs = args.toMutableList().apply { add((nowMinute + 240).toString()) }.toTypedArray()
            val cursor = db.rawQuery(sql, queryArgs)
            val result = ArrayList<TransitLeg>()
            cursor.use {
                while (it.moveToNext()) {
                    val originId = it.getString(5).toIntOrNull() ?: continue
                    val destinationId = it.getString(9).toIntOrNull() ?: continue
                    result += TransitLeg(
                        routeId = it.getString(0), tripId = it.getString(1),
                        lineNumber = it.getString(2), operatorName = it.getString(3),
                        routeType = it.getString(4), originStopId = originId,
                        originStopName = it.getString(6), originLat = it.getDouble(7), originLon = it.getDouble(8),
                        destinationStopId = destinationId, destinationStopName = it.getString(10),
                        destinationLat = it.getDouble(11), destinationLon = it.getDouble(12),
                        departureMinutes = it.getInt(13), arrivalMinutes = it.getInt(14)
                    )
                }
            }
            return result
        }

        while (queue.isNotEmpty() && expansions < 500 && candidates.size < 40) {
            val state = queue.poll()
            if (state.legs.size >= 3) continue
            val stateKey = "${state.stopId}:${state.legs.size}"
            if (bestArrival[stateKey]?.let { it <= state.arrival } == true) continue
            bestArrival[stateKey] = state.arrival
            expansions++
            val earliestBoard = state.arrival + if (state.legs.isEmpty()) 0 else 5
            val options = nextLegs(state.stopId, earliestBoard)
            for (leg in options) {
                if (leg.destinationStopId in state.visitedStops) continue
                val newLegs = state.legs + leg
                if (leg.destinationStopId in destinationIds) {
                    val destination = destinationById[leg.destinationStopId] ?: continue
                    candidates += TransitItinerary(
                        newLegs, state.walkingToOrigin,
                        distanceMeters(destinationLat, destinationLon, destination.lat, destination.lon),
                        leg.arrivalMinutes, state.walkingTransfers, state.walkingConnections
                    )
                }
                if (newLegs.size < 3 && leg.arrivalMinutes <= nowMinute + 240) {
                    val visitedAfterRide = state.visitedStops + leg.destinationStopId
                    queue.add(SearchState(
                        leg.destinationStopId, leg.arrivalMinutes, newLegs,
                        visitedAfterRide, state.walkingToOrigin, state.walkingTransfers,
                        state.walkingConnections
                    ))
                    nearbyWalkingStops(leg.destinationStopId).forEach { transfer ->
                        if (transfer.toStopId !in visitedAfterRide) {
                            val walkMinutes = kotlin.math.ceil(transfer.distanceMeters / 75.0).toInt().coerceAtLeast(1)
                            queue.add(SearchState(
                                transfer.toStopId, leg.arrivalMinutes + walkMinutes, newLegs,
                                visitedAfterRide + transfer.toStopId, state.walkingToOrigin,
                                state.walkingTransfers + transfer.distanceMeters,
                                state.walkingConnections + transfer
                            ))
                        }
                    }
                }
            }
        }
        if (candidates.isEmpty()) return null
        val distinct = candidates.distinctBy { itinerary ->
            itinerary.legs.joinToString("|") { "${it.tripId}:${it.originStopId}-${it.destinationStopId}" }
        }
        return when (preference) {
            "פחות החלפות" -> distinct.minWithOrNull(compareBy<TransitItinerary> { it.legs.size }.thenBy { it.arrivalMinutes })
            "פחות הליכה" -> distinct.minWithOrNull(
                compareBy<TransitItinerary> { it.walkingToOriginMeters + it.walkingFromDestinationMeters + it.walkingTransferMeters }
                    .thenBy { it.legs.size }.thenBy { it.arrivalMinutes }
            )
            else -> distinct.minWithOrNull(compareBy<TransitItinerary> { it.arrivalMinutes }.thenBy { it.legs.size })
        }
    }

    /** Returns scheduled departures from the static offline timetable, not live predictions. */
    fun getScheduleForStop(stopId: Int): List<BusArrival> {
        val now = LocalTime.now(ZoneId.of("Asia/Jerusalem"))
        val currentMinute = now.hour * 60 + now.minute
        val serviceDay = currentServiceDay()
        val args = buildList {
            add(stopId.toString())
            addAll(activeServiceArgs(serviceDay))
            add(currentMinute.toString())
        }.toTypedArray()
        val cursor = readableDatabase.rawQuery(
            "SELECT DISTINCT r.lineNumber, r.operatorName, r.routeType, st.departureMinutesFromMidnight " +
                "FROM stop_times st " +
                "INNER JOIN trips t ON t.tripId = st.tripId " +
                "INNER JOIN routes r ON r.routeId = t.routeId " +
                "LEFT JOIN calendar c ON c.serviceId = t.serviceId " +
                "WHERE st.stopId = ? AND " + activeServiceSql(serviceDay.calendarColumn) + " " +
                "AND st.departureMinutesFromMidnight >= ? " +
                "ORDER BY st.departureMinutesFromMidnight LIMIT 12",
            args
        )
        val result = mutableListOf<BusArrival>()
        cursor.use {
            while (it.moveToNext()) {
                val departure = it.getInt(3)
                val minutesLeft = (departure - currentMinute).coerceAtLeast(0)
                val clockTime = LocalTime.of((departure / 60) % 24, departure % 60)
                result += BusArrival(
                    lineNumber = it.getString(0),
                    operatorName = it.getString(1),
                    arrivalTimeText = clockTime.format(DateTimeFormatter.ofPattern("HH:mm")),
                    minutesLeft = minutesLeft,
                    transportType = it.getString(2)
                )
            }
        }
        return result
    }

    fun searchOfflinePlaces(query: String): List<OfflinePlace> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()

        val results = mutableListOf<OfflinePlace>()
        val cursor = readableDatabase.rawQuery(
            "SELECT stopName, stopCode, lat, lon FROM stops " +
                "WHERE stopName LIKE ? OR stopCode LIKE ? LIMIT 20",
            arrayOf("%$trimmed%", "%$trimmed%")
        )
        cursor.use {
            while (it.moveToNext()) {
                results += OfflinePlace(
                    name = "${it.getString(0)} (${it.getString(1)})",
                    city = "תחנת תחבורה ציבורית",
                    lat = it.getDouble(2),
                    lon = it.getDouble(3),
                    isStation = true
                )
            }
        }

        val builtInAddresses = listOf(
            OfflinePlace("רחוב יפו 97, ירושלים", "כתובת / מרכז העיר", 31.7845, 35.2140, false),
            OfflinePlace("קניון עזריאלי, תל אביב", "מרכז קניות", 32.0741, 34.7922, false),
            OfflinePlace("רחוב שאולזון 40, הר נוף", "כתובת", 31.7860, 35.1735, false),
            OfflinePlace("הכותל המערבי, ירושלים", "אתר היסטורי", 31.7767, 35.2345, false)
        ).filter { it.name.contains(trimmed, ignoreCase = true) }

        return (results + builtInAddresses).take(20)
    }

    fun toggleFavoriteStop(stopId: Int, isFav: Boolean) {
        val db = writableDatabase
        if (isFav) {
            db.execSQL("INSERT OR IGNORE INTO favorite_stops(stop_id) VALUES (?)", arrayOf(stopId.toString()))
        } else {
            db.execSQL("DELETE FROM favorite_stops WHERE stop_id = ?", arrayOf(stopId.toString()))
        }
    }

    fun saveFavoriteRoute(title: String, origin: OfflinePlace, dest: OfflinePlace) {
        writableDatabase.execSQL(
            "INSERT INTO saved_routes (title, origin_name, dest_name, o_lat, o_lon, d_lat, d_lon) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?)",
            arrayOf(title, origin.name, dest.name, origin.lat, origin.lon, dest.lat, dest.lon)
        )
    }

    fun getFavoriteRoutes(): List<FavoriteRoute> {
        val cursor = readableDatabase.rawQuery("SELECT * FROM saved_routes ORDER BY id DESC", null)
        val result = mutableListOf<FavoriteRoute>()
        cursor.use {
            while (it.moveToNext()) {
                result += FavoriteRoute(
                    it.getInt(0), it.getString(1), it.getString(2), it.getString(3),
                    it.getDouble(4), it.getDouble(5), it.getDouble(6), it.getDouble(7)
                )
            }
        }
        return result
    }

    companion object {
        private const val DATABASE_NAME = "offline_transit_db.db"
        private const val DATABASE_VERSION = 2

        fun distanceMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Int {
            val earthRadiusMeters = 6_371_000.0
            val dLat = Math.toRadians(lat2 - lat1)
            val dLon = Math.toRadians(lon2 - lon1)
            val a = kotlin.math.sin(dLat / 2) * kotlin.math.sin(dLat / 2) +
                kotlin.math.cos(Math.toRadians(lat1)) * kotlin.math.cos(Math.toRadians(lat2)) *
                kotlin.math.sin(dLon / 2) * kotlin.math.sin(dLon / 2)
            return (2 * earthRadiusMeters * kotlin.math.atan2(kotlin.math.sqrt(a), kotlin.math.sqrt(1 - a))).toInt()
        }
    }
}
