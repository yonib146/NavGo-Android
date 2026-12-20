import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.jar.JarFile
import java.util.zip.ZipFile
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.example.offlinetransit"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.example.offlinetransit"
        minSdk = 28
        targetSdk = 36
        versionCode = 15
        versionName = "1.8.0-dev"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            optimization {
                enable = true
                packageScope = setOf(
                    "androidx.**",
                    "kotlin.**",
                    "kotlinx.**"
                )
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    buildFeatures {
        compose = true
    }
}


val brouterReleaseUrl = "https://github.com/abrensch/brouter/releases/download/v1.7.10/brouter-1.7.10.zip"
val brouterReleaseSha256 = "023fec3ba997758e8cd7ab9e1bae52e962af3f00b57683e3de86b84ffad01532"
val brouterArchive = layout.buildDirectory.file("third-party/brouter-1.7.10.zip")
val brouterLibraries = layout.buildDirectory.dir("generated/brouter-libs")

val prepareBrouterLibraries = tasks.register("prepareBrouterLibraries") {
    outputs.dir(brouterLibraries)
    inputs.property("brouterReleaseSha256", brouterReleaseSha256)

    doLast {
        fun sha256(file: File): String =
            MessageDigest.getInstance("SHA-256")
                .digest(file.readBytes())
                .joinToString("") { "%02x".format(it.toInt() and 0xff) }

        val archive = brouterArchive.get().asFile
        archive.parentFile.mkdirs()
        if (!archive.isFile || sha256(archive) != brouterReleaseSha256) {
            archive.delete()
            val connection = URL(brouterReleaseUrl).openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = 20_000
                connection.readTimeout = 60_000
                connection.instanceFollowRedirects = true
                connection.setRequestProperty("User-Agent", "NavGo-Android-Build")
                check(connection.responseCode == HttpURLConnection.HTTP_OK) {
                    "BRouter download failed: HTTP ${connection.responseCode}"
                }
                connection.inputStream.use { input ->
                    archive.outputStream().use { output -> input.copyTo(output) }
                }
            } finally {
                connection.disconnect()
            }
        }
        check(sha256(archive) == brouterReleaseSha256) {
            "BRouter release archive failed SHA-256 verification"
        }

        val outputDirectory = brouterLibraries.get().asFile
        outputDirectory.deleteRecursively()
        check(outputDirectory.mkdirs() || outputDirectory.isDirectory) {
            "Could not create generated BRouter library directory"
        }
        ZipFile(archive).use { zip ->
            // The upstream release contains both modular JARs and an aggregate -all JAR.
            // Use only the aggregate to avoid duplicate classes on Android's classpath.
            val jarEntries = zip.entries().asSequence()
                .filter { !it.isDirectory && it.name.endsWith("-all.jar", ignoreCase = true) }
                .toList()
            check(jarEntries.isNotEmpty()) { "No JAR libraries found in the official BRouter release archive" }
            jarEntries.forEachIndexed { index, entry ->
                val name = entry.name.substringAfterLast('/').ifBlank { "brouter-${index}.jar" }
                val target = File(outputDirectory, name)
                zip.getInputStream(entry).use { input ->
                    target.outputStream().use { output -> input.copyTo(output) }
                }
            }
        }
        val jars = outputDirectory.listFiles { file -> file.isFile && file.extension.equals("jar", true) }
            ?.toList().orEmpty()
        val hasRoutingCore = jars.any { jar ->
            JarFile(jar).use { it.getEntry("btools/router/RoutingEngine.class") != null }
        }
        check(hasRoutingCore) {
            "The downloaded BRouter archive does not contain btools.router.RoutingEngine"
        }
    }
}

tasks.named("preBuild").configure {
    dependsOn(prepareBrouterLibraries)
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation("androidx.core:core-splashscreen:1.0.1")
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")

    // אייקונים
    implementation("androidx.compose.material:material-icons-extended:1.6.4")

    // מפות וקטוריות
    implementation("org.maplibre.gl:android-sdk:11.0.0")
    implementation("org.nanohttpd:nanohttpd:2.3.1")

    // BRouter 1.7.10 is distributed as an upstream release archive. Its JARs
    // are downloaded and SHA-256 verified by prepareBrouterLibraries before preBuild.
    implementation(fileTree(layout.buildDirectory.dir("generated/brouter-libs")) {
        include("*.jar")
    })

    // מיקום GPS
    implementation("com.google.android.gms:play-services-location:21.2.0")

    // תאימות לאנדרואיד
    implementation("androidx.appcompat:appcompat:1.6.1")

    testImplementation(libs.junit)

    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)

    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
