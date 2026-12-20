package com.example.offlinetransit

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import fi.iki.elonen.NanoHTTPD
import java.io.ByteArrayInputStream
import java.io.File

/** Serves the downloaded OpenMapTiles vector MBTiles database to MapLibre on loopback only. */
class OfflineMbtilesServer(context: Context) : NanoHTTPD(HOST, PORT) {
    private val appContext = context.applicationContext
    private val databaseFile = File(appContext.filesDir, OfflineDataInstaller.MAP_FILE_NAME)
    @Volatile private var tilesDatabase: SQLiteDatabase? = null
    @Volatile private var displaySettings: MapDisplaySettings = MapDisplaySettings.load(appContext)

    fun updateDisplaySettings(settings: MapDisplaySettings) {
        displaySettings = settings
    }

    fun startOfflineServer() {
        check(databaseFile.exists() && databaseFile.length() > 0L) {
            "מפת האופליין עדיין לא הורדה. יש להוריד אותה במסך הפתיחה או בהגדרות."
        }
        tilesDatabase = SQLiteDatabase.openDatabase(
            databaseFile.absolutePath,
            null,
            SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS
        )
        start(SOCKET_READ_TIMEOUT, false)
    }

    override fun serve(session: IHTTPSession): Response {
        return when {
            session.uri == "/style.json" -> textResponse(Response.Status.OK, styleJson(), "application/json")
            session.uri.startsWith("/tiles/") -> serveTile(session.uri)
            else -> textResponse(Response.Status.NOT_FOUND, "Not found", "text/plain")
        }
    }

    private fun serveTile(uri: String): Response {
        val parts = uri.removePrefix("/tiles/").removeSuffix(".pbf").split('/')
        if (parts.size != 3) return textResponse(Response.Status.BAD_REQUEST, "Invalid tile", "text/plain")
        val z = parts[0].toIntOrNull() ?: return textResponse(Response.Status.BAD_REQUEST, "Invalid zoom", "text/plain")
        val x = parts[1].toIntOrNull() ?: return textResponse(Response.Status.BAD_REQUEST, "Invalid x", "text/plain")
        val y = parts[2].toIntOrNull() ?: return textResponse(Response.Status.BAD_REQUEST, "Invalid y", "text/plain")
        if (z !in 0..14 || x < 0 || y < 0 || x >= (1 shl z) || y >= (1 shl z)) {
            return textResponse(Response.Status.NOT_FOUND, "Tile outside coverage", "text/plain")
        }

        // MBTiles uses TMS row numbering; MapLibre requests XYZ rows.
        val tmsY = (1 shl z) - 1 - y
        val cursor = tilesDatabase?.rawQuery(
            "SELECT i.tile_data FROM map m INNER JOIN images i ON i.tile_id = m.tile_id " +
                "WHERE m.zoom_level = ? AND m.tile_column = ? AND m.tile_row = ? LIMIT 1",
            arrayOf(z.toString(), x.toString(), tmsY.toString())
        ) ?: return textResponse(Response.Status.SERVICE_UNAVAILABLE, "Map database unavailable", "text/plain")

        val tileBytes = cursor.use { if (it.moveToFirst()) it.getBlob(0) else null }
            ?: return textResponse(Response.Status.NOT_FOUND, "Tile not found", "text/plain")

        return newFixedLengthResponse(
            Response.Status.OK,
            "application/x-protobuf",
            ByteArrayInputStream(tileBytes),
            tileBytes.size.toLong()
        ).apply {
            addHeader("Content-Encoding", "gzip")
            addHeader("Access-Control-Allow-Origin", "*")
            addHeader("Cache-Control", "public, max-age=86400")
        }
    }

    private fun textResponse(status: Response.IStatus, body: String, mimeType: String): Response =
        newFixedLengthResponse(status, mimeType, body).apply {
            addHeader("Access-Control-Allow-Origin", "*")
            addHeader("Cache-Control", "no-store")
        }


    override fun stop() {
        super.stop()
        tilesDatabase?.close()
        tilesDatabase = null
    }

    companion object {
        const val HOST = "127.0.0.1"
        const val PORT = 8765
        private const val SOCKET_READ_TIMEOUT = 5_000
    }

    private fun styleJson(): String {
        val dark = displaySettings.appearance == "dark"
        val contrast = displaySettings.appearance == "contrast"
        val background = when {
            dark -> "#17212b"
            contrast -> "#ffffff"
            else -> "#e9e7df"
        }
        val land = when {
            dark -> "#263746"
            contrast -> "#f2f2f2"
            else -> "#e2e8d9"
        }
        val water = when {
            dark -> "#164e70"
            contrast -> "#b5d9ff"
            else -> "#a9d5e8"
        }
        val layers = mutableListOf<String>()
        layers += """{"id":"background","type":"background","paint":{"background-color":"$background"}}"""
        layers += """{"id":"landcover","type":"fill","source":"openmaptiles","source-layer":"landcover","paint":{"fill-color":"$land","fill-opacity":0.85}}"""
        layers += """{"id":"landuse","type":"fill","source":"openmaptiles","source-layer":"landuse","paint":{"fill-color":"$land","fill-opacity":0.65}}"""
        layers += """{"id":"water","type":"fill","source":"openmaptiles","source-layer":"water","paint":{"fill-color":"$water"}}"""
        if (displaySettings.showBuildings && displaySettings.show3dBuildings) {
            layers += """{"id":"building-3d","type":"fill-extrusion","source":"openmaptiles","source-layer":"building","minzoom":14,"paint":{"fill-extrusion-color":"${if (dark) "#52697a" else "#b9b6ad"}","fill-extrusion-height":["interpolate",["linear"],["zoom"],14,0,15,["coalesce",["get","render_height"],["get","height"],8]],"fill-extrusion-base":["coalesce",["get","render_min_height"],["get","min_height"],0],"fill-extrusion-opacity":0.92,"fill-extrusion-vertical-gradient":true}}"""
        } else if (displaySettings.showBuildings) {
            layers += """{"id":"building","type":"fill","source":"openmaptiles","source-layer":"building","minzoom":13,"paint":{"fill-color":"${if (dark) "#40505d" else "#d6d1c7"}","fill-opacity":0.8}}"""
        }
        if (displaySettings.showRoads) {
            layers += """{"id":"transportation-casing","type":"line","source":"openmaptiles","source-layer":"transportation","paint":{"line-color":"${if (dark) "#8fa3b5" else "#c9c4ba"}","line-width":["interpolate",["linear"],["zoom"],5,0.6,14,4.0]}}"""
            layers += """{"id":"transportation","type":"line","source":"openmaptiles","source-layer":"transportation","paint":{"line-color":"${if (dark) "#d8e2eb" else "#ffffff"}","line-width":["interpolate",["linear"],["zoom"],5,0.3,14,2.5]}}"""
        }
        if (displaySettings.showBoundaries) {
            layers += """{"id":"boundary","type":"line","source":"openmaptiles","source-layer":"boundary","paint":{"line-color":"${if (dark) "#e4a85c" else "#8b6f61"}","line-width":1.4,"line-dasharray":[2,2]}}"""
        }
        return """{"version":8,"name":"NavGo Offline Israel","sources":{"openmaptiles":{"type":"vector","tiles":["http://127.0.0.1:8765/tiles/{z}/{x}/{y}.pbf"],"minzoom":0,"maxzoom":14,"attribution":"© OpenStreetMap contributors · © MapTiler"}},"layers":[${layers.joinToString(",") }]}"""
    }
}
