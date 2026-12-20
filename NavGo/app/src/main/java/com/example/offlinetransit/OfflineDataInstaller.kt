package com.example.offlinetransit

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.ZipInputStream

/** Downloads one compressed data pack and installs its map + transit database outside the APK. */
class OfflineDataInstaller(context: Context) {
    private val app = context.applicationContext
    private val mapFile = File(app.filesDir, MAP_FILE_NAME)
    private val transitFile = app.getDatabasePath(TRANSIT_FILE_NAME)
    private val packFile = File(app.cacheDir, DATA_PACK_ASSET_NAME)
    private val transitPackFile = File(app.cacheDir, TRANSIT_DB_ASSET_NAME)

    data class Progress(val downloaded: Long, val total: Long, val assetName: String) {
        val fraction: Float get() = if (total > 0L) (downloaded.toFloat() / total).coerceIn(0f, 1f) else 0f
        val percent: Int get() = (fraction * 100).toInt()
    }

    data class InstallResult(val mapBytes: Long, val transitBytes: Long, val releaseTag: String)

    fun isInstalled(): Boolean = isValidMap(mapFile) && isValidTransitDatabase(transitFile)

    fun installedBytes(): Long = mapFile.length().coerceAtLeast(0L) + transitFile.length().coerceAtLeast(0L)

    fun download(onProgress: (Progress) -> Unit): InstallResult {
        val release = readLatestRelease()
        val assetsJson = release.getJSONArray("assets")
        fun findAsset(assetName: String): Asset? {
            for (i in 0 until assetsJson.length()) {
                val item = assetsJson.getJSONObject(i)
                if (item.optString("name") == assetName) {
                    return Asset(
                        name = assetName,
                        size = item.optLong("size", -1L),
                        url = item.optString("browser_download_url"),
                        digest = item.optString("digest").removePrefix("sha256:")
                            .takeIf { it.matches(Regex("[0-9a-fA-F]{64}")) }
                    )
                }
            }
            return null
        }
        val mapAsset = requireNotNull(findAsset(DATA_PACK_ASSET_NAME)) {
            "חבילת המפה ${DATA_PACK_ASSET_NAME} לא נמצאה ב-GitHub Releases."
        }
        val transitAsset = requireNotNull(findAsset(TRANSIT_DB_ASSET_NAME)) {
            "מסד התחבורה החדש עדיין לא פורסם. יש להעלות ל-GitHub Release את ${TRANSIT_DB_ASSET_NAME}."
        }
        check(transitAsset.digest != null) { "לחבילת מסד התחבורה חסרה חתימת SHA-256 ב-GitHub Release." }

        val preferences = app.getSharedPreferences("navgo_data_versions", Context.MODE_PRIVATE)
        val mapVersion = "${mapAsset.size}:${mapAsset.digest.orEmpty()}"
        val transitVersion = "${transitAsset.size}:${transitAsset.digest.orEmpty()}"
        val unchanged = preferences.getString("asset_${mapAsset.name}", null) == mapVersion &&
            preferences.getString("asset_${transitAsset.name}", null) == transitVersion
        if (isInstalled() && unchanged) {
            onProgress(Progress(1L, 1L, "נתונים מותקנים"))
            return InstallResult(mapFile.length(), transitFile.length(), release.optString("tag_name", "latest"))
        }

        downloadAsset(mapAsset, packFile, onProgress)
        downloadAsset(transitAsset, transitPackFile, onProgress)

        val mapTemp = File(mapFile.parentFile, "${mapFile.name}.installing")
        val transitTemp = File(transitFile.parentFile, "${transitFile.name}.installing")
        mapTemp.delete()
        transitTemp.delete()
        extractMapFromPack(mapTemp)
        extractTransitDatabase(transitTemp)

        check(isValidMap(mapTemp)) { "קובץ המפה בחבילה אינו תקין." }
        check(isValidTransitDatabase(transitTemp)) { "מסד התחבורה החדש אינו תקין או שחסרות בו טבלאות GTFS." }

        replaceFile(mapTemp, mapFile)
        replaceFile(transitTemp, transitFile)
        check(isInstalled()) { "התקנת הנתונים הסתיימה, אך בדיקת התקינות הסופית נכשלה." }

        preferences.edit()
            .putString("asset_${mapAsset.name}", mapVersion)
            .putString("asset_${transitAsset.name}", transitVersion)
            .apply()
        packFile.delete()
        transitPackFile.delete()
        return InstallResult(mapFile.length(), transitFile.length(), release.optString("tag_name", "latest"))
    }

    private fun downloadAsset(asset: Asset, destination: File, onProgress: (Progress) -> Unit) {
        destination.parentFile?.mkdirs()
        var lastError: Exception? = null
        repeat(3) { attempt ->
            var connection: HttpURLConnection? = null
            try {
                val existing = if (destination.exists()) destination.length() else 0L
                connection = (URL(asset.url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 25_000
                    readTimeout = 180_000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "NavGo-Android")
                    setRequestProperty("Accept", "application/octet-stream")
                    if (existing > 0L) setRequestProperty("Range", "bytes=$existing-")
                }
                val response = connection.responseCode
                val append = existing > 0L && response == HttpURLConnection.HTTP_PARTIAL
                if (response == 416 && existing > 0L) destination.delete()
                check(response == HttpURLConnection.HTTP_OK || append) {
                    "הורדת ${asset.name} נכשלה (HTTP $response)."
                }
                if (!append && existing > 0L) destination.delete()
                val downloadedBefore = if (append) existing else 0L
                val total = asset.size.takeIf { it > 0L }
                    ?: (connection.contentLengthLong.takeIf { it > 0L }?.plus(downloadedBefore) ?: -1L)
                var downloaded = downloadedBefore
                connection.inputStream.use { input ->
                    FileOutputStream(destination.absolutePath, append).use { output ->
                        val buffer = ByteArray(256 * 1024)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            output.write(buffer, 0, count)
                            downloaded += count
                            onProgress(Progress(downloaded, total, asset.name))
                        }
                        output.fd.sync()
                    }
                }
                if (asset.size > 0L) check(destination.length() == asset.size) {
                    "גודל ${asset.name} אינו תואם למקור (${destination.length()} מתוך ${asset.size} בתים)."
                }
                asset.digest?.let { expected ->
                    if (!sha256(destination).equals(expected, ignoreCase = true)) {
                        destination.delete()
                        error("בדיקת SHA-256 של ${asset.name} נכשלה. הקובץ הפגום נמחק; ניתן לנסות הורדה מלאה מחדש.")
                    }
                }
                return
            } catch (error: Exception) {
                lastError = error
                if (attempt < 2) Thread.sleep(800L * (attempt + 1))
            } finally {
                connection?.disconnect()
            }
        }
        throw lastError ?: IllegalStateException("הורדת ${asset.name} נכשלה.")
    }

    private fun extractMapFromPack(mapTemp: File) {
        var foundMap = false
        ZipInputStream(packFile.inputStream().buffered(256 * 1024)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (!entry.isDirectory) {
                    when (entry.name) {
                        MAP_ASSET_ENTRY -> {
                            FileOutputStream(mapTemp.absolutePath, false).use { output ->
                                zip.copyTo(output, 256 * 1024); output.fd.sync()
                            }
                            foundMap = true
                        }
                        // The legacy pack contains an old timetable DB; it is intentionally ignored.
                        TRANSIT_ASSET_ENTRY -> { while (zip.read(ByteArray(64 * 1024)) >= 0) { } }
                        else -> error("קובץ לא צפוי בחבילת המפה: ${entry.name}")
                    }
                }
                zip.closeEntry()
            }
        }
        check(foundMap) { "חבילת המפה אינה מכילה ${MAP_ASSET_ENTRY}." }
    }

    private fun extractTransitDatabase(transitTemp: File) {
        var foundDatabase = false
        ZipInputStream(transitPackFile.inputStream().buffered(256 * 1024)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (!entry.isDirectory) {
                    check(entry.name == TRANSIT_ASSET_ENTRY) {
                        "קובץ לא צפוי בחבילת מסד התחבורה: ${entry.name}"
                    }
                    FileOutputStream(transitTemp.absolutePath, false).use { output ->
                        zip.copyTo(output, 256 * 1024); output.fd.sync()
                    }
                    foundDatabase = true
                }
                zip.closeEntry()
            }
        }
        check(foundDatabase) { "חבילת מסד התחבורה אינה מכילה ${TRANSIT_ASSET_ENTRY}." }
    }

    private fun replaceFile(source: File, destination: File) {
        destination.parentFile?.mkdirs()
        if (!source.renameTo(destination)) {
            val backup = File(destination.parentFile, destination.name + ".previous")
            backup.delete()
            if (destination.exists()) check(destination.renameTo(backup)) { "לא ניתן לשמור גיבוי של ${destination.name}." }
            if (!source.renameTo(destination)) {
                if (backup.exists()) backup.renameTo(destination)
                error("לא ניתן להתקין את ${destination.name}.")
            }
            backup.delete()
        }
    }

    private fun readLatestRelease(): JSONObject {
        val connection = (URL(RELEASE_API_URL).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 25_000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "NavGo-Android")
        }
        return try {
            check(connection.responseCode == HttpURLConnection.HTTP_OK) {
                "לא ניתן לבדוק את גרסת הנתונים ב-GitHub (HTTP ${connection.responseCode})."
            }
            JSONObject(connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() })
        } finally {
            connection.disconnect()
        }
    }

    private fun isValidMap(file: File): Boolean = validateSqlite(
        file,
        requiredTables = setOf("map", "images"),
        nonEmptyTables = setOf("map", "images")
    )

    private fun isValidTransitDatabase(file: File): Boolean = validateSqlite(
        file,
        requiredTables = setOf("stops", "routes", "stop_times", "trips", "calendar", "trip_id_to_date", "shapes"),
        nonEmptyTables = setOf("stops", "routes", "stop_times", "trips")
    )

    private fun validateSqlite(
        file: File,
        requiredTables: Set<String>,
        nonEmptyTables: Set<String>
    ): Boolean {
        if (!file.exists() || file.length() < 1024L) return false
        return try {
            val db = SQLiteDatabase.openDatabase(file.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
            db.use {
                val integrityOk = it.rawQuery("PRAGMA quick_check(1)", null).use { cursor ->
                    cursor.moveToFirst() && cursor.getString(0) == "ok"
                }
                if (!integrityOk) return@use false

                val cursor = it.rawQuery("SELECT name FROM sqlite_master WHERE type='table'", null)
                val names = mutableSetOf<String>()
                cursor.use { c -> while (c.moveToNext()) names += c.getString(0) }
                if (!names.containsAll(requiredTables)) return@use false

                nonEmptyTables.all { table ->
                    // Table names are selected only from the fixed internal allow-list above.
                    it.rawQuery("SELECT 1 FROM $table LIMIT 1", null).use { rows -> rows.moveToFirst() }
                }
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered(256 * 1024).use { input ->
            val buffer = ByteArray(256 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private data class Asset(val name: String, val size: Long, val url: String, val digest: String?)

    companion object {
        const val MAP_FILE_NAME = "navgo-israel.mbtiles"
        const val TRANSIT_FILE_NAME = "offline_transit_db.db"
        const val DATA_PACK_ASSET_NAME = "navgo-offline-data.zip"
        const val TRANSIT_DB_ASSET_NAME = "navgo-transit-db.zip"
        private const val MAP_ASSET_ENTRY = "israel-map.mbtiles"
        private const val TRANSIT_ASSET_ENTRY = "offline_transit_db.db"
        private const val RELEASE_API_URL =
            "https://api.github.com/repos/yonib146/NavGo-Offline-Data/releases/latest"
    }
}
