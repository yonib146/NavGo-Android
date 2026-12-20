package com.example.offlinetransit

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Downloads and verifies the four Israel BRouter RD5 segments from the NavGo data release. */
class RoadDataInstaller(context: Context) {
    private val appContext = context.applicationContext
    private val segmentsDirectory = File(appContext.filesDir, "brouter/segments4")

    data class Result(
        val directory: File,
        val downloadedFiles: List<String>,
        val totalBytes: Long
    )

    suspend fun download(
        onProgress: suspend (completedBytes: Long, totalBytes: Long, currentFile: String) -> Unit
    ): Result = withContext(Dispatchers.IO) {
        segmentsDirectory.mkdirs()
        val releaseJson = requestText(RELEASE_API_URL)
        val release = JSONObject(releaseJson)
        val assetsJson = release.getJSONArray("assets")
        val assets = buildMap<String, Asset> {
            for (index in 0 until assetsJson.length()) {
                val item = assetsJson.getJSONObject(index)
                val name = item.optString("name")
                if (name.endsWith(".rd5", ignoreCase = true)) {
                    val digest = item.optString("digest").removePrefix("sha256:")
                        .takeIf { it.matches(Regex("[0-9a-fA-F]{64}")) }
                    put(
                        name,
                        Asset(
                            name = name,
                            size = item.optLong("size", -1L),
                            url = item.optString("browser_download_url"),
                            sha256 = digest
                        )
                    )
                }
            }
        }

        val missing = REQUIRED_SEGMENTS.filterNot { assets.containsKey(it) }
        check(missing.isEmpty()) {
            "חסרים קובצי RD5 במהדורת GitHub האחרונה: ${missing.joinToString()}"
        }

        val selected = REQUIRED_SEGMENTS.map { assets.getValue(it) }
        selected.forEach { asset ->
            check(asset.size > 0L && asset.sha256 != null && asset.url.startsWith("https://")) {
                "לקובץ ${asset.name} חסרים גודל, כתובת HTTPS או חתימת SHA-256 במהדורת GitHub."
            }
        }

        val totalBytes = selected.sumOf { it.size }
        var completedBytes = 0L
        val completedFiles = mutableListOf<String>()

        selected.forEach { asset ->
            val destination = File(segmentsDirectory, asset.name)
            val existingIsValid = destination.isFile &&
                destination.length() == asset.size &&
                sha256(destination).equals(asset.sha256, ignoreCase = true)
            if (existingIsValid) {
                completedBytes += asset.size
                onProgress(completedBytes, totalBytes, asset.name)
                completedFiles += asset.name
                return@forEach
            }
            destination.delete()

            val partial = File(segmentsDirectory, "${asset.name}.part")
            partial.delete()
            val connection = (URL(asset.url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 20_000
                readTimeout = 60_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "NavGo-Android")
            }
            try {
                check(connection.responseCode == HttpURLConnection.HTTP_OK) {
                    "הורדת ${asset.name} נכשלה (HTTP ${connection.responseCode})"
                }
                connection.inputStream.use { input ->
                    FileOutputStream(partial).use { output ->
                        val buffer = ByteArray(128 * 1024)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            output.write(buffer, 0, count)
                            completedBytes += count
                            onProgress(completedBytes, totalBytes, asset.name)
                        }
                        output.fd.sync()
                    }
                }
            } catch (error: Exception) {
                partial.delete()
                throw error
            } finally {
                connection.disconnect()
            }

            check(partial.length() == asset.size) {
                partial.delete()
                "הקובץ ${asset.name} ירד בגודל לא צפוי."
            }
            check(sha256(partial).equals(asset.sha256, ignoreCase = true)) {
                partial.delete()
                "בדיקת SHA-256 של ${asset.name} נכשלה; הקובץ הפגום נמחק."
            }
            if (!partial.renameTo(destination)) {
                destination.delete()
                check(partial.renameTo(destination)) { "לא ניתן לשמור את ${asset.name}" }
            }
            completedFiles += asset.name
        }

        Result(segmentsDirectory, completedFiles, completedBytes)
    }

    private fun requestText(url: String): String {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 20_000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "NavGo-Android")
        }
        return try {
            check(connection.responseCode == HttpURLConnection.HTTP_OK) {
                "לא ניתן לקרוא את פרטי המהדורה מ-GitHub (HTTP ${connection.responseCode})"
            }
            connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered(256 * 1024).use { input ->
            val buffer = ByteArray(256 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val RELEASE_API_URL =
            "https://api.github.com/repos/yonib146/NavGo-Offline-Data/releases/latest"
        val REQUIRED_SEGMENTS = listOf(
            "E30_N25.rd5",
            "E30_N30.rd5",
            "E35_N25.rd5",
            "E35_N30.rd5"
        )
    }

    private data class Asset(
        val name: String,
        val size: Long,
        val url: String,
        val sha256: String?
    )
}
