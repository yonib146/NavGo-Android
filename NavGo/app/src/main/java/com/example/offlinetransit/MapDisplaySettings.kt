package com.example.offlinetransit

import android.content.Context

/** Presentation preferences for the offline vector map. */
data class MapDisplaySettings(
    val appearance: String = "standard",
    val showBuildings: Boolean = true,
    val showRoads: Boolean = true,
    val showBoundaries: Boolean = false,
    val show3dBuildings: Boolean = false,
    val cameraTilt: Float = 0f,
    val initialZoom: Float = 13.5f
) {
    companion object {
        private const val PREFS = "navgo_map_preferences"

        fun load(context: Context): MapDisplaySettings {
            val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            return MapDisplaySettings(
                appearance = p.getString("appearance", "standard") ?: "standard",
                showBuildings = p.getBoolean("show_buildings", true),
                showRoads = p.getBoolean("show_roads", true),
                showBoundaries = p.getBoolean("show_boundaries", false),
                show3dBuildings = p.getBoolean("show_3d_buildings", false),
                cameraTilt = p.getFloat("camera_tilt", 0f).coerceIn(0f, 60f),
                initialZoom = p.getFloat("initial_zoom", 13.5f).coerceIn(8f, 17f)
            )
        }

        fun save(context: Context, value: MapDisplaySettings) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString("appearance", value.appearance)
                .putBoolean("show_buildings", value.showBuildings)
                .putBoolean("show_roads", value.showRoads)
                .putBoolean("show_boundaries", value.showBoundaries)
                .putBoolean("show_3d_buildings", value.show3dBuildings)
                .putFloat("camera_tilt", value.cameraTilt.coerceIn(0f, 60f))
                .putFloat("initial_zoom", value.initialZoom.coerceIn(8f, 17f))
                .apply()
        }
    }
}
