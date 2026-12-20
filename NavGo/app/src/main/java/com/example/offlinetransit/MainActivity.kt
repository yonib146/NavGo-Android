package com.example.offlinetransit

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.os.Bundle
import android.os.Looper
import android.os.Handler
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.location.GnssStatus
import android.content.pm.PackageManager
import android.os.Build
import android.speech.SpeechRecognizer
import android.speech.RecognizerIntent
import android.speech.RecognitionListener
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.layout.ContentScale
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.android.gms.location.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.remember
import androidx.compose.runtime.DisposableEffect
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapView
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point
import androidx.compose.material3.BottomSheetScaffold
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberStandardBottomSheetState
import androidx.compose.material3.rememberBottomSheetScaffoldState
import androidx.compose.ui.window.Dialog
import com.example.offlinetransit.ui.theme.NavGoTheme
import com.example.offlinetransit.ui.theme.ThemeMode
import androidx.compose.material3.RadioButton
import androidx.compose.material3.HorizontalDivider
class MainActivity : ComponentActivity() {
    private var nfcAdapter: NfcAdapter? = null
    private var fusedLocationClient: FusedLocationProviderClient? = null
    private var gpsLocationManager: LocationManager? = null
    private var gpsLocationListener: LocationListener? = null
    private var networkLocationListener: LocationListener? = null
    private var gnssStatusCallback: GnssStatus.Callback? = null
    private var locationCallback: LocationCallback? = null
    private var activeLocationRequest: LocationRequest? = null
    private var locationUpdatesActive = false
    private var transitDbHelper: OfflineTransitHelper? = null
    private var navController: LiveNavController? = null
    private var ravKavState by mutableStateOf<RavKavInfo?>(null)
    private var ravKavStatus by mutableStateOf("הצמד כרטיס רב-קו לגב המכשיר לסריקה מיידית")
    private var activeAppLanguage by mutableStateOf("iw")
    private var currentLat by mutableDoubleStateOf(31.7891)
    private var currentLon by mutableDoubleStateOf(35.2034)
    private var currentGpsAccuracy by mutableFloatStateOf(Float.NaN)
    private var lastAcceptedLocationTimeMillis = 0L
    private var visibleSatellites by mutableIntStateOf(0)
    private var satellitesUsedInFix by mutableIntStateOf(0)
    private var hasGpsFix by mutableStateOf(false)
    private var hasGnssFix by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)

        val navigationController = LiveNavController(this)
        navController = navigationController
        nfcAdapter = NfcAdapter.getDefaultAdapter(this)

        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this)
        gpsLocationManager = getSystemService(LOCATION_SERVICE) as LocationManager

        val locationRequest = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1000L)
            .setMinUpdateIntervalMillis(1000L)
            .setMaxUpdateDelayMillis(0L)
            .setMinUpdateDistanceMeters(0f)
            .setWaitForAccurateLocation(true)
            .build()
        activeLocationRequest = locationRequest
        locationCallback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                result.lastLocation?.let { updateBestLocation(it) }
            }
        }

        val permissionLauncher = registerForActivityResult(
            ActivityResultContracts.RequestMultiplePermissions()
        ) { perms ->
            if (perms[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
                perms[Manifest.permission.ACCESS_COARSE_LOCATION] == true) {
                startHighAccuracyLocationUpdates(locationRequest)
            }
        }

        permissionLauncher.launch(
            arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION,
                Manifest.permission.POST_NOTIFICATIONS
            )
        )

        setContent {
            var showBrandIntro by remember { mutableStateOf(true) }
            LaunchedEffect(Unit) { delay(2600); showBrandIntro = false }
            var dbHelper by remember { mutableStateOf<OfflineTransitHelper?>(null) }
            var dataInstalled by remember { mutableStateOf(OfflineDataInstaller(applicationContext).isInstalled()) }
            var databaseError by remember { mutableStateOf<String?>(null) }
            var downloadingData by remember { mutableStateOf(false) }
            var dataProgress by remember { mutableFloatStateOf(0f) }
            var dataProgressLabel by remember { mutableStateOf("ממתין להתחלת ההורדה") }
            var themeMode by remember { mutableStateOf(ThemeMode.SYSTEM) }
            var lang by remember { mutableStateOf(getSharedPreferences("navgo_preferences", MODE_PRIVATE).getString("language", "iw") ?: "iw") }
            var mapSettings by remember { mutableStateOf(MapDisplaySettings.load(applicationContext)) }
            val installScope = rememberCoroutineScope()
            val mainHandler = remember { Handler(Looper.getMainLooper()) }
            val dir = if (lang == "iw") LayoutDirection.Rtl else LayoutDirection.Ltr
            LaunchedEffect(lang) {
                activeAppLanguage = lang
                navigationController.updateLanguage(lang)
                ravKavStatus = tr(lang, "הצמד כרטיס רב-קו לגב המכשיר לסריקה מיידית", "Hold your Rav-Kav against the back of the phone to scan", "Placez votre Rav-Kav contre l’arrière du téléphone pour le lire", "Acerca tu Rav-Kav a la parte trasera del teléfono para escanearlo")
            }

            LaunchedEffect(dataInstalled) {
                if (dataInstalled && dbHelper == null) {
                    try {
                        val helper = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            OfflineTransitHelper(applicationContext)
                        }
                        transitDbHelper = helper
                        dbHelper = helper
                        databaseError = null
                    } catch (error: Exception) {
                        databaseError = error.localizedMessage ?: "לא ניתן לטעון את נתוני התחבורה"
                    }
                }
            }

            CompositionLocalProvider(LocalLayoutDirection provides dir) {
                Box(Modifier.fillMaxSize()) {
                NavGoTheme(themeMode = themeMode) {
                    val helper = dbHelper
                    when {
                        !dataInstalled -> DatasetSetupScreen(
                            currentLang = lang,
                            downloading = downloadingData,
                            progress = dataProgress,
                            progressLabel = dataProgressLabel,
                            error = databaseError,
                            onDownload = {
                                if (!downloadingData) installScope.launch {
                                    downloadingData = true
                                    databaseError = null
                                    dataProgress = 0f
                                    dataProgressLabel = "מתחבר למאגר הנתונים…"
                                    try {
                                        val result = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                            OfflineDataInstaller(applicationContext).download { progress ->
                                                mainHandler.post {
                                                    dataProgress = progress.fraction
                                                    dataProgressLabel = "${progress.assetName} · ${progress.percent}%"
                                                }
                                            }
                                        }
                                        dataProgress = 1f
                                        dataProgressLabel = "ההתקנה הושלמה · ${result.releaseTag}"
                                        dataInstalled = true
                                    } catch (error: Exception) {
                                        databaseError = error.localizedMessage ?: "הורדת הנתונים נכשלה"
                                    } finally {
                                        downloadingData = false
                                    }
                                }
                            }
                        )
                        helper == null -> Box(
                            modifier = Modifier.fillMaxSize().padding(24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                CircularProgressIndicator()
                                Spacer(Modifier.height(12.dp))
                                Text(tr(lang, "מפעיל את Nav&Go…", "Starting Nav&Go…", "Démarrage de Nav&Go…", "Iniciando Nav&Go…"))
                                databaseError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                            }
                        }
                        else -> MainScreen(
                            dbHelper = helper,
                            navController = navigationController,
                            userLat = currentLat,
                            userLon = currentLon,
                            gpsAccuracyMeters = currentGpsAccuracy,
                            satellitesVisible = visibleSatellites,
                            satellitesUsed = satellitesUsedInFix,
                            gpsHasFix = hasGpsFix,
                            ravKavInfo = ravKavState,
                            ravKavMessage = ravKavStatus,
                            themeMode = themeMode,
                            currentLang = lang,
                            mapSettings = mapSettings,
                            onMapSettingsChange = { mapSettings = it; MapDisplaySettings.save(applicationContext, it) },
                            onThemeChange = { themeMode = it },
                            onLangChange = {
                                lang = it
                                activeAppLanguage = it
                                getSharedPreferences("navgo_preferences", MODE_PRIVATE).edit().putString("language", it).apply()
                                navigationController.updateLanguage(it)
                            }
                        )
                    }
                }
                if (showBrandIntro) BrandIntroSplash()
                }
            }
        }
    }

    private fun updateBestLocation(location: Location) {
        // Reject stale/out-of-order fixes; a previously excellent fix must not freeze the map
        // after the user has moved or returned to the app after a long pause.
        val now = System.currentTimeMillis()
        if (location.time <= 0L || now - location.time > 120_000L || location.time - now > 10_000L) return
        if (lastAcceptedLocationTimeMillis > 0L && location.time < lastAcceptedLocationTimeMillis - 5_000L) return
        val currentFixStale = lastAcceptedLocationTimeMillis == 0L ||
            now - lastAcceptedLocationTimeMillis > 15_000L
        val accuracy = if (location.hasAccuracy()) location.accuracy else Float.POSITIVE_INFINITY
        val networkOnly = location.provider == LocationManager.NETWORK_PROVIDER
        if (networkOnly && (!accuracy.isFinite() || accuracy > 150f) && hasGpsFix) return
        val currentIsGood = currentGpsAccuracy.isFinite() && currentGpsAccuracy <= 25f
        val accept = !hasGpsFix || currentFixStale ||
            (accuracy.isFinite() && (!currentGpsAccuracy.isFinite() || accuracy < currentGpsAccuracy - 2f)) ||
            (location.provider == LocationManager.GPS_PROVIDER && accuracy.isFinite() &&
                (!currentIsGood || accuracy <= currentGpsAccuracy + 15f))
        if (accept) {
            currentLat = location.latitude
            currentLon = location.longitude
            lastAcceptedLocationTimeMillis = location.time
            if (accuracy.isFinite()) currentGpsAccuracy = accuracy
            hasGpsFix = true
        }
        if (location.provider == LocationManager.GPS_PROVIDER && accuracy.isFinite() && accuracy <= 50f) {
            hasGnssFix = true
        }
    }

    @SuppressLint("MissingPermission")
    private fun startHighAccuracyLocationUpdates(request: LocationRequest) {
        val fineGranted = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        val coarseGranted = checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        if ((!fineGranted && !coarseGranted) || locationUpdatesActive) return
        locationUpdatesActive = true

        try {
            fusedLocationClient?.lastLocation?.addOnSuccessListener { cached ->
                if (cached != null && System.currentTimeMillis() - cached.time < 30_000L) {
                    updateBestLocation(cached)
                }
            }
            fusedLocationClient?.requestLocationUpdates(
                request, locationCallback ?: return, Looper.getMainLooper()
            )
        } catch (_: SecurityException) {
            locationUpdatesActive = false
        }

        // Cellular/Wi-Fi network positioning is a coarse fallback for first fix and indoor use.
        // Fused Location already combines these signals where available; this explicit listener
        // is only supplemental and is never allowed to replace a substantially better fix.
        try {
            val manager = gpsLocationManager
            if (manager?.isProviderEnabled(LocationManager.NETWORK_PROVIDER) == true) {
                val listener = object : LocationListener {
                    override fun onLocationChanged(location: Location) = updateBestLocation(location)
                }
                networkLocationListener = listener
                manager.requestLocationUpdates(
                    LocationManager.NETWORK_PROVIDER, 10_000L, 25f, listener, Looper.getMainLooper()
                )
            }
        } catch (_: SecurityException) { } catch (_: IllegalArgumentException) { }

        // A direct GPS_PROVIDER request provides a GNSS-only fallback and avoids depending
        // on Wi-Fi/network positioning. The fused provider remains active as a secondary source.
        if (fineGranted) {
            try {
                val manager = gpsLocationManager
                if (manager?.isProviderEnabled(LocationManager.GPS_PROVIDER) == true) {
                    val listener = object : LocationListener {
                        override fun onLocationChanged(location: Location) = updateBestLocation(location)
                    }
                    gpsLocationListener = listener
                    manager.requestLocationUpdates(
                        LocationManager.GPS_PROVIDER, 1000L, 0f, listener, Looper.getMainLooper()
                    )
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                        val callback = object : GnssStatus.Callback() {
                            override fun onSatelliteStatusChanged(status: GnssStatus) {
                                var visible = 0
                                var used = 0
                                for (i in 0 until status.satelliteCount) {
                                    visible++
                                    if (status.usedInFix(i)) used++
                                }
                                visibleSatellites = visible
                                satellitesUsedInFix = used
                            }
                        }
                        gnssStatusCallback = callback
                        manager.registerGnssStatusCallback(callback, Handler(Looper.getMainLooper()))
                    }
                }
            } catch (_: SecurityException) { }
        }
    }

    override fun onResume() {
        super.onResume()
        activeLocationRequest?.let { startHighAccuracyLocationUpdates(it) }
        val intent = Intent(this, javaClass).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val pending = PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_MUTABLE)
        if (nfcAdapter?.isEnabled == true) {
            nfcAdapter?.enableForegroundDispatch(this, pending, null, null)
        }
    }

    private fun stopLocationUpdates() {
        locationCallback?.let { callback -> fusedLocationClient?.removeLocationUpdates(callback) }
        try { gpsLocationListener?.let { gpsLocationManager?.removeUpdates(it) } } catch (_: SecurityException) { }
        try { networkLocationListener?.let { gpsLocationManager?.removeUpdates(it) } } catch (_: SecurityException) { }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            try { gnssStatusCallback?.let { gpsLocationManager?.unregisterGnssStatusCallback(it) } } catch (_: Exception) { }
        }
        locationUpdatesActive = false
    }

    override fun onPause() {
        if (nfcAdapter?.isEnabled == true) {
            nfcAdapter?.disableForegroundDispatch(this)
        }
        stopLocationUpdates()
        super.onPause()
    }

    override fun onDestroy() {
        stopLocationUpdates()
        transitDbHelper?.close()
        navController?.release()
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val tag: Tag? = intent.getParcelableExtra(NfcAdapter.EXTRA_TAG)
        tag?.let {
            ravKavStatus = tr(activeAppLanguage, "מתחבר לכרטיס הרב־קו…", "Connecting to the Rav-Kav card…", "Connexion à la carte Rav-Kav…", "Conectando con la tarjeta Rav-Kav…")
            lifecycleScope.launch {
                val result = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    RavKavScanner.scan(it, activeAppLanguage)
                }
                result.onSuccess { info ->
                    ravKavState = info
                    ravKavStatus = tr(activeAppLanguage, "הכרטיס זוהה ויישום Calypso נבחר. פענוח נתוני הכרטיס עדיין נדרש.", "Card detected and Calypso application selected. Card data decoding is still required.", "Carte détectée et application Calypso sélectionnée. Le décodage des données reste nécessaire.", "Tarjeta detectada y aplicación Calypso seleccionada. Aún es necesario descodificar los datos.")
                }.onFailure { err ->
                    ravKavState = null
                    ravKavStatus = err.message ?: tr(activeAppLanguage, "שגיאת קריאה", "Read error", "Erreur de lecture", "Error de lectura")
                }
            }
        }
    }
}

fun tr(
    language: String,
    hebrew: String,
    english: String,
    french: String,
    spanish: String
): String {
    return when (language) {
        "en" -> english
        "fr" -> french
        "es" -> spanish
        else -> hebrew
    }
}

/** Shared translations for concise UI labels; longer dynamic messages use explicit tr() calls. */
private val commonUiTranslations = mapOf(
    "מתקינים את נתוני ישראל" to listOf("Installing Israel data", "Installation des données d’Israël", "Instalando los datos de Israel"),
    "הגדרות" to listOf("Settings", "Paramètres", "Ajustes"),
    "הגדרות מפה" to listOf("Map settings", "Paramètres de la carte", "Ajustes del mapa"),
    "מראה המפה" to listOf("Map appearance", "Apparence de la carte", "Aspecto del mapa"),
    "רגיל" to listOf("Standard", "Standard", "Estándar"),
    "כהה" to listOf("Dark", "Sombre", "Oscuro"),
    "ניגודיות גבוהה" to listOf("High contrast", "Contraste élevé", "Alto contraste"),
    "הצגת מבנים" to listOf("Show buildings", "Afficher les bâtiments", "Mostrar edificios"),
    "מבנים בתלת־ממד" to listOf("3D buildings", "Bâtiments 3D", "Edificios 3D"),
    "הצגת כבישים" to listOf("Show roads", "Afficher les routes", "Mostrar carreteras"),
    "הצגת גבולות" to listOf("Show borders", "Afficher les limites", "Mostrar límites"),
    "אודות" to listOf("About", "À propos", "Acerca de"),
    "המיקום שלי" to listOf("My location", "Ma position", "Mi ubicación"),
    "המפה האופליין לא זמינה" to listOf("Offline map unavailable", "Carte hors ligne indisponible", "Mapa sin conexión no disponible"),
    "הקרא שוב" to listOf("Repeat", "Répéter", "Repetir"),
    "השלב הבא" to listOf("Next step", "Étape suivante", "Siguiente paso"),
    "סיים ניווט" to listOf("End navigation", "Terminer la navigation", "Finalizar navegación"),
    "לאן נוסעים?" to listOf("Where to?", "Où aller ?", "¿Adónde vamos?"),
    "חיפוש יעד, תחנה או קו" to listOf("Search destination, stop, or line", "Rechercher une destination, un arrêt ou une ligne", "Buscar destino, parada o línea"),
    "חיפוש מתקדם" to listOf("Advanced search", "Recherche avancée", "Búsqueda avanzada"),
    "חיפוש ותכנון נסיעה" to listOf("Search and plan a trip", "Rechercher et planifier un trajet", "Buscar y planificar un viaje"),
    "חיפוש לפי" to listOf("Search by", "Rechercher par", "Buscar por"),
    "חיפוש" to listOf("Search", "Rechercher", "Buscar"),
    "נקה חיפוש" to listOf("Clear search", "Effacer la recherche", "Borrar búsqueda"),
    "מוצא (המיקום הנוכחי)" to listOf("Origin (current location)", "Départ (position actuelle)", "Origen (ubicación actual)"),
    "יעד (כתובת, תחנה או מספר קו)" to listOf("Destination (address, stop, or line number)", "Destination (adresse, arrêt ou numéro de ligne)", "Destino (dirección, parada o número de línea)"),
    "הקלד שם יעד, תחנה או מספר קו" to listOf("Enter a destination, stop, or line number", "Saisissez une destination, un arrêt ou un numéro de ligne", "Escribe un destino, parada o número de línea"),
    "השתמש במיקום הנוכחי כמוצא" to listOf("Use current location as origin", "Utiliser ma position comme départ", "Usar la ubicación actual como origen"),
    "תחנות בקרבת מקום" to listOf("Nearby stops", "Arrêts à proximité", "Paradas cercanas"),
    "עדיין אין מיקום מהמכשיר" to listOf("No device location yet", "Aucune position de l’appareil", "Aún no hay ubicación del dispositivo"),
    "רענון תחנות" to listOf("Refresh stops", "Actualiser les arrêts", "Actualizar paradas"),
    "תחנות שמורות" to listOf("Saved stops", "Arrêts enregistrés", "Paradas guardadas"),
    "מסלולים שמורים" to listOf("Saved routes", "Itinéraires enregistrés", "Rutas guardadas"),
    "עדיין לא שמרת תחנות מועדפות." to listOf("You have no saved stops yet.", "Vous n’avez pas encore enregistré d’arrêts.", "Todavía no has guardado paradas."),
    "עדיין לא שמרת מסלולים מועדפים." to listOf("You have no saved routes yet.", "Vous n’avez pas encore enregistré d’itinéraires.", "Todavía no has guardado rutas."),
    "יציאות לפי לוח הזמנים המקומי" to listOf("Departures from the local timetable", "Départs selon l’horaire local", "Salidas según el horario local"),
    "אין בלוח המקומי יציאות נוספות לתחנה זו." to listOf("No further departures are listed for this stop.", "Aucun autre départ n’est indiqué pour cet arrêt.", "No hay más salidas registradas para esta parada."),
    "לוח זמנים מתוכנן בלבד — לא מידע בזמן אמת." to listOf("Scheduled timetable only — not real-time information.", "Horaire théorique uniquement — pas d’informations en temps réel.", "Horario programado únicamente; no es información en tiempo real."),
    "הקלטה" to listOf("Voice input", "Entrée vocale", "Entrada de voz"),
    "שליחה" to listOf("Send", "Envoyer", "Enviar"),
    "שמור מסלול" to listOf("Save route", "Enregistrer l’itinéraire", "Guardar ruta"),
    "רטט לירידה" to listOf("Vibrate before getting off", "Vibrer avant de descendre", "Vibrar antes de bajar"),
    "תכנון מסלול" to listOf("Route planning", "Planification d’itinéraire", "Planificación de ruta"),
    "סגור" to listOf("Close", "Fermer", "Cerrar"),
    "פרטים" to listOf("Details", "Détails", "Detalles"),
    "הסר מהמועדפים" to listOf("Remove from favorites", "Retirer des favoris", "Quitar de favoritos"),
    "הצגת גובה המבנים באזורים שבהם נתוני הגובה קיימים" to listOf("Show building heights where elevation data is available", "Afficher la hauteur des bâtiments lorsque les données sont disponibles", "Mostrar alturas de edificios donde haya datos disponibles"),
    "תצוגת תלת־ממד משתמשת בנתוני גובה של המבנים, ולכן תופיע רק באזורים שבהם הנתונים קיימים. צילום אווירי/לווייני אינו כלול במפת האופליין הנוכחית." to listOf("3D view uses building-height data and appears only where that data exists. Aerial/satellite imagery is not included in the current offline map.", "La vue 3D utilise les données de hauteur des bâtiments et n’apparaît que là où elles existent. Les images aériennes/satellites ne sont pas incluses dans la carte hors ligne actuelle.", "La vista 3D utiliza datos de altura de edificios y solo aparece donde existen esos datos. La imagen aérea/satelital no está incluida en el mapa sin conexión actual."),
    "מפת ישראל ולוחות זמנים" to listOf("Israel map and timetables", "Carte d’Israël et horaires", "Mapa de Israel y horarios"),
    "הנתונים אינם חלק מקובץ ההתקנה. ניתן לבדוק עדכון ולהוריד אותו למכשיר; לאחר מכן השימוש אופליין." to listOf("The data are not included in the installation package. You can check for updates and download them; afterward, they work offline.", "Les données ne sont pas incluses dans le paquet d’installation. Vous pouvez rechercher une mise à jour et la télécharger ; elles seront ensuite disponibles hors ligne.", "Los datos no están incluidos en el paquete de instalación. Puedes buscar actualizaciones y descargarlas; después estarán disponibles sin conexión."),
    "נתוני ניווט אופליין" to listOf("Offline routing data", "Données de navigation hors ligne", "Datos de navegación sin conexión"),
    "מנוע BRouter משולב באפליקציה עבור רכב ואופניים. קובצי RD5 הם נתוני הכבישים, ופרופילי הניתוב מותקנים בנפרד בעת חישוב המסלול. הקבצים נשמרים בתיקייה הפרטית של Nav&Go לשימוש אופליין." to listOf("BRouter is integrated for car and bicycle routing. RD5 files contain road data, and routing profiles are installed separately when a route is calculated. Files are stored in Nav&Go’s private folder for offline use.", "BRouter est intégré pour les trajets en voiture et à vélo. Les fichiers RD5 contiennent les données routières et les profils sont installés séparément lors du calcul. Les fichiers sont stockés dans le dossier privé de Nav&Go pour une utilisation hors ligne.", "BRouter está integrado para rutas en coche y bicicleta. Los archivos RD5 contienen datos de carreteras y los perfiles se instalan por separado al calcular una ruta. Los archivos se guardan en la carpeta privada de Nav&Go para usarlos sin conexión."),
    "אין בלוח המקומי יציאות נוספות לתחנה זו." to listOf("No further departures are listed for this stop.", "Aucun autre départ n’est indiqué pour cet arrêt.", "No hay más salidas registradas para esta parada."),
    "לא נמצאו תחנות בטווח החיפוש סביב המיקום הנוכחי." to listOf("No stops were found within the search radius of your current location.", "Aucun arrêt n’a été trouvé dans le rayon de recherche autour de votre position.", "No se encontraron paradas dentro del radio de búsqueda de tu ubicación actual."),
    "הפעל שירותי מיקום ואפשר ל־Nav&Go גישה למיקום. Wi-Fi לבדו אינו מבטיח קליטת GPS." to listOf("Enable location services and allow Nav&Go to access your location. Wi-Fi alone does not guarantee a GPS fix.", "Activez les services de localisation et autorisez Nav&Go à accéder à votre position. Le Wi-Fi seul ne garantit pas la réception GPS.", "Activa los servicios de ubicación y permite que Nav&Go acceda a ella. El Wi-Fi por sí solo no garantiza una señal GPS."),
    "מכין את מפת ישראל לשימוש אופליין…" to listOf("Preparing the Israel map for offline use…", "Préparation de la carte d’Israël pour une utilisation hors ligne…", "Preparando el mapa de Israel para usarlo sin conexión…"),
    "בהפעלה הראשונה תתבצע העתקה של קובץ המפה למכשיר" to listOf("The map file will be copied to the device on first launch", "Le fichier de carte sera copié sur l’appareil au premier lancement", "El archivo del mapa se copiará al dispositivo en el primer inicio"),
    "לא נמצאו תוצאות" to listOf("No results found", "Aucun résultat", "No se encontraron resultados"),
    "תוצאות חיפוש" to listOf("Search results", "Résultats de recherche", "Resultados de búsqueda"),
    "השלב הבא" to listOf("Next step", "Étape suivante", "Siguiente paso"),
    "הכל" to listOf("All", "Tout", "Todo"),
    "אוטובוס" to listOf("Bus", "Bus", "Autobús"),
    "רכבת" to listOf("Train", "Train", "Tren"),
    "רכבת קלה" to listOf("Light rail", "Tramway", "Tren ligero"),
    "רכב" to listOf("Car", "Voiture", "Coche"),
    "אופניים" to listOf("Bicycle", "Vélo", "Bicicleta"),
    "ברגל" to listOf("Walking", "À pied", "A pie"),
    "המהיר ביותר" to listOf("Fastest", "Le plus rapide", "Más rápido"),
    "פחות הליכה" to listOf("Less walking", "Moins de marche", "Menos caminata"),
    "פחות החלפות" to listOf("Fewer transfers", "Moins de correspondances", "Menos transbordos"),
    "תחנות" to listOf("Stops", "Arrêts", "Paradas"),
    "קווים" to listOf("Lines", "Lignes", "Líneas"),
    "כתובות" to listOf("Addresses", "Adresses", "Direcciones"),
    "רגיל" to listOf("Standard", "Standard", "Estándar"),
    "מצב בהיר" to listOf("Light mode", "Mode clair", "Modo claro"),
    "מצב כהה" to listOf("Dark mode", "Mode sombre", "Modo oscuro"),
    "לפי הגדרות המכשיר" to listOf("Follow device settings", "Selon les paramètres de l’appareil", "Según los ajustes del dispositivo"),
    "הצמד כרטיס רב-קו לגב המכשיר לסריקה מיידית" to listOf("Hold your Rav-Kav against the back of the device to scan", "Placez votre Rav-Kav contre l’arrière de l’appareil pour le scanner", "Acerca tu Rav-Kav a la parte trasera del dispositivo para escanearlo"),
    "ממתין לסריקה" to listOf("Waiting to scan", "En attente du scan", "Esperando el escaneo"),
    "הנתונים נשמרים באחסון הפרטי של האפליקציה. ההורדה היא חד-פעמית, וניתן לבדוק עדכונים בהגדרות." to listOf("Data are stored in the app’s private storage. The download is one-time; you can check for updates in Settings.", "Les données sont stockées dans l’espace privé de l’application. Le téléchargement est unique ; vous pouvez vérifier les mises à jour dans les paramètres.", "Los datos se guardan en el almacenamiento privado de la aplicación. La descarga se realiza una sola vez; puedes buscar actualizaciones en Ajustes.")
)

fun uiTr(language: String, text: String): String {
    val translated = commonUiTranslations[text] ?: when {
        Regex("^מספר תחנה: (.+)$").matches(text) -> {
            val value = Regex("^מספר תחנה: (.+)$").find(text)!!.groupValues[1]
            listOf("Stop number: $value", "Numéro d’arrêt : $value", "Número de parada: $value")
        }
        Regex("^תחנה (.+)$").matches(text) -> {
            val value = Regex("^תחנה (.+)$").find(text)!!.groupValues[1]
            listOf("Stop $value", "Arrêt $value", "Parada $value")
        }
        Regex("^קו (.+)$").matches(text) -> {
            val value = Regex("^קו (.+)$").find(text)!!.groupValues[1]
            listOf("Line $value", "Ligne $value", "Línea $value")
        }
        Regex("^מוצא: (.+)$").matches(text) -> {
            val value = Regex("^מוצא: (.+)$").find(text)!!.groupValues[1]
            listOf("Origin: $value", "Départ : $value", "Origen: $value")
        }
        Regex("^יעד: (.+)$").matches(text) -> {
            val value = Regex("^יעד: (.+)$").find(text)!!.groupValues[1]
            listOf("Destination: $value", "Destination : $value", "Destino: $value")
        }
        Regex("^(\\d+) תחנות קרובות$").matches(text) -> {
            val value = Regex("^(\\d+) תחנות קרובות$").find(text)!!.groupValues[1]
            listOf("$value nearby stops", "$value arrêts à proximité", "$value paradas cercanas")
        }
        Regex("^(\\d+) דק׳$").matches(text) -> {
            val value = Regex("^(\\d+) דק׳$").find(text)!!.groupValues[1]
            listOf("$value min", "$value min", "$value min")
        }
        else -> null
    } ?: return text
    return when (language) {
        "en" -> translated[0]
        "fr" -> translated[1]
        "es" -> translated[2]
        else -> text
    }
}

@Composable
fun BrandIntroSplash() {
    var reveal by remember { mutableFloatStateOf(0f) }
    val animatedReveal by animateFloatAsState(
        targetValue = reveal,
        animationSpec = tween(durationMillis = 1850),
        label = "brandReveal"
    )
    LaunchedEffect(Unit) { reveal = 1f }
    Box(
        Modifier.fillMaxSize().background(Color(0xFF07182A)),
        contentAlignment = Alignment.Center
    ) {
        Image(
            painter = painterResource(id = R.drawable.navgo_splash_logo),
            contentDescription = "Nav&Go — Navigate Smarter. Go Faster.",
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxWidth(0.94f).aspectRatio(1f)
                .drawWithContent {
                    clipRect(left = 0f, top = 0f, right = size.width, bottom = size.height * animatedReveal) {
                        this@drawWithContent.drawContent()
                    }
                }
                .graphicsLayer {
                    alpha = animatedReveal
                    scaleX = 0.92f + 0.08f * animatedReveal
                    scaleY = 0.92f + 0.08f * animatedReveal
                    translationY = (1f - animatedReveal) * 28f
                    rotationZ = (1f - animatedReveal) * -3f
                }
        )
    }
}

@Composable
fun DatasetSetupScreen(
    currentLang: String,
    downloading: Boolean,
    progress: Float,
    progressLabel: String,
    error: String?,
    onDownload: () -> Unit
) {
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 36.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier.size(88.dp).clip(RoundedCornerShape(26.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.Explore, contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(52.dp))
            }
            Spacer(Modifier.height(22.dp))
            Text("Nav&Go", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.ExtraBold)
            Text("Navigate Smarter. Go Faster.", color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(26.dp))
            Text(uiTr(currentLang, "מתקינים את נתוני ישראל"), style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(10.dp))
            Text(tr(currentLang, "כדי לחסוך מקום בקובץ ההתקנה, מפת ישראל ולוחות הזמנים יורדו עכשיו למכשיר. לאחר ההתקנה אפשר להשתמש בהם ללא חיבור לאינטרנט.", "To keep the installation package small, the Israel map and timetables will now be downloaded to your device. After installation, you can use them without an internet connection.", "Pour réduire la taille de l’installation, la carte d’Israël et les horaires vont être téléchargés sur votre appareil. Après l’installation, vous pourrez les utiliser sans connexion Internet.", "Para reducir el tamaño de la instalación, el mapa de Israel y los horarios se descargarán ahora en tu dispositivo. Después de instalarlos, podrás usarlos sin conexión a Internet."),
                style = MaterialTheme.typography.bodyMedium
            )
            Spacer(Modifier.height(12.dp))
            Text(tr(currentLang, "ההורדה כ־256 MiB; לאחר חילוץ נדרשים כ־615 MiB פנויים. מומלץ להתחבר ל-Wi-Fi. מהירות ההורדה תלויה בחיבור ובשרת, ולכן לא ניתן להבטיח זמן קבוע של 3 דקות.", "The download is about 256 MiB; approximately 615 MiB of free space is required after extraction. Wi-Fi is recommended. Download speed depends on your connection and the server, so a fixed three-minute duration cannot be guaranteed.", "Le téléchargement fait environ 256 Mio ; environ 615 Mio d’espace libre sont nécessaires après extraction. Le Wi-Fi est recommandé. La vitesse dépend de votre connexion et du serveur ; une durée fixe de trois minutes ne peut donc pas être garantie.", "La descarga ocupa unos 256 MiB; se necesitan aproximadamente 615 MiB libres después de extraerla. Se recomienda Wi-Fi. La velocidad depende de la conexión y del servidor, por lo que no se puede garantizar un tiempo fijo de tres minutos."),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(22.dp))
            if (downloading) {
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    CircularProgressIndicator(progress = { progress }, modifier = Modifier.size(30.dp), strokeWidth = 3.dp)
                    Column {
                        Text("${(progress * 100).toInt()}%", fontWeight = FontWeight.Bold)
                        Text(progressLabel, style = MaterialTheme.typography.bodySmall)
                    }
                }
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
            }
            error?.let {
                Spacer(Modifier.height(12.dp))
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.height(18.dp))
            Button(onClick = onDownload, enabled = !downloading, modifier = Modifier.fillMaxWidth()) {
                if (downloading) CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                else Icon(Icons.Default.Download, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(if (downloading) tr(currentLang, "מוריד ומתקין…", "Downloading and installing…", "Téléchargement et installation…", "Descargando e instalando…") else if (error == null) tr(currentLang, "הורד נתונים והתחל", "Download data and start", "Télécharger les données et démarrer", "Descargar datos e iniciar") else tr(currentLang, "נסה שוב", "Try again", "Réessayer", "Intentar de nuevo"))
            }
            Text(uiTr(currentLang, "הנתונים נשמרים באחסון הפרטי של האפליקציה. ההורדה היא חד-פעמית, וניתן לבדוק עדכונים בהגדרות."),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    dbHelper: OfflineTransitHelper,
    navController: LiveNavController,
    userLat: Double,
    userLon: Double,
    gpsAccuracyMeters: Float,
    satellitesVisible: Int,
    satellitesUsed: Int,
    gpsHasFix: Boolean,
    ravKavInfo: RavKavInfo?,
    ravKavMessage: String,
    themeMode: ThemeMode,
    currentLang: String,
    mapSettings: MapDisplaySettings,
    onMapSettingsChange: (MapDisplaySettings) -> Unit,
    onThemeChange: (ThemeMode) -> Unit,
    onLangChange: (String) -> Unit
) {
    var tabIndex by remember { mutableIntStateOf(0) }

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp), modifier = Modifier.fillMaxWidth()) {
                        Image(painter = painterResource(R.drawable.navgo_launcher_logo), contentDescription = "Nav&Go", contentScale = ContentScale.Fit, modifier = Modifier.size(38.dp))
                        Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.Start, verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            Text("Nav&Go", fontWeight = FontWeight.ExtraBold, letterSpacing = 0.2.sp, fontSize = 17.sp, maxLines = 1)
                            Text("Navigate Smarter. Go Faster.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, maxLines = 1)
                            Text(
                                when {
                                    gpsHasFix && satellitesUsed > 0 && gpsAccuracyMeters.isFinite() -> tr(currentLang, "GPS פעיל · דיוק ${gpsAccuracyMeters.toInt()} מ׳ · ${satellitesUsed}/${satellitesVisible} לוויינים", "GPS active · accuracy ${gpsAccuracyMeters.toInt()} m · ${satellitesUsed}/${satellitesVisible} satellites", "GPS actif · précision ${gpsAccuracyMeters.toInt()} m · ${satellitesUsed}/${satellitesVisible} satellites", "GPS activo · precisión ${gpsAccuracyMeters.toInt()} m · ${satellitesUsed}/${satellitesVisible} satélites")
                                    gpsHasFix && gpsAccuracyMeters.isFinite() -> tr(currentLang, "מיקום זמין · דיוק ${gpsAccuracyMeters.toInt()} מ׳", "Location available · accuracy ${gpsAccuracyMeters.toInt()} m", "Position disponible · précision ${gpsAccuracyMeters.toInt()} m", "Ubicación disponible · precisión ${gpsAccuracyMeters.toInt()} m")
                                    satellitesVisible > 0 -> tr(currentLang, "מחפש מיקום · ${satellitesUsed}/${satellitesVisible} לוויינים", "Searching for location · ${satellitesUsed}/${satellitesVisible} satellites", "Recherche de position · ${satellitesUsed}/${satellitesVisible} satellites", "Buscando ubicación · ${satellitesUsed}/${satellitesVisible} satélites")
                                    else -> tr(currentLang, "ממתין לקליטת GPS", "Waiting for GPS", "En attente du GPS", "Esperando GPS")
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (gpsHasFix) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        }
                    }
                },
                navigationIcon = {},
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                NavigationBarItem(
                    selected = tabIndex == 0,
                    onClick = { tabIndex = 0 },
                    icon = { AnimatedNavIcon(tabIndex == 0, Icons.Default.Navigation) },
                    label = { Text(tr(currentLang, "ניווט", "Navigate", "Naviguer", "Navegar")) }
                )
                NavigationBarItem(
                    selected = tabIndex == 1,
                    onClick = { tabIndex = 1 },
                    icon = { AnimatedNavIcon(tabIndex == 1, Icons.Default.DepartureBoard) },
                    label = { Text(tr(currentLang, "תחנות", "Stops", "Arrêts", "Paradas")) }
                )
                NavigationBarItem(
                    selected = tabIndex == 2,
                    onClick = { tabIndex = 2 },
                    icon = { AnimatedNavIcon(tabIndex == 2, Icons.Default.Star) },
                    label = { Text(tr(currentLang, "מועדפים", "Favorites", "Favoris", "Favoritos")) }
                )
                NavigationBarItem(
                    selected = tabIndex == 3,
                    onClick = { tabIndex = 3 },
                    icon = { AnimatedNavIcon(tabIndex == 3, Icons.Default.CreditCard) },
                    label = { Text(tr(currentLang, "רב-קו", "Rav-Kav", "Rav-Kav", "Rav-Kav")) }
                )
                NavigationBarItem(
                    selected = tabIndex == 4,
                    onClick = { tabIndex = 4 },
                    icon = { AnimatedNavIcon(tabIndex == 4, Icons.Default.Settings) },
                    label = { Text(tr(currentLang, "הגדרות", "Settings", "Paramètres", "Ajustes")) }
                )
                NavigationBarItem(
                    selected = tabIndex == 5,
                    onClick = { tabIndex = 5 },
                    icon = { AnimatedNavIcon(tabIndex == 5, Icons.Default.AutoAwesome) },
                    label = { Text("NavGo AI") }
                )
            }
        }

    ) { padding ->
        Box(modifier = Modifier.padding(padding).fillMaxSize()) {
            AnimatedContent(
                targetState = tabIndex,
                transitionSpec = {
                    (fadeIn(tween(180)) + slideInHorizontally(tween(220)) { width ->
                        if (targetState > initialState) width / 14 else -width / 14
                    }).togetherWith(
                        fadeOut(tween(130)) + slideOutHorizontally(tween(190)) { width ->
                            if (targetState > initialState) -width / 14 else width / 14
                        }
                    )
                },
                label = "NavGoTabTransition"
            ) { activeTab ->
                when (activeTab) {
                    0 -> NavigationTab(dbHelper, navController, userLat, userLon, mapSettings, currentLang)
                    1 -> NearbyStopsTab(dbHelper, userLat, userLon, gpsHasFix, gpsAccuracyMeters, currentLang)
                    2 -> FavoritesTab(dbHelper, userLat, userLon, currentLang)
                    3 -> RavKavTab(ravKavInfo, ravKavMessage, currentLang)
                    4 -> SettingsTab(themeMode, currentLang, mapSettings, onMapSettingsChange, onThemeChange, onLangChange)
                    5 -> OfflineAssistantTab(dbHelper, userLat, userLon, currentLang)
                }
            }
        }
    }
}

@Composable
fun SettingsTab(
    themeMode: ThemeMode,
    currentLang: String,
    mapSettings: MapDisplaySettings,
    onMapSettingsChange: (MapDisplaySettings) -> Unit,
    onThemeChange: (ThemeMode) -> Unit,
    onLangChange: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var roadDataDownloading by remember { mutableStateOf(false) }
    var roadDataProgress by remember { mutableFloatStateOf(0f) }
    var roadDataStatus by remember { mutableStateOf("נתוני הכבישים נשמרים באחסון הפרטי של האפליקציה.") }
    var offlineDataDownloading by remember { mutableStateOf(false) }
    var offlineDataProgress by remember { mutableFloatStateOf(0f) }
    var offlineDataStatus by remember { mutableStateOf("מפת ישראל ולוחות הזמנים נשמרים במכשיר לאחר הורדה חד-פעמית.") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        Text(
            text = "הגדרות",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold
        )

        Text(
            tr(currentLang, "מראה האפליקציה", "App appearance", "Apparence de l’application", "Apariencia de la aplicación"),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )

        ThemeMode.values().forEach { mode ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RadioButton(
                    selected = themeMode == mode,
                    onClick = { onThemeChange(mode) }
                )

                Text(
                    when (mode) {
                        ThemeMode.LIGHT -> uiTr(currentLang, "מצב בהיר")
                        ThemeMode.DARK -> uiTr(currentLang, "מצב כהה")
                        ThemeMode.SYSTEM -> uiTr(currentLang, "לפי הגדרות המכשיר")
                    }
                )
            }
        }

        HorizontalDivider()

        Text(
            tr(currentLang, "שפת האפליקציה", "App language", "Langue de l’application", "Idioma de la aplicación"),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )

        val languages = listOf(
            "iw" to "עברית",
            "en" to "English",
            "fr" to "Français",
            "es" to "Español"
        )

        languages.forEach { (code, name) ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RadioButton(
                    selected = currentLang == code,
                    onClick = { onLangChange(code) }
                )

                Text(name)
            }
        }

        HorizontalDivider()

        Text(uiTr(currentLang, "הגדרות מפה"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text(uiTr(currentLang, "מראה המפה"), style = MaterialTheme.typography.bodyMedium)
        listOf("standard" to "רגיל", "dark" to "כהה", "contrast" to "ניגודיות גבוהה").forEach { (key, label) ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = mapSettings.appearance == key,
                    onClick = { onMapSettingsChange(mapSettings.copy(appearance = key)) })
                Text(label)
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween) {
            Text(uiTr(currentLang, "הצגת מבנים"))
            Switch(checked = mapSettings.showBuildings,
                onCheckedChange = { onMapSettingsChange(mapSettings.copy(showBuildings = it)) })
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween) {
            Column(Modifier.weight(1f)) {
                Text(uiTr(currentLang, "מבנים בתלת־ממד"), fontWeight = FontWeight.SemiBold)
                Text(uiTr(currentLang, "הצגת גובה המבנים באזורים שבהם נתוני הגובה קיימים"), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = mapSettings.show3dBuildings,
                onCheckedChange = { onMapSettingsChange(mapSettings.copy(show3dBuildings = it, cameraTilt = if (it) maxOf(mapSettings.cameraTilt, 45f) else 0f)) })
        }
        if (mapSettings.show3dBuildings) {
            Text(uiTr(currentLang, "זווית המצלמה · ${mapSettings.cameraTilt.toInt()}°"), style = MaterialTheme.typography.bodyMedium)
            Slider(value = mapSettings.cameraTilt, onValueChange = {
                onMapSettingsChange(mapSettings.copy(cameraTilt = it))
            }, valueRange = 20f..60f)
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween) {
            Text(uiTr(currentLang, "הצגת כבישים"))
            Switch(checked = mapSettings.showRoads,
                onCheckedChange = { onMapSettingsChange(mapSettings.copy(showRoads = it)) })
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween) {
            Text(uiTr(currentLang, "הצגת גבולות"))
            Switch(checked = mapSettings.showBoundaries,
                onCheckedChange = { onMapSettingsChange(mapSettings.copy(showBoundaries = it)) })
        }
        Text(uiTr(currentLang, "רמת התקרבות בפתיחת המפה · ${mapSettings.initialZoom.toInt()}"),
            style = MaterialTheme.typography.bodyMedium)
        Slider(value = mapSettings.initialZoom, onValueChange = {
            onMapSettingsChange(mapSettings.copy(initialZoom = it))
        }, valueRange = 8f..17f, steps = 8)
        Text(uiTr(currentLang, "תצוגת תלת־ממד משתמשת בנתוני גובה של המבנים, ולכן תופיע רק באזורים שבהם הנתונים קיימים. צילום אווירי/לווייני אינו כלול במפת האופליין הנוכחית."),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        HorizontalDivider()

        Text(uiTr(currentLang, "מפת ישראל ולוחות זמנים"), style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold)
        Text(uiTr(currentLang, "הנתונים אינם חלק מקובץ ההתקנה. ניתן לבדוק עדכון ולהוריד אותו למכשיר; לאחר מכן השימוש אופליין."),
            style = MaterialTheme.typography.bodySmall)
        Button(enabled = !offlineDataDownloading, onClick = {
            scope.launch {
                offlineDataDownloading = true
                offlineDataProgress = 0f
                offlineDataStatus = "בודק גרסת נתונים ב-GitHub…"
                try {
                    val result = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        OfflineDataInstaller(context).download { p ->
                            android.os.Handler(android.os.Looper.getMainLooper()).post {
                                offlineDataProgress = p.fraction
                                offlineDataStatus = "${p.assetName} · ${p.percent}%"
                            }
                        }
                    }
                    offlineDataProgress = 1f
                    offlineDataStatus = "הנתונים עודכנו בהצלחה (${result.releaseTag}). הפעל מחדש את האפליקציה כדי לטעון מסד נתונים חדש."
                } catch (error: Exception) {
                    offlineDataStatus = error.localizedMessage ?: "בדיקת העדכון נכשלה."
                } finally {
                    offlineDataDownloading = false
                }
            }
        }) {
            Icon(Icons.Default.CloudDownload, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(if (offlineDataDownloading) "מוריד נתונים…" else "בדוק / הורד עדכוני מפה ולוחות זמנים")
        }
        if (offlineDataDownloading) LinearProgressIndicator(
            progress = { offlineDataProgress }, modifier = Modifier.fillMaxWidth())
        Text(offlineDataStatus, style = MaterialTheme.typography.bodySmall)

        HorizontalDivider()

        Text(uiTr(currentLang, "נתוני ניווט אופליין"),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )
        Text(uiTr(currentLang, "מנוע BRouter משולב באפליקציה עבור רכב ואופניים. קובצי RD5 הם נתוני הכבישים, ופרופילי הניתוב מותקנים בנפרד בעת חישוב המסלול. הקבצים נשמרים בתיקייה הפרטית של Nav&Go לשימוש אופליין."),
            style = MaterialTheme.typography.bodySmall
        )
        Button(
            enabled = !roadDataDownloading,
            onClick = {
                scope.launch {
                    roadDataDownloading = true
                    roadDataProgress = 0f
                    roadDataStatus = "מתחבר ל-GitHub ובודק את קובצי הנתונים…"
                    try {
                        val result = RoadDataInstaller(context).download { completed, total, file ->
                            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                                roadDataProgress = if (total > 0L) completed.toFloat() / total else 0f
                                roadDataStatus = "מוריד $file · ${if (total > 0L) (roadDataProgress * 100).toInt() else 0}%"
                            }
                        }
                        roadDataProgress = 1f
                        roadDataStatus = "הנתונים מוכנים: ${result.downloadedFiles.size} קובצי RD5 נשמרו."
                    } catch (error: Exception) {
                        roadDataStatus = error.localizedMessage ?: "הורדת נתוני הכבישים נכשלה."
                    } finally {
                        roadDataDownloading = false
                    }
                }
            }
        ) {
            Icon(Icons.Default.Download, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(if (roadDataDownloading) "מוריד נתונים…" else "הורדת נתוני RD5 ל-BRouter")
        }
        if (roadDataDownloading) {
            LinearProgressIndicator(progress = { roadDataProgress }, modifier = Modifier.fillMaxWidth())
        }
        Text(roadDataStatus, style = MaterialTheme.typography.bodySmall)

        HorizontalDivider()
        Text(uiTr(currentLang, "אודות"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Nav&Go", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold)
                Text("Navigate Smarter. Go Faster.", color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold)
                Text("Built and developed by Yoni B KMV", fontWeight = FontWeight.Medium)
                Text(tr(currentLang, "© 2026 Yoni B KMV. כל הזכויות שמורות על רכיבי Nav&Go המקוריים.", "© 2026 Yoni B KMV. All rights reserved for original Nav&Go components.", "© 2026 Yoni B KMV. Tous droits réservés sur les composants originaux de Nav&Go.", "© 2026 Yoni B KMV. Todos los derechos reservados sobre los componentes originales de Nav&Go."))
                Text(tr(currentLang, "אין להעתיק או להפיץ רכיבים מקוריים של Nav&Go ללא אישור מראש ובכתב. רכיבי צד שלישי כפופים לרישיונות שלהם.", "Do not copy or distribute original Nav&Go components without prior written permission. Third-party components remain subject to their own licenses.", "Ne copiez ni ne distribuez les composants originaux de Nav&Go sans autorisation écrite préalable. Les composants tiers restent soumis à leurs propres licences.", "No copies ni distribuyas componentes originales de Nav&Go sin autorización previa por escrito. Los componentes de terceros siguen sujetos a sus propias licencias."),
                    style = MaterialTheme.typography.bodySmall)
                Text(tr(currentLang, "המפה ונתוני התחבורה עשויים להיות כפופים לרישיונות ולתנאי שימוש נפרדים של ספקי הנתונים.", "Map and transit data may be subject to separate licenses and terms of use from their providers.", "La carte et les données de transport peuvent être soumises aux licences et conditions d’utilisation distinctes de leurs fournisseurs.", "El mapa y los datos de transporte pueden estar sujetos a licencias y condiciones de uso independientes de sus proveedores."),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    tr(currentLang, "מחקר פרוטוקול רב־קו נעזר בפרויקט FareBot הנפרד. FareBot: זכויות יוצרים © Eric Butler ותורמי הפרויקט; רישיון GPL-3.0-or-later. לא מדובר ברכיב מקורי של Nav&Go.", "Rav-Kav protocol research references the separate FareBot project. FareBot: Copyright © Eric Butler and contributors; GPL-3.0-or-later. It is not an original Nav&Go component.", "La recherche sur le protocole Rav-Kav fait référence au projet FareBot indépendant. FareBot : Copyright © Eric Butler et contributeurs ; GPL-3.0-or-later. Ce n’est pas un composant original de Nav&Go.", "La investigación del protocolo Rav-Kav hace referencia al proyecto independiente FareBot. FareBot: Copyright © Eric Butler y colaboradores; GPL-3.0-or-later. No es un componente original de Nav&Go."),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text("https://github.com/codebutler/farebot", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

private data class AssistantChatMessage(val text: String, val fromUser: Boolean)

@Composable
fun OfflineAssistantTab(
    dbHelper: OfflineTransitHelper,
    userLat: Double,
    userLon: Double,
    currentLang: String
) {
    val context = LocalContext.current
    var input by remember { mutableStateOf("") }
    var listening by remember { mutableStateOf(false) }
    var pendingSpeechStart by remember { mutableStateOf(false) }
    val messages = remember(currentLang) {
        mutableStateListOf(
            AssistantChatMessage(
                tr(currentLang, "שלום! אני העוזר המקומי של Nav&Go. כרגע אני מחפש במידע ששמור במכשיר, ללא חיבור לאינטרנט.", "Hello! I’m Nav&Go’s on-device assistant. I search information stored on this device, without an internet connection.", "Bonjour ! Je suis l’assistant local de Nav&Go. Je recherche les informations stockées sur cet appareil, sans connexion Internet.", "¡Hola! Soy el asistente local de Nav&Go. Busco información almacenada en este dispositivo, sin conexión a Internet."),
                false
            )
        )
    }
    val onDeviceSpeechAvailable = remember {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
    }
    val speechRecognizer = remember {
        if (onDeviceSpeechAvailable) SpeechRecognizer.createOnDeviceSpeechRecognizer(context) else null
    }
    DisposableEffect(speechRecognizer) {
        speechRecognizer?.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { listening = true }
            override fun onBeginningOfSpeech() { listening = true }
            override fun onRmsChanged(rmsdB: Float) { }
            override fun onBufferReceived(buffer: ByteArray?) { }
            override fun onEndOfSpeech() { listening = false }
            override fun onError(error: Int) {
                listening = false
                messages.add(AssistantChatMessage(tr(currentLang, "לא הצלחתי לזהות את הדיבור. אפשר לנסות שוב או להקליד.", "I couldn’t recognize the speech. Try again or type instead.", "Je n’ai pas reconnu la voix. Réessayez ou saisissez votre message.", "No pude reconocer la voz. Inténtalo de nuevo o escribe el mensaje."), false))
            }
            override fun onResults(results: Bundle?) {
                listening = false
                val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                if (!spoken.isNullOrBlank()) input = spoken
            }
            override fun onPartialResults(partialResults: Bundle?) {
                val spoken = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                if (!spoken.isNullOrBlank()) input = spoken
            }
            override fun onEvent(eventType: Int, params: Bundle?) { }
        })
        onDispose { speechRecognizer?.destroy() }
    }
    val speechPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) pendingSpeechStart = true
        else messages.add(AssistantChatMessage(tr(currentLang, "כדי להשתמש בהקלטה צריך לאשר הרשאת מיקרופון.", "Microphone permission is required to use voice input.", "L’autorisation du microphone est nécessaire pour utiliser la saisie vocale.", "Se necesita permiso del micrófono para usar la entrada de voz."), false))
    }
    LaunchedEffect(pendingSpeechStart) {
        if (pendingSpeechStart) {
            pendingSpeechStart = false
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, when (currentLang) { "en" -> "en-US"; "fr" -> "fr-FR"; "es" -> "es-ES"; else -> "he-IL" })
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            }
            try {
                val recognizer = speechRecognizer
                if (recognizer == null) {
                    messages.add(AssistantChatMessage(tr(currentLang, "מנוע זיהוי קולי לא זמין במכשיר. אפשר להקליד במקום.", "Speech recognition is unavailable on this device. You can type instead.", "La reconnaissance vocale n’est pas disponible sur cet appareil. Vous pouvez écrire.", "El reconocimiento de voz no está disponible en este dispositivo. Puedes escribir."), false))
                } else {
                    recognizer.startListening(intent)
                    listening = true
                }
            } catch (_: Exception) {
                listening = false
                messages.add(AssistantChatMessage(tr(currentLang, "מנוע הזיהוי המקומי לא הצליח להתחיל. אפשר להקליד במקום.", "On-device speech recognition could not start. You can type instead.", "La reconnaissance vocale locale n’a pas pu démarrer. Vous pouvez écrire.", "No se pudo iniciar el reconocimiento de voz local. Puedes escribir."), false))
            }
        }
    }

    fun answerLocally(question: String) {
        val q = question.trim()
        if (q.isBlank()) return
        messages.add(AssistantChatMessage(q, true))
        val normalized = q.lowercase()
        val foodTerms = when (currentLang) { "en" -> listOf("restaurant", "food", "eat", "dairy", "meat"); "fr" -> listOf("restaurant", "manger", "nourriture", "laitier", "viande"); "es" -> listOf("restaurante", "comida", "comer", "lácteo", "carne"); else -> listOf("חלבי", "בשרי", "מסעדה", "לאכול", "אוכל") }
        val homeTerms = when (currentLang) { "en" -> listOf("home", "go home", "to my house"); "fr" -> listOf("maison", "rentrer", "chez moi"); "es" -> listOf("casa", "ir a casa", "volver a casa"); else -> listOf("הביתה", "הבית", "דרך הביתה") }
        val stopTerms = when (currentLang) { "en" -> listOf("stop", "bus", "station", "line"); "fr" -> listOf("arrêt", "bus", "station", "ligne"); "es" -> listOf("parada", "autobús", "estación", "línea"); else -> listOf("תחנה", "אוטובוס", "תחנת", "קו") }
        val answer = when {
            foodTerms.any { normalized.contains(it) } ->
                tr(currentLang, "כדי להמליץ על מקום אוכל בצורה אמינה, צריך מאגר מסעדות מקומי עם סיווג חלבי/בשרי. המאגר הזה עדיין לא הותקן, ולכן לא אנחש או אמציא מקומות.", "Reliable food recommendations require an installed local restaurant database. It is not installed yet, so I won’t invent places.", "Des recommandations fiables nécessitent une base locale de restaurants. Elle n’est pas encore installée ; je ne vais donc pas inventer de lieux.", "Para recomendar restaurantes de forma fiable se necesita una base local de restaurantes. Aún no está instalada, así que no inventaré lugares.")
            homeTerms.any { normalized.contains(it) } ->
                tr(currentLang, "כדי למצוא את הדרך הביתה, צריך לשמור תחילה כתובת בית במועדפים. לאחר מכן אוכל לחבר את הבקשה למנוע המסלולים המקומי.", "To find a route home, first save your home address in Favorites. Then I can connect the request to the local routing engine.", "Pour trouver un itinéraire vers votre domicile, enregistrez d’abord votre adresse dans les favoris. Je pourrai ensuite utiliser le moteur d’itinéraire local.", "Para encontrar la ruta a casa, primero guarda la dirección de tu casa en Favoritos. Después podré conectar la solicitud al motor de rutas local.")
            stopTerms.any { normalized.contains(it) } -> {
                val stopRegex = when (currentLang) { "en" -> "(?i)stop|bus|station|line|nearby|near|where|find me"; "fr" -> "(?i)arrêt|bus|station|ligne|proche|près|où|trouve"; "es" -> "(?i)parada|autobús|estación|línea|cerca|dónde|encuentra"; else -> "(?i)תחנה|תחנת|אוטובוס|קו|קרובה|קרוב|באזור|ליד|איפה|תמצא לי" }
                val keywords = q.replace(Regex(stopRegex), " ").trim()
                val matches = if (keywords.length >= 2) dbHelper.searchOfflinePlaces(keywords).take(5) else emptyList()
                if (matches.isNotEmpty()) tr(currentLang, "מצאתי במאגר המקומי:\n", "Found in the local database:\n", "Trouvé dans la base locale :\n", "Encontrado en la base local:\n") + matches.joinToString("\n") { "• ${it.name} — ${it.city}" }
                else {
                    val nearby = dbHelper.getNearbyStops(userLat, userLon, 5)
                    if (nearby.isEmpty()) tr(currentLang, "לא נמצאו תחנות במאגר המקומי סביב המיקום הנוכחי.", "No stops were found in the local database near your current location.", "Aucun arrêt n’a été trouvé dans la base locale près de votre position.", "No se encontraron paradas en la base local cerca de tu ubicación.")
                    else tr(currentLang, "התחנות הקרובות לפי הנתונים המקומיים:\n", "Nearby stops from local data:\n", "Arrêts à proximité selon les données locales :\n", "Paradas cercanas según los datos locales:\n") + nearby.joinToString("\n") { "• ${it.name} (${it.code})" }
                }
            }
            else -> tr(currentLang, "אני עדיין בגרסת עוזר מקומי בסיסית. כרגע אני יודע לחפש תחנות במאגר הלא־מקוון; חיפוש מסעדות, כתובת בית ותכנון מסלול בשפה טבעית יתווספו לאחר חיבור מאגרי המידע ומנוע הניתוב.", "I’m still a basic on-device assistant. I can search offline stops; restaurant search, saved-home routing, and natural-language trip planning require additional data and routing integration.", "Je suis encore un assistant local basique. Je peux rechercher des arrêts hors ligne ; la recherche de restaurants, l’adresse du domicile et la planification en langage naturel nécessitent d’autres données et intégrations.", "Todavía soy un asistente local básico. Puedo buscar paradas sin conexión; la búsqueda de restaurantes, la dirección de casa y la planificación en lenguaje natural requieren más datos e integración.")
        }
        messages.add(AssistantChatMessage(answer, false))
        input = ""
    }

    val micTransition = rememberInfiniteTransition(label = "micPulse")
    val micScale by micTransition.animateFloat(
        initialValue = 1f, targetValue = 1.16f,
        animationSpec = infiniteRepeatable(tween(650), RepeatMode.Reverse), label = "micScale"
    )
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFF102B45))) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(46.dp).clip(CircleShape).background(Color(0xFF1C4962)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = Color(0xFF75E5DE), modifier = Modifier.size(26.dp))
                }
            Column(Modifier.weight(1f)) {
                Text("NavGo AI", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = Color.White)
                Text(tr(currentLang, "עוזר מקומי · ללא אינטרנט", "On-device assistant · Offline", "Assistant local · Hors ligne", "Asistente local · Sin conexión"), style = MaterialTheme.typography.labelMedium, color = Color(0xFF75E5DE))
                Text(tr(currentLang, "מופעל על ידי נתוני Nav&Go", "Powered by Nav&Go data", "Propulsé par les données Nav&Go", "Con tecnología de datos Nav&Go"), style = MaterialTheme.typography.labelSmall, color = Color(0xFFB7C9D8))
            }
            }
            AssistChip(onClick = { messages.add(AssistantChatMessage(tr(currentLang, "המידע נשאר במכשיר. התשובות מבוססות כרגע על מאגרי Nav&Go וכללים מקומיים.", "Your information stays on this device. Answers currently use Nav&Go data and local rules.", "Vos informations restent sur cet appareil. Les réponses utilisent les données Nav&Go et des règles locales.", "Tu información permanece en este dispositivo. Las respuestas utilizan datos de Nav&Go y reglas locales."), false)) }, label = { Text(tr(currentLang, "אודות", "About", "À propos", "Acerca de")) }, leadingIcon = { Icon(Icons.Default.Info, null) })
        }
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
            Text(
                tr(currentLang, "העוזר עדיין בשלבי בנייה: הוא יכול לחפש תחנות במאגר המקומי, אך אינו מריץ עדיין מודל שפה מלא ואינו מחזיק מאגר מסעדות.", "AI features are still being developed: it can search local stops, but does not yet run a full language model or include a restaurant database.", "Les fonctions IA sont en développement : l’assistant peut rechercher des arrêts locaux, mais n’exécute pas encore de modèle linguistique complet et ne possède pas de base de restaurants.", "Las funciones de IA aún están en desarrollo: puede buscar paradas locales, pero todavía no ejecuta un modelo de lenguaje completo ni incluye una base de restaurantes."),
                Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall
            )
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(messages) { message ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = if (message.fromUser) Arrangement.Start else Arrangement.End) {
                    Surface(
                        color = if (message.fromUser) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.secondaryContainer,
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.widthIn(max = 320.dp)
                    ) {
                        Text(message.text, Modifier.padding(horizontal = 14.dp, vertical = 11.dp), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
        if (listening) {
            Text(tr(currentLang, "מקשיב… דבר עכשיו", "Listening… speak now", "Écoute… parlez maintenant", "Escuchando… habla ahora"), color = MaterialTheme.colorScheme.primary, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text(tr(currentLang, "שאל אותי משהו…", "Ask me something…", "Posez-moi une question…", "Pregúntame algo…")) },
                maxLines = 3
            )
            IconButton(
                onClick = {
                    if (!onDeviceSpeechAvailable || speechRecognizer == null) {
                        messages.add(AssistantChatMessage(tr(currentLang, "במכשיר לא זוהה כרגע מנוע דיבור לא מקוון בעברית. אפשר להקליד, או להתקין חבילת זיהוי קולי לא מקוונת תואמת.", "No offline speech engine is currently available on this device. You can type instead or install a compatible offline speech pack.", "Aucun moteur vocal hors ligne n’est actuellement disponible sur cet appareil. Vous pouvez écrire ou installer un pack vocal compatible.", "Este dispositivo no tiene un motor de voz sin conexión disponible. Puedes escribir o instalar un paquete de voz compatible."), false))
                    } else {
                        speechPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    }
                },
                enabled = !listening
            ) {
                Icon(Icons.Default.Mic, contentDescription = uiTr(currentLang, "הקלטה"), tint = if (onDeviceSpeechAvailable) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.graphicsLayer { scaleX = if (listening) micScale else 1f; scaleY = if (listening) micScale else 1f })
            }
            FilledIconButton(onClick = { answerLocally(input) }, enabled = input.isNotBlank()) {
                Icon(Icons.Default.Send, contentDescription = uiTr(currentLang, "שליחה"))
            }
        }
    }
}

@Composable
fun AnimatedNavIcon(selected: Boolean, icon: ImageVector) {
    val scale by animateFloatAsState(
        targetValue = if (selected) 1.13f else 1f,
        animationSpec = tween(durationMillis = 220),
        label = "NavBarIconScale"
    )
    Icon(
        imageVector = icon,
        contentDescription = null,
        modifier = Modifier.graphicsLayer { scaleX = scale; scaleY = scale }
    )
}

@Composable
fun RavKavTab(
    ravKavInfo: RavKavInfo?,
    ravKavMessage: String,
    currentLang: String
) {
    val context = LocalContext.current
    var kolKavStation by remember { mutableStateOf("") }
    var kolKavLine by remember { mutableStateOf("") }
    val stationDigits = kolKavStation.filter(Char::isDigit).take(6)
    val lineDigits = kolKavLine.filter(Char::isDigit).take(4)
    val waitingForCard = ravKavInfo?.applicationSelected != true
    val isScanning = ravKavMessage.contains("מתחבר") || ravKavMessage.contains("Connecting") || ravKavMessage.contains("Connexion") || ravKavMessage.contains("Conectando")
    val scanPulse = rememberInfiniteTransition(label = "RavKavNfcPulse")
        .animateFloat(
            initialValue = 0.88f,
            targetValue = 1.12f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1050),
                repeatMode = RepeatMode.Reverse
            ),
            label = "RavKavPulseScale"
        )

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(
                Modifier.size(48.dp).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.CreditCard, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(27.dp))
            }
            Column {
                Text(tr(currentLang, "ארנק הרב־קו", "Rav-Kav wallet", "Portefeuille Rav-Kav", "Cartera Rav-Kav"), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(tr(currentLang, "סריקת כרטיס ופרטי נסיעה", "Card scan and travel details", "Lecture de carte et détails des trajets", "Lectura de tarjeta y detalles de viaje"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth().animateContentSize(animationSpec = tween(280)),
            shape = RoundedCornerShape(26.dp),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF102B45))
        ) {
            Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("RAV-KAV", color = Color.White, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                    Icon(Icons.Default.Contactless, contentDescription = null, tint = Color(0xFF61D8D2), modifier = Modifier.size(28.dp))
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Box(
                        modifier = Modifier.size(68.dp).clip(RoundedCornerShape(20.dp))
                            .background(Color(0xFF1B405A))
                            .border(1.dp, Color(0xFF47718A), RoundedCornerShape(20.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Default.CreditCard,
                            contentDescription = null,
                            tint = Color(0xFFB7E8F0),
                            modifier = Modifier.size(46.dp).graphicsLayer {
                                val scale = if (waitingForCard) scanPulse.value else 1f
                                scaleX = scale
                                scaleY = scale
                            }
                        )
                    }
                    Column(Modifier.weight(1f)) {
                        AnimatedContent(
                            targetState = ravKavInfo?.applicationSelected == true,
                            transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) },
                            label = "RavKavCardState"
                        ) { selected ->
                            Text(
                                if (selected) tr(currentLang, "כרטיס Calypso זוהה", "Calypso card detected", "Carte Calypso détectée", "Tarjeta Calypso detectada") else tr(currentLang, "הכרטיס שלך", "Your card", "Votre carte", "Tu tarjeta"),
                                color = Color.White,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Text(
                            if (ravKavInfo?.applicationSelected == true) tr(currentLang, "יישום רב־קו נבחר בהצלחה", "Rav-Kav application selected", "Application Rav-Kav sélectionnée", "Aplicación Rav-Kav seleccionada") else tr(currentLang, "הצמד כרטיס לגב המכשיר", "Hold the card against the back of the phone", "Placez la carte contre l’arrière du téléphone", "Acerca la tarjeta a la parte trasera del teléfono"),
                            color = Color(0xFFB7C9D8),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
                HorizontalDivider(color = Color(0xFF34516A))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
                    Column {
                        Text(tr(currentLang, "יתרה זמינה", "Available balance", "Solde disponible", "Saldo disponible"), color = Color(0xFFB7C9D8), style = MaterialTheme.typography.labelMedium)
                        Text(
                            ravKavInfo?.balanceShekels?.let { "₪${"%.2f".format(it)}" } ?: tr(currentLang, "טרם פוענחה", "Not decoded yet", "Pas encore décodé", "Aún no descodificado"),
                            color = Color.White,
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Text(
                        if (ravKavInfo != null) ravKavInfo.profileName else tr(currentLang, "ממתין לסריקה", "Waiting to scan", "En attente de lecture", "Esperando la lectura"),
                        color = Color(0xFF61D8D2),
                        style = MaterialTheme.typography.labelMedium
                    )
                }
                AnimatedVisibility(
                    visible = ravKavInfo?.applicationSelected == true,
                    enter = fadeIn(tween(220)) + expandVertically(tween(220)),
                    exit = fadeOut(tween(140)) + shrinkVertically(tween(180))
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        HorizontalDivider(color = Color(0xFF34516A))
                        Text(tr(currentLang, "פרטי תקשורת", "Communication details", "Détails de communication", "Detalles de comunicación"), color = Color(0xFFB7C9D8), style = MaterialTheme.typography.labelMedium)
                        Text(tr(currentLang, "פרוטוקול: ${ravKavInfo?.protocolName ?: "—"}", "Protocol: ${ravKavInfo?.protocolName ?: "—"}", "Protocole : ${ravKavInfo?.protocolName ?: "—"}", "Protocolo: ${ravKavInfo?.protocolName ?: "—"}"), color = Color.White, style = MaterialTheme.typography.bodySmall)
                        Text(tr(currentLang, "תשובת בחירת יישום: ${ravKavInfo?.statusWord ?: "—"}", "Application selection response: ${ravKavInfo?.statusWord ?: "—"}", "Réponse de sélection de l’application : ${ravKavInfo?.statusWord ?: "—"}", "Respuesta de selección de aplicación: ${ravKavInfo?.statusWord ?: "—"}"), color = Color.White, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }

        Card(Modifier.fillMaxWidth().animateContentSize(tween(220))) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Nfc, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text(tr(currentLang, "סריקה באמצעות NFC", "Scan using NFC", "Lecture par NFC", "Escanear mediante NFC"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.weight(1f))
                    when {
                        isScanning -> CircularProgressIndicator(modifier = Modifier.size(17.dp), strokeWidth = 2.dp)
                        !waitingForCard -> Icon(Icons.Default.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        else -> Icon(
                            Icons.Default.Nfc,
                            contentDescription = tr(currentLang, "ממתין לכרטיס", "Waiting for card", "En attente de la carte", "Esperando la tarjeta"),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.graphicsLayer { scaleX = scanPulse.value; scaleY = scanPulse.value }
                        )
                    }
                }
                AnimatedContent(
                    targetState = ravKavMessage.ifBlank { tr(currentLang, "הצמד את הרב־קו לחלקו האחורי של המכשיר והמתן לזיהוי.", "Hold your Rav-Kav against the back of the phone and wait for detection.", "Placez votre Rav-Kav contre l’arrière du téléphone et attendez sa détection.", "Acerca tu Rav-Kav a la parte trasera del teléfono y espera a que se detecte.") },
                    transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) },
                    label = "RavKavScanMessage"
                ) { message -> Text(message, style = MaterialTheme.typography.bodyMedium) }
                Text(
                    if (ravKavInfo?.applicationSelected == true)
                        tr(currentLang, "התקשורת עם הכרטיס הצליחה ויישום Calypso נבחר (9000). זה עדיין אינו פענוח של יתרה, חוזים או היסטוריית נסיעות; הנתונים לא יוצגו עד לקריאה ופענוח מאומתים של קבצי הכרטיס.", "Card communication succeeded and the Calypso application was selected (9000). This does not yet decode balance, contracts, or trip history; those details will remain hidden until the card files are read and decoded reliably.", "La communication avec la carte a réussi et l’application Calypso a été sélectionnée (9000). Cela ne décode pas encore le solde, les contrats ou l’historique ; ces données resteront masquées jusqu’à une lecture et un décodage vérifiés.", "La comunicación con la tarjeta se realizó correctamente y se seleccionó la aplicación Calypso (9000). Esto aún no descodifica el saldo, los contratos ni el historial; esos datos no se mostrarán hasta verificar su lectura y descodificación.")
                    else
                        tr(currentLang, "הסריקה מנסה לבחור את יישום הרב־קו באמצעות ISO-DEP. קריאת יתרה, חוזים והיסטוריה מחייבת את מימוש רצף Calypso ופענוח EN 1545; אין להציג ערכים משוערים כנתוני כרטיס.", "The scan attempts to select the Rav-Kav application over ISO-DEP. Reading balance, contracts, and history requires the Calypso sequence and EN 1545 decoding; estimated values must never be shown as card data.", "La lecture tente de sélectionner l’application Rav-Kav via ISO-DEP. Le solde, les contrats et l’historique nécessitent la séquence Calypso et le décodage EN 1545 ; aucune valeur estimée ne doit être présentée comme une donnée de carte.", "El escaneo intenta seleccionar la aplicación Rav-Kav mediante ISO-DEP. Leer saldo, contratos e historial requiere la secuencia Calypso y la descodificación EN 1545; nunca se deben mostrar valores estimados como datos de la tarjeta."),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Phone, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text(tr(currentLang, "מידע על זמני הגעה דרך קל־קו", "Arrival information by Kal-Kav", "Informations d’arrivée via Kal-Kav", "Información de llegadas por Kal-Kav"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
                Text(
                    tr(currentLang, "אפשר להתקשר לקל־קו גם ללא חיבור לאינטרנט. בלחיצה ייפתח מסך החיוג למספר 1700-70-70-50; יש להמשיך לפי ההנחיות הקוליות ולהזין את מספר התחנה והקו כאשר המערכת מבקשת. Nav&Go אינה מאזינה לשיחת הטלפון ואינה מפענחת ממנה זמני הגעה אוטומטית.", "Kal-Kav can be called without an internet connection. Tap to open the dialer for 1700-70-70-50, then follow the voice prompts and enter the stop and line numbers when requested. Nav&Go does not listen to or automatically decode the phone call.", "Kal-Kav peut être appelé sans connexion Internet. Touchez pour ouvrir le composeur au 1700-70-70-50, puis suivez les instructions vocales et saisissez l’arrêt et la ligne lorsqu’ils sont demandés. Nav&Go n’écoute pas l’appel et ne décode pas automatiquement les arrivées.", "Se puede llamar a Kal-Kav sin Internet. Pulsa para abrir el marcador al 1700-70-70-50 y sigue las indicaciones de voz; introduce la parada y la línea cuando se soliciten. Nav&Go no escucha ni descodifica automáticamente la llamada."),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = kolKavStation,
                    onValueChange = { kolKavStation = it.filter(Char::isDigit).take(6) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(tr(currentLang, "מספר תחנה", "Stop number", "Numéro d’arrêt", "Número de parada")) },
                    singleLine = true,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number)
                )
                OutlinedTextField(
                    value = kolKavLine,
                    onValueChange = { kolKavLine = it.filter(Char::isDigit).take(4) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(tr(currentLang, "מספר קו", "Line number", "Numéro de ligne", "Número de línea")) },
                    singleLine = true,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number)
                )
                Button(
                    enabled = stationDigits.isNotEmpty() && lineDigits.isNotEmpty(),
                    onClick = {
                        // Commas insert dialer pauses; the user reviews and starts the call.
                        val dialUri = KalKavDialSequence.buildTelUri(stationDigits, lineDigits)
                        if (dialUri != null) context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse(dialUri)))
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Phone, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(tr(currentLang, "הכן חיוג לקל־קו עם פרטי התחנה", "Prepare Kal-Kav call with stop details", "Préparer l’appel avec les détails de l’arrêt", "Preparar llamada con los datos de la parada"))
                }
                Text(
                    tr(currentLang, "החיוג ייפתח לבדיקה לפני ביצוע השיחה. הפסיקים מוסיפים השהיות; אם המרכזייה לא מקבלת את כל הספרות אוטומטית, הזן אותן ידנית לפי ההנחיות הקוליות.", "The dialer opens for review before the call. Commas add pauses; if the phone system does not accept all digits automatically, enter them manually following the voice prompts.", "Le composeur s’ouvre pour vérification avant l’appel. Les virgules ajoutent des pauses ; si le système n’accepte pas tous les chiffres, saisissez-les selon les instructions vocales.", "El marcador se abre para revisar antes de llamar. Las comas añaden pausas; si el sistema no acepta todos los dígitos, introdúcelos siguiendo las instrucciones de voz."),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Default.Info, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
                Text(
                    tr(currentLang, "הערה: בחירת יישום הכרטיס היא שלב ראשון בלבד. כדי להשלים קריאה מלאה נדרש לחבר מימוש Calypso ייעודי ולבדוק אותו מול כרטיס רב־קו אמיתי.", "Note: selecting the card application is only the first step. Full reading requires a dedicated Calypso implementation and testing with a physical Rav-Kav card.", "Remarque : la sélection de l’application n’est que la première étape. Une lecture complète nécessite une implémentation Calypso dédiée et des tests avec une vraie carte Rav-Kav.", "Nota: seleccionar la aplicación es solo el primer paso. La lectura completa requiere una implementación Calypso específica y pruebas con una tarjeta Rav-Kav física."),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
            }
        }
    }
}

@Composable
fun FavoritesTab(
    dbHelper: OfflineTransitHelper,
    userLat: Double,
    userLon: Double,
    currentLang: String
) {
    var favoriteStops by remember {
        mutableStateOf(dbHelper.getFavoriteStops())
    }

    val favoriteRoutes = remember {
        dbHelper.getFavoriteRoutes()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
    ) {
        Text(
            text = "המועדפים שלי",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold
        )

        Spacer(Modifier.height(16.dp))

        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Text(uiTr(currentLang, "תחנות שמורות"),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }

            if (favoriteStops.isEmpty()) {
                item {
                    Text(uiTr(currentLang, "עדיין לא שמרת תחנות מועדפות."))
                }
            } else {
                items(favoriteStops) { stop ->
                    Card(
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    stop.name,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(uiTr(currentLang, "מספר תחנה: ${stop.code}"),
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }

                            IconButton(
                                onClick = {
                                    dbHelper.toggleFavoriteStop(
                                        stop.id,
                                        false
                                    )
                                    favoriteStops = dbHelper.getFavoriteStops()
                                }
                            ) {
                                Icon(
                                    Icons.Default.Star,
                                    contentDescription = uiTr(currentLang, "הסר מהמועדפים"),
                                    tint = MaterialTheme.colorScheme.secondary
                                )
                            }
                        }
                    }
                }
            }

            item {
                Spacer(Modifier.height(12.dp))
                Text(uiTr(currentLang, "מסלולים שמורים"),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }

            if (favoriteRoutes.isEmpty()) {
                item {
                    Text(uiTr(currentLang, "עדיין לא שמרת מסלולים מועדפים."))
                }
            } else {
                items(favoriteRoutes) { route ->
                    Card(
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp)
                        ) {
                            Text(
                                route.title,
                                fontWeight = FontWeight.Bold
                            )
                            Text(uiTr(currentLang, "מוצא: ${route.originName}"))
                            Text(uiTr(currentLang, "יעד: ${route.destName}"))
                        }
                    }
                }
            }
        }
    }
}


@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NavigationTab(
    dbHelper: OfflineTransitHelper,
    navController: LiveNavController,
    userLat: Double,
    userLon: Double,
    mapSettings: MapDisplaySettings,
    currentLang: String
) {
    var originQuery by remember { mutableStateOf("המיקום הנוכחי שלי") }
    var destQuery by remember { mutableStateOf("") }
    var selectedMode by remember { mutableStateOf("הכל") }
    var selectedPref by remember { mutableStateOf("המהיר ביותר") }
    var activeSteps by remember { mutableStateOf<List<RouteStep>>(emptyList()) }
    var activeRouteGeometry by remember { mutableStateOf<List<Pair<Double, Double>>>(emptyList()) }
    var activeTransitMapLines by remember { mutableStateOf<List<TransitMapLine>>(emptyList()) }
    val navigationContext = LocalContext.current
    var currentStepIdx by remember { mutableIntStateOf(0) }
    var wakeUpAlarm by remember { mutableStateOf(true) }
    var searchSuggestions by remember { mutableStateOf<List<OfflinePlace>>(emptyList()) }
    var selectedDestPlace by remember { mutableStateOf<OfflinePlace?>(null) }
    var routeMessage by remember { mutableStateOf<String?>(null) }
    var isPlanningRoute by remember { mutableStateOf(false) }
    val routeScope = rememberCoroutineScope()
    var isSearchDialogOpen by remember { mutableStateOf(false) }
    var searchDialogQuery by remember { mutableStateOf("") }
    var selectedSearchCategory by remember { mutableStateOf("הכל") }
    var mapController by remember { mutableStateOf<org.maplibre.android.maps.MapLibreMap?>(null) }
    LaunchedEffect(userLat, userLon, activeSteps, currentStepIdx) {
        if (activeSteps.isNotEmpty() && currentStepIdx < activeSteps.size) {
            val dist = navController.checkLiveProgress(
                userLat,
                userLon,
                activeSteps[currentStepIdx],
                wakeUpAlarm
            )
            if (dist < 40 && currentStepIdx + 1 < activeSteps.size) {
                currentStepIdx++
                navController.announce(activeSteps[currentStepIdx].title)
            }
        }
    }
    BottomSheetScaffold(
        scaffoldState = rememberBottomSheetScaffoldState(
            bottomSheetState = rememberStandardBottomSheetState(
                initialValue = SheetValue.PartiallyExpanded,
                skipHiddenState = true
            )
        ),
        sheetPeekHeight = 100.dp,
        sheetContainerColor = MaterialTheme.colorScheme.surface,
        sheetDragHandle = null,
        sheetContent = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // ידית גרירה
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(28.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .width(42.dp)
                            .height(5.dp)
                            .clip(RoundedCornerShape(50))
                            .background(MaterialTheme.colorScheme.outlineVariant)
                    )
                }

                Text(uiTr(currentLang, "תכנון מסלול"),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    elevation = CardDefaults.cardElevation(4.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = originQuery,
                            onValueChange = { originQuery = it },
                            label = { Text(uiTr(currentLang, "מוצא (המיקום הנוכחי)")) },
                            readOnly = true,
                            leadingIcon = {
                                Icon(
                                    Icons.Default.MyLocation,
                                    null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )

                        OutlinedTextField(
                            value = destQuery,
                            onValueChange = {
                                destQuery = it
                                selectedDestPlace = null
                                routeMessage = null
                                searchSuggestions =
                                    if (it.isNotEmpty()) dbHelper.searchOfflinePlaces(it)
                                    else emptyList()
                            },
                            label = { Text(uiTr(currentLang, "יעד (כתובת, תחנה או מספר קו)")) },
                            leadingIcon = {
                                Icon(
                                    Icons.Default.Place,
                                    null,
                                    tint = MaterialTheme.colorScheme.secondary
                                )
                            },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )

                        if (searchSuggestions.isNotEmpty()) {
                            Card(
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceVariant
                                )
                            ) {
                                Column {
                                    searchSuggestions.take(4).forEach { place ->
                                        ListItem(
                                            headlineContent = {
                                                Text(
                                                    place.name,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            },
                                            supportingContent = { Text(place.city) },
                                            leadingContent = {
                                                Icon(
                                                    if (place.isStation)
                                                        Icons.Default.DirectionsBus
                                                    else
                                                        Icons.Default.LocationOn,
                                                    null,
                                                    tint = MaterialTheme.colorScheme.primary
                                                )
                                            },
                                            modifier = Modifier.clickable {
                                                destQuery = place.name
                                                selectedDestPlace = place
                                                searchSuggestions = emptyList()
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        val modes = listOf(
                            "הכל", "אוטובוס", "רכבת",
                            "רכבת קלה", "רכב", "אופניים", "ברגל"
                        )

                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            items(modes) { mode ->
                                FilterChip(
                                    selected = selectedMode == mode,
                                    onClick = { selectedMode = mode },
                                    label = { Text(uiTr(currentLang, mode)) }
                                )
                            }
                        }

                        val prefs = listOf(
                            "המהיר ביותר",
                            "פחות הליכה",
                            "פחות החלפות"
                        )

                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            items(prefs) { pref ->
                                FilterChip(
                                    selected = selectedPref == pref,
                                    onClick = { selectedPref = pref },
                                    label = { Text(uiTr(currentLang, pref)) }
                                )
                            }
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = {
                                    val dest = selectedDestPlace
                                    if (dest == null) {
                                        activeSteps = emptyList()
                                        activeRouteGeometry = emptyList()
                                        activeTransitMapLines = emptyList()
                                        routeMessage = tr(currentLang, "יש לבחור יעד מתוך תוצאות החיפוש לפני תכנון מסלול.", "Select a destination from the search results before planning a route.", "Sélectionnez une destination dans les résultats avant de planifier un itinéraire.", "Selecciona un destino de los resultados antes de planificar una ruta.")
                                    } else if (selectedMode in listOf("רכב", "אופניים", "ברגל")) {
                                        if (!isPlanningRoute) {
                                            isPlanningRoute = true
                                            activeSteps = emptyList()
                                            activeRouteGeometry = emptyList()
                                            activeTransitMapLines = emptyList()
                                            routeMessage = tr(currentLang, "מכין פרופילי BRouter ומחשב מסלול אופליין…", "Preparing BRouter profiles and calculating an offline route…", "Préparation des profils BRouter et calcul d’un itinéraire hors ligne…", "Preparando perfiles de BRouter y calculando una ruta sin conexión…")
                                            routeScope.launch {
                                                try {
                                                    val mode = when (selectedMode) {
                                                        "רכב" -> BRouterEngine.Mode.CAR
                                                        "ברגל" -> BRouterEngine.Mode.FOOT
                                                        else -> BRouterEngine.Mode.BICYCLE
                                                    }
                                                    val route = BRouterEngine(navigationContext).run {
                                                        installProfiles()
                                                        calculate(userLat, userLon, dest.lat, dest.lon, mode)
                                                    }
                                                    activeRouteGeometry = route.points
                                                    activeTransitMapLines = emptyList()
                                                    val localizedProfileName = when (mode) {
                                                        BRouterEngine.Mode.CAR -> tr(currentLang, "רכב", "Car", "Voiture", "Coche")
                                                        BRouterEngine.Mode.BICYCLE -> tr(currentLang, "אופניים", "Bicycle", "Vélo", "Bicicleta")
                                                        BRouterEngine.Mode.FOOT -> tr(currentLang, "הליכה", "Walking", "À pied", "A pie")
                                                    }
                                                    val transportType = when (selectedMode) {
                                                        "רכב" -> "CAR"
                                                        "ברגל" -> "FOOT"
                                                        else -> "BICYCLE"
                                                    }
                                                    val steps = BRouterInstructionGenerator.createFromVoiceHints(
                                                        route.points,
                                                        route.voiceHints,
                                                        dest.name,
                                                        transportType,
                                                        currentLang
                                                    ).ifEmpty {
                                                        // Fallback remains clearly geometry-derived when native hints are absent.
                                                        BRouterInstructionGenerator.create(route.points, dest.name, transportType, currentLang)
                                                    }
                                                    activeSteps = steps
                                                    currentStepIdx = 0
                                                    val durationLabel = route.durationSeconds.takeIf { it > 0 }?.let { seconds ->
                                                        val minutes = (seconds + 30) / 60
                                                        tr(currentLang, " · כ-${minutes} דקות", " · about ${minutes} min", " · environ ${minutes} min", " · unos ${minutes} min")
                                                    }.orEmpty()
                                                    routeMessage = tr(currentLang, "נמצא מסלול $localizedProfileName: ${(route.distanceMeters / 1000.0).let { "%.1f".format(it) }} ק״מ$durationLabel · ${steps.size} הוראות ניווט. המסלול חושב מקומית.", "Route found: $localizedProfileName, ${(route.distanceMeters / 1000.0).let { "%.1f".format(it) }} km$durationLabel · ${steps.size} navigation instructions. Calculated on-device.", "Itinéraire trouvé : $localizedProfileName, ${(route.distanceMeters / 1000.0).let { "%.1f".format(it) }} km$durationLabel · ${steps.size} instructions. Calculé sur l’appareil.", "Ruta encontrada: $localizedProfileName, ${(route.distanceMeters / 1000.0).let { "%.1f".format(it) }} km$durationLabel · ${steps.size} indicaciones. Calculada en el dispositivo.")
                                                    navController.announce(tr(currentLang, "נמצא מסלול. $localizedProfileName. מרחק ${(route.distanceMeters / 1000.0).toInt()} קילומטרים. ${steps.firstOrNull()?.title.orEmpty()}", "Route found. $localizedProfileName. Distance ${(route.distanceMeters / 1000.0).toInt()} kilometers. ${steps.firstOrNull()?.title.orEmpty()}", "Itinéraire trouvé. $localizedProfileName. Distance : ${(route.distanceMeters / 1000.0).toInt()} kilomètres. ${steps.firstOrNull()?.title.orEmpty()}", "Ruta encontrada. $localizedProfileName. Distancia: ${(route.distanceMeters / 1000.0).toInt()} kilómetros. ${steps.firstOrNull()?.title.orEmpty()}"))
                                                } catch (error: Exception) {
                                                    routeMessage = error.localizedMessage ?: tr(currentLang, "חישוב מסלול BRouter נכשל.", "BRouter route calculation failed.", "Échec du calcul d’itinéraire BRouter.", "Falló el cálculo de la ruta de BRouter.")
                                                } finally {
                                                    isPlanningRoute = false
                                                }
                                            }
                                        }
                                    } else if (!isPlanningRoute) {
                                        isPlanningRoute = true
                                        activeSteps = emptyList()
                                        activeRouteGeometry = emptyList()
                                        activeTransitMapLines = emptyList()
                                        routeMessage = tr(currentLang, "מחפש מסלול בתחבורה הציבורית עם עד שתי החלפות…", "Searching public-transport routes with up to two transfers…", "Recherche d’itinéraires avec jusqu’à deux correspondances…", "Buscando rutas con hasta dos transbordos…")
                                        routeScope.launch {
                                            try {
                                                val itinerary = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                                    dbHelper.findTransitItinerary(
                                                        userLat, userLon, dest.lat, dest.lon, selectedMode, selectedPref
                                                    )
                                                }
                                                if (itinerary == null) {
                                                    routeMessage = tr(currentLang, "לא נמצא מסלול מתאים בלוח הזמנים המקומי. ייתכן שאין שירות בשעה זו או שנדרשת החלפה נוספת.", "No suitable route was found in the local timetable. Service may be unavailable at this time, or more transfers may be required.", "Aucun itinéraire adapté n’a été trouvé dans l’horaire local. Le service peut être indisponible à cette heure ou nécessiter davantage de correspondances.", "No se encontró una ruta adecuada en el horario local. Puede que no haya servicio a esta hora o que se necesiten más transbordos.")
                                                } else {
                                                    // GTFS trip shapes and first/last-mile pedestrian routes are resolved off the UI thread.
                                                    val geometryBundle = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                                        val engine = BRouterEngine(navigationContext)
                                                        val profileReady = runCatching { engine.installProfiles() }.isSuccess
                                                        val transitLines = itinerary.legs.mapNotNull { leg ->
                                                            val points = dbHelper.getTransitLegGeometry(leg)
                                                            if (points.size >= 2) TransitMapLine(leg.routeType, points) else null
                                                        }
                                                        val firstLeg = itinerary.legs.first()
                                                        val lastLeg = itinerary.legs.last()
                                                        val walkTo = if (itinerary.walkingToOriginMeters > 25 && profileReady) {
                                                            runCatching { engine.calculate(userLat, userLon, firstLeg.originLat, firstLeg.originLon, BRouterEngine.Mode.FOOT) }.getOrNull()
                                                        } else null
                                                        val walkFrom = if (itinerary.walkingFromDestinationMeters > 25 && profileReady) {
                                                            runCatching { engine.calculate(lastLeg.destinationLat, lastLeg.destinationLon, dest.lat, dest.lon, BRouterEngine.Mode.FOOT) }.getOrNull()
                                                        } else null
                                                        val transferWalks = if (profileReady) {
                                                            itinerary.walkingConnections.mapNotNull { transfer ->
                                                                runCatching {
                                                                    engine.calculate(
                                                                        transfer.fromLat, transfer.fromLon,
                                                                        transfer.toLat, transfer.toLon,
                                                                        BRouterEngine.Mode.FOOT
                                                                    )
                                                                }.getOrNull()?.let { route -> transfer to route }
                                                            }
                                                        } else emptyList()
                                                        Triple(transitLines, walkTo, walkFrom) to transferWalks
                                                    }
                                                    activeRouteGeometry = emptyList()
                                                    val baseGeometry = geometryBundle.first
                                                    activeTransitMapLines = baseGeometry.first + listOfNotNull(
                                                        baseGeometry.second?.let { TransitMapLine("WALK", it.points) },
                                                        baseGeometry.third?.let { TransitMapLine("WALK", it.points) }
                                                    ) + geometryBundle.second.map { (_, route) ->
                                                        TransitMapLine("WALK", route.points)
                                                    }
                                                    val transferRoutesByStop = geometryBundle.second.associateBy { it.first.fromStopId }
                                                    fun clock(minutes: Int): String = java.time.LocalTime.of(
                                                        (minutes / 60) % 24, minutes % 60
                                                    ).format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))

                                                    val steps = mutableListOf<RouteStep>()
                                                    val first = itinerary.legs.first()
                                                    steps += RouteStep(
                                                        tr(currentLang, "הליכה לתחנת ${first.originStopName}", "Walk to ${first.originStopName} stop", "Marchez jusqu’à l’arrêt ${first.originStopName}", "Camina hasta la parada ${first.originStopName}"),
                                                        baseGeometry.second?.let { route -> tr(currentLang, "מסלול הליכה לפי שבילים: ${route.distanceMeters} מטר", "Footpath route: ${route.distanceMeters} m", "Itinéraire piéton : ${route.distanceMeters} m", "Ruta peatonal: ${route.distanceMeters} m") }
                                                            ?: tr(currentLang, "מסלול הליכה לא חושב — נתוני שבילים או פרופיל BRouter אינם זמינים", "Walking route unavailable — BRouter profile or road data is missing", "Itinéraire piéton indisponible — profil ou données BRouter manquants", "Ruta peatonal no disponible — faltan datos o perfil de BRouter"),
                                                        "WALK", first.originLat, first.originLon, false
                                                    )
                                                    itinerary.legs.forEachIndexed { index, leg ->
                                                        val next = itinerary.legs.getOrNull(index + 1)
                                                        val rideTitle = if (next != null) {
                                                            tr(currentLang, "נסיעה בקו ${leg.lineNumber} עד ${leg.destinationStopName}, והחלפה לקו ${next.lineNumber}", "Take line ${leg.lineNumber} to ${leg.destinationStopName}, then transfer to line ${next.lineNumber}", "Prenez la ligne ${leg.lineNumber} jusqu’à ${leg.destinationStopName}, puis changez pour la ligne ${next.lineNumber}", "Toma la línea ${leg.lineNumber} hasta ${leg.destinationStopName} y cambia a la línea ${next.lineNumber}")
                                                        } else {
                                                            tr(currentLang, "נסיעה בקו ${leg.lineNumber} עד ${leg.destinationStopName}", "Take line ${leg.lineNumber} to ${leg.destinationStopName}", "Prenez la ligne ${leg.lineNumber} jusqu’à ${leg.destinationStopName}", "Toma la línea ${leg.lineNumber} hasta ${leg.destinationStopName}")
                                                        }
                                                        val waitInfo = if (next != null) {
                                                            val waitMinutes = (next.departureMinutes - leg.arrivalMinutes).coerceAtLeast(0)
                                                            tr(currentLang, "המתנה מתוכננת להחלפה: $waitMinutes דקות · מפעיל: ${leg.operatorName}", "Scheduled transfer wait: $waitMinutes min · operator: ${leg.operatorName}", "Attente prévue : $waitMinutes min · opérateur : ${leg.operatorName}", "Espera prevista: $waitMinutes min · operador: ${leg.operatorName}")
                                                        } else leg.operatorName
                                                        steps += RouteStep(
                                                            rideTitle,
                                                            tr(currentLang, "$waitInfo · יציאה ${clock(leg.departureMinutes)} · הגעה ${clock(leg.arrivalMinutes)}", "$waitInfo · departs ${clock(leg.departureMinutes)} · arrives ${clock(leg.arrivalMinutes)}", "$waitInfo · départ ${clock(leg.departureMinutes)} · arrivée ${clock(leg.arrivalMinutes)}", "$waitInfo · sale ${clock(leg.departureMinutes)} · llega ${clock(leg.arrivalMinutes)}"),
                                                            leg.routeType, leg.destinationLat, leg.destinationLon, true
                                                        )
                                                        val transfer = itinerary.walkingConnections.firstOrNull { it.fromStopId == leg.destinationStopId }
                                                        if (transfer != null) {
                                                            val routedWalk = transferRoutesByStop[transfer.fromStopId]?.second
                                                            val walkDetail = routedWalk?.let { route ->
                                                                tr(currentLang, "מסלול הליכה לפי שבילים: ${route.distanceMeters} מטר", "Footpath route: ${route.distanceMeters} m", "Itinéraire piéton : ${route.distanceMeters} m", "Ruta peatonal: ${route.distanceMeters} m")
                                                            } ?: tr(currentLang, "כ-${transfer.distanceMeters} מטר בקו אווירי; מסלול שבילים לא זמין", "About ${transfer.distanceMeters} m straight-line; footpath route unavailable", "Environ ${transfer.distanceMeters} m à vol d’oiseau ; itinéraire piéton indisponible", "Unos ${transfer.distanceMeters} m en línea recta; ruta peatonal no disponible")
                                                            steps += RouteStep(
                                                                tr(currentLang, "הליכה מתחנת ${transfer.fromStopName} לתחנת ${transfer.toStopName}", "Walk from ${transfer.fromStopName} to ${transfer.toStopName}", "Marchez de ${transfer.fromStopName} à ${transfer.toStopName}", "Camina de ${transfer.fromStopName} a ${transfer.toStopName}"),
                                                                walkDetail,
                                                                "WALK", transfer.toLat, transfer.toLon, false
                                                            )
                                                        }
                                                    }
                                                    steps += RouteStep(
                                                        tr(currentLang, "הליכה אל ${dest.name}", "Walk to ${dest.name}", "Marchez jusqu’à ${dest.name}", "Camina hasta ${dest.name}"),
                                                        baseGeometry.third?.let { route -> tr(currentLang, "מסלול הליכה לפי שבילים: ${route.distanceMeters} מטר", "Footpath route: ${route.distanceMeters} m", "Itinéraire piéton : ${route.distanceMeters} m", "Ruta peatonal: ${route.distanceMeters} m") }
                                                            ?: tr(currentLang, "מסלול הליכה לא חושב — נתוני שבילים או פרופיל BRouter אינם זמינים", "Walking route unavailable — BRouter profile or road data is missing", "Itinéraire piéton indisponible — profil ou données BRouter manquants", "Ruta peatonal no disponible — faltan datos o perfil de BRouter"),
                                                        "WALK", dest.lat, dest.lon, false, true
                                                    )
                                                    activeSteps = steps
                                                    currentStepIdx = 0
                                                    val transferText = when (itinerary.transferCount) {
                                                        0 -> tr(currentLang, "ללא החלפות", "no transfers", "sans correspondance", "sin transbordos")
                                                        1 -> tr(currentLang, "החלפה אחת", "1 transfer", "1 correspondance", "1 transbordo")
                                                        else -> tr(currentLang, "${itinerary.transferCount} החלפות", "${itinerary.transferCount} transfers", "${itinerary.transferCount} correspondances", "${itinerary.transferCount} transbordos")
                                                    }
                                                    routeMessage = tr(currentLang, "נמצא מסלול עם ${itinerary.legs.size} מקטעי נסיעה ($transferText). הגעה מתוכננת ${clock(itinerary.arrivalMinutes)}. הנתונים סטטיים ואינם כוללים עיכובים בזמן אמת.", "Found a route with ${itinerary.legs.size} ride legs ($transferText). Scheduled arrival ${clock(itinerary.arrivalMinutes)}. Static timetable; live delays are not included.", "Itinéraire trouvé avec ${itinerary.legs.size} segments ($transferText). Arrivée prévue ${clock(itinerary.arrivalMinutes)}. Horaire statique, sans retards en temps réel.", "Ruta encontrada con ${itinerary.legs.size} tramos ($transferText). Llegada prevista ${clock(itinerary.arrivalMinutes)}. Horario estático; no incluye retrasos en tiempo real.")
                                                    navController.announce(tr(currentLang, "מתחיל ניווט. ${steps.first().title}", "Starting navigation. ${steps.first().title}", "Début de la navigation. ${steps.first().title}", "Iniciando la navegación. ${steps.first().title}"))
                                                }
                                            } catch (error: Exception) {
                                                routeMessage = error.localizedMessage ?: tr(currentLang, "תכנון המסלול נכשל.", "Route planning failed.", "Échec de la planification de l’itinéraire.", "Falló la planificación de la ruta.")
                                            } finally {
                                                isPlanningRoute = false
                                            }
                                        }
                                    }
                                },
                                enabled = !isPlanningRoute,
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.secondary
                                )
                            ) {
                                if (isPlanningRoute) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onSecondary
                                    )
                                } else {
                                    Icon(Icons.Default.PlayArrow, null)
                                }
                                Spacer(Modifier.width(4.dp))
                                Text(if (isPlanningRoute) "מחפש מסלול…" else "התחל ניווט", fontWeight = FontWeight.Bold)
                            }

                            FilledTonalIconButton(
                                onClick = {
                                    val dest = selectedDestPlace
                                    if (dest == null) {
                                        routeMessage = tr(currentLang, "בחר יעד מהרשימה לפני שמירת המסלול.", "Choose a destination from the list before saving the route.", "Choisissez une destination dans la liste avant d’enregistrer l’itinéraire.", "Elige un destino de la lista antes de guardar la ruta.")
                                    } else {
                                        dbHelper.saveFavoriteRoute(
                                            "$originQuery ➔ ${dest.name}",
                                            OfflinePlace(originQuery, "", userLat, userLon, false),
                                            dest
                                        )
                                        routeMessage = tr(currentLang, "המסלול נשמר במועדפים.", "Route saved to Favorites.", "Itinéraire enregistré dans les favoris.", "Ruta guardada en Favoritos.")
                                    }
                                }
                            ) {
                                Icon(
                                    Icons.Default.BookmarkAdd,
                                    contentDescription = uiTr(currentLang, "שמור מסלול")
                                )
                            }
                        }
                    }
                }

                routeMessage?.let { message ->
                    Text(
                        message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (activeSteps.isNotEmpty()) {
                    val current = activeSteps[currentStepIdx]

                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer
                        )
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(uiTr(currentLang, "שלב ${currentStepIdx + 1} מתוך ${activeSteps.size}"),
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )

                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(uiTr(currentLang, "רטט לירידה"), fontSize = 12.sp)
                                    Switch(
                                        checked = wakeUpAlarm,
                                        onCheckedChange = { wakeUpAlarm = it }
                                    )
                                }
                            }

                            Text(
                                current.title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                current.subtitle,
                                style = MaterialTheme.typography.bodyMedium
                            )

                            Spacer(Modifier.height(8.dp))

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = {
                                        navController.announce(current.title)
                                    }
                                ) {
                                    Icon(Icons.Default.VolumeUp, null)
                                    Spacer(Modifier.width(4.dp))
                                    Text(uiTr(currentLang, "הקרא שוב"))
                                }

                                if (currentStepIdx + 1 < activeSteps.size) {
                                    Button(
                                        onClick = {
                                            currentStepIdx++
                                            navController.announce(
                                                activeSteps[currentStepIdx].title
                                            )
                                        }
                                    ) {
                                        Text(uiTr(currentLang, "השלב הבא"))
                                    }
                                } else {
                                    Button(
                                        onClick = { activeSteps = emptyList() }
                                    ) {
                                        Text(uiTr(currentLang, "סיים ניווט"))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(bottom = 0.dp)
        ) {
            NavGoMap(
                userLat = userLat,
                userLon = userLon,
                currentLang = currentLang,
                mapSettings = mapSettings,
                routeCoordinates = activeRouteGeometry,
                transitRouteLines = activeTransitMapLines,
                onMapReady = { mapController = it },
                modifier = Modifier.fillMaxSize()
            )
// תיבת חיפוש עליונה
            Card(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 16.dp)
                    .clickable {
                        searchDialogQuery = destQuery
                        searchSuggestions =
                            if (destQuery.isNotBlank()) dbHelper.searchOfflinePlaces(destQuery)
                            else emptyList()
                        isSearchDialogOpen = true
                    },
                shape = RoundedCornerShape(18.dp),
                elevation = CardDefaults.cardElevation(6.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 15.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Default.Search,
                        contentDescription = uiTr(currentLang, "חיפוש"),
                        tint = MaterialTheme.colorScheme.primary
                    )

                    Spacer(Modifier.width(12.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(uiTr(currentLang, "לאן נוסעים?"),
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(uiTr(currentLang, "חיפוש יעד, תחנה או קו"),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Icon(
                        Icons.Default.Tune,
                        contentDescription = uiTr(currentLang, "חיפוש מתקדם"),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            FloatingActionButton(
                onClick = {
                    mapController?.animateCamera(
                        org.maplibre.android.camera.CameraUpdateFactory.newLatLngZoom(
                            LatLng(userLat, userLon), 15.0
                        ),
                        450
                    )
                },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp),
                containerColor = MaterialTheme.colorScheme.primary
            ) {
                Icon(
                    imageVector = Icons.Default.GpsFixed,
                    contentDescription = uiTr(currentLang, "המיקום שלי"),
                    tint = Color.White
                )
            }
            if (isSearchDialogOpen) {
                Dialog(
                    onDismissRequest = { isSearchDialogOpen = false }
                ) {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .fillMaxHeight(0.82f),
                        shape = RoundedCornerShape(24.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surface
                        )
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(uiTr(currentLang, "חיפוש ותכנון נסיעה"),
                                    modifier = Modifier.weight(1f),
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold
                                )
                                IconButton(onClick = { isSearchDialogOpen = false }) {
                                    Icon(Icons.Default.Close, contentDescription = uiTr(currentLang, "סגור"))
                                }
                            }

                            OutlinedTextField(
                                value = searchDialogQuery,
                                onValueChange = { query ->
                                    searchDialogQuery = query
                                    searchSuggestions = if (query.isNotBlank() && selectedSearchCategory != "קווים") {
                                        dbHelper.searchOfflinePlaces(query)
                                    } else {
                                        emptyList()
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                placeholder = { Text(uiTr(currentLang, "הקלד שם יעד, תחנה או מספר קו")) },
                                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                                trailingIcon = {
                                    if (searchDialogQuery.isNotEmpty()) {
                                        IconButton(onClick = {
                                            searchDialogQuery = ""
                                            searchSuggestions = emptyList()
                                        }) {
                                            Icon(Icons.Default.Close, contentDescription = uiTr(currentLang, "נקה חיפוש"))
                                        }
                                    }
                                }
                            )

                            Text(uiTr(currentLang, "חיפוש לפי"), fontWeight = FontWeight.Bold)
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(listOf("הכל", "תחנות", "קווים", "כתובות")) { category ->
                                    FilterChip(
                                        selected = selectedSearchCategory == category,
                                        onClick = {
                                            selectedSearchCategory = category
                                            searchSuggestions = if (searchDialogQuery.isNotBlank() && category != "קווים") {
                                                dbHelper.searchOfflinePlaces(searchDialogQuery)
                                            } else {
                                                emptyList()
                                            }
                                        },
                                        label = { Text(uiTr(currentLang, category)) },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = when (category) {
                                                    "תחנות" -> Icons.Default.DirectionsBus
                                                    "קווים" -> Icons.Default.Route
                                                    "כתובות" -> Icons.Default.LocationOn
                                                    else -> Icons.Default.Search
                                                },
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    )
                                }
                            }

                            HorizontalDivider()
                            Text(
                                when {
                                    searchDialogQuery.isBlank() -> tr(currentLang, "לאן תרצה להגיע?", "Where would you like to go?", "Où souhaitez-vous aller ?", "¿Adónde quieres ir?")
                                    selectedSearchCategory == "קווים" -> tr(currentLang, "חיפוש קווים יתחבר למאגר הקווים בשלב הבא.", "Line search will be connected to the line database in a future update.", "La recherche de lignes sera reliée à la base de lignes dans une prochaine mise à jour.", "La búsqueda de líneas se conectará a la base de datos en una próxima actualización.")
                                    searchSuggestions.isNotEmpty() -> uiTr(currentLang, "תוצאות חיפוש")
                                    else -> uiTr(currentLang, "לא נמצאו תוצאות")
                                },
                                fontWeight = FontWeight.Bold
                            )

                            if (searchSuggestions.isNotEmpty()) {
                                LazyColumn(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    items(searchSuggestions) { place ->
                                        ListItem(
                                            headlineContent = { Text(place.name, fontWeight = FontWeight.Bold) },
                                            supportingContent = { Text(place.city) },
                                            leadingContent = {
                                                Icon(
                                                    imageVector = if (place.isStation) Icons.Default.DirectionsBus else Icons.Default.LocationOn,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.primary
                                                )
                                            },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable {
                                                    destQuery = place.name
                                                    selectedDestPlace = place
                                                    searchSuggestions = emptyList()
                                                    isSearchDialogOpen = false
                                                }
                                        )
                                    }
                                }
                            } else {
                                Spacer(Modifier.weight(1f))
                            }

                            OutlinedButton(
                                onClick = {
                                    originQuery = "המיקום הנוכחי שלי"
                                    isSearchDialogOpen = false
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Default.MyLocation, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text(uiTr(currentLang, "השתמש במיקום הנוכחי כמוצא"))
                            }
                        }
                    }
                }
            }
        }
    }
}

data class TransitMapLine(val routeType: String, val points: List<Pair<Double, Double>>)

@Composable
fun NavGoMap(
    userLat: Double,
    userLon: Double,
    currentLang: String,
    mapSettings: MapDisplaySettings,
    routeCoordinates: List<Pair<Double, Double>> = emptyList(),
    transitRouteLines: List<TransitMapLine> = emptyList(),
    onMapReady: (org.maplibre.android.maps.MapLibreMap) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val offlineServer = remember(context) { OfflineMbtilesServer(context) }
    var serverReady by remember { mutableStateOf(false) }
    var serverError by remember { mutableStateOf<String?>(null) }
    var mapLibreMap by remember { mutableStateOf<org.maplibre.android.maps.MapLibreMap?>(null) }
    var mapStyleReady by remember { mutableStateOf(false) }

    LaunchedEffect(offlineServer) {
        try {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                offlineServer.startOfflineServer()
            }
            serverReady = true
        } catch (error: Exception) {
            serverError = error.localizedMessage ?: "לא ניתן לטעון את המפה המקומית"
        }
    }

    DisposableEffect(offlineServer) {
        onDispose { offlineServer.stop() }
    }

    val mapView = remember {
        MapLibre.getInstance(context)
        MapView(context)
    }

    DisposableEffect(lifecycleOwner, mapView) {
        val observer = object : androidx.lifecycle.DefaultLifecycleObserver {
            override fun onStart(owner: androidx.lifecycle.LifecycleOwner) = mapView.onStart()
            override fun onResume(owner: androidx.lifecycle.LifecycleOwner) = mapView.onResume()
            override fun onPause(owner: androidx.lifecycle.LifecycleOwner) = mapView.onPause()
            override fun onStop(owner: androidx.lifecycle.LifecycleOwner) = mapView.onStop()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            runCatching { mapView.onPause() }
            runCatching { mapView.onStop() }
            runCatching { mapView.onDestroy() }
        }
    }

    AndroidView(
        factory = {
            mapView.apply {
                onCreate(null)
                getMapAsync {
                    mapLibreMap = it
                    it.uiSettings.isRotateGesturesEnabled = true
                    it.uiSettings.isTiltGesturesEnabled = true
                    it.uiSettings.isScrollGesturesEnabled = true
                    it.uiSettings.isZoomGesturesEnabled = true
                    onMapReady(it)
                }
            }
        },
        modifier = modifier
    )

    LaunchedEffect(mapLibreMap, serverReady, mapSettings) {
        val map = mapLibreMap
        if (map != null && serverReady) {
            offlineServer.updateDisplaySettings(mapSettings)
            mapStyleReady = false
            map.setStyle("http://127.0.0.1:8765/style.json") {
                map.cameraPosition = CameraPosition.Builder()
                    .target(LatLng(userLat, userLon))
                    .zoom(mapSettings.initialZoom.toDouble())
                    .tilt(if (mapSettings.show3dBuildings) mapSettings.cameraTilt.toDouble() else 0.0)
                    .build()
                val style = it
                if (style.getSource("navgo-brouter-route") == null) {
                    style.addSource(GeoJsonSource("navgo-brouter-route", FeatureCollection.fromFeatures(emptyArray())))
                    style.addLayer(LineLayer("navgo-brouter-route-line", "navgo-brouter-route").withProperties(
                        PropertyFactory.lineColor("#F28C28"),
                        PropertyFactory.lineWidth(5f),
                        PropertyFactory.lineCap("round"),
                        PropertyFactory.lineJoin("round")
                    ))
                }
                val transitStyles = listOf(
                    Triple("BUS", "#2878D0", 5f),
                    Triple("TRAIN", "#7B4CC2", 6f),
                    Triple("LIGHT_RAIL", "#159B91", 6f),
                    Triple("SUBWAY", "#159B91", 6f),
                    Triple("WALK", "#F28C28", 4f)
                )
                transitStyles.forEach { (type, color, width) ->
                    val sourceId = "navgo-transit-${type.lowercase()}"
                    val layerId = "$sourceId-line"
                    if (style.getSource(sourceId) == null) {
                        style.addSource(GeoJsonSource(sourceId, FeatureCollection.fromFeatures(emptyArray())))
                        style.addLayer(LineLayer(layerId, sourceId).withProperties(
                            PropertyFactory.lineColor(color),
                            PropertyFactory.lineWidth(width),
                            PropertyFactory.lineCap("round"),
                            PropertyFactory.lineJoin("round")
                        ))
                    }
                }
                mapStyleReady = true
            }
        }
    }

    LaunchedEffect(mapLibreMap, routeCoordinates, mapSettings, serverReady, mapStyleReady) {
        val map = mapLibreMap ?: return@LaunchedEffect
        val style = map.style ?: return@LaunchedEffect
        val source = style.getSourceAs<GeoJsonSource>("navgo-brouter-route")
        if (source != null && routeCoordinates.size >= 2) {
            val line = LineString.fromLngLats(routeCoordinates.map { (lat, lon) -> Point.fromLngLat(lon, lat) })
            source.setGeoJson(FeatureCollection.fromFeatures(arrayOf(Feature.fromGeometry(line))))
        } else if (source != null) {
            source.setGeoJson(FeatureCollection.fromFeatures(emptyArray()))
        }
    }

    LaunchedEffect(mapLibreMap, transitRouteLines, serverReady, mapStyleReady) {
        val style = mapLibreMap?.style ?: return@LaunchedEffect
        val types = listOf("BUS", "TRAIN", "LIGHT_RAIL", "SUBWAY", "WALK")
        types.forEach { type ->
            val source = style.getSourceAs<GeoJsonSource>("navgo-transit-${type.lowercase()}") ?: return@forEach
            val features = transitRouteLines.filter { line ->
                if (type == "LIGHT_RAIL") line.routeType == "LIGHT_RAIL" || line.routeType == "SUBWAY"
                else line.routeType == type
            }.mapNotNull { line ->
                if (line.points.size < 2) null else {
                    val geometry = LineString.fromLngLats(line.points.map { (lat, lon) -> Point.fromLngLat(lon, lat) })
                    Feature.fromGeometry(geometry)
                }
            }
            source.setGeoJson(FeatureCollection.fromFeatures(features.toTypedArray()))
        }
    }

    if (!serverReady) {
        Box(
            modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface.copy(alpha = 0.88f)),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (serverError == null) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(10.dp))
                    Text(uiTr(currentLang, "מכין את מפת ישראל לשימוש אופליין…"))
                    Text(uiTr(currentLang, "בהפעלה הראשונה תתבצע העתקה של קובץ המפה למכשיר"), style = MaterialTheme.typography.bodySmall)
                } else {
                    Icon(Icons.Default.Map, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                    Text(uiTr(currentLang, "המפה האופליין לא זמינה"))
                    Text(serverError!!, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}


@Composable
fun NearbyStopsTab(
    dbHelper: OfflineTransitHelper,
    userLat: Double,
    userLon: Double,
    hasLocationFix: Boolean,
    accuracyMeters: Float,
    currentLang: String
) {
    val scope = rememberCoroutineScope()
    var stops by remember { mutableStateOf<List<TransitStop>>(emptyList()) }
    var selectedStopId by remember { mutableStateOf<Int?>(null) }
    var loading by remember { mutableStateOf(false) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var lastStopsQueryLocation by remember { mutableStateOf<Pair<Double, Double>?>(null) }

    fun refreshStops(force: Boolean = true) {
        if (!hasLocationFix) {
            stops = emptyList()
            selectedStopId = null
            lastStopsQueryLocation = null
            return
        }
        val previous = lastStopsQueryLocation
        if (!force && previous != null) {
            val movement = FloatArray(1)
            Location.distanceBetween(previous.first, previous.second, userLat, userLon, movement)
            // GPS can update every second; querying the full local stop database on
            // every tiny coordinate change causes UI churn without useful new results.
            if (movement[0] < 65f) return
        }
        lastStopsQueryLocation = userLat to userLon
        scope.launch {
            loading = true
            loadError = null
            try {
                val result = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    dbHelper.getNearbyStops(userLat, userLon, 25)
                }
                stops = result
                selectedStopId?.let { selectedId -> if (stops.none { it.id == selectedId }) selectedStopId = null }
            } catch (error: Exception) {
                loadError = error.localizedMessage ?: "לא ניתן לטעון תחנות בקרבת מקום"
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(userLat, userLon, hasLocationFix) { refreshStops(force = false) }

    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(Modifier.weight(1f)) {
                Text(uiTr(currentLang, "תחנות בקרבת מקום"), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(
                    if (!hasLocationFix) "ממתין למיקום מהמכשיר" else if (accuracyMeters.isFinite()) "דיוק מיקום משוער: ${accuracyMeters.toInt()} מ׳" else "המיקום התקבל מהמכשיר",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = { refreshStops(force = true) }, enabled = hasLocationFix && !loading) {
                Icon(Icons.Default.Refresh, contentDescription = uiTr(currentLang, "רענון תחנות"))
            }
        }

        if (!hasLocationFix) {
            Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
                Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.MyLocation, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(34.dp))
                    Text(uiTr(currentLang, "עדיין אין מיקום מהמכשיר"), fontWeight = FontWeight.Bold)
                    Text(uiTr(currentLang, "הפעל שירותי מיקום ואפשר ל־Nav&Go גישה למיקום. Wi-Fi לבדו אינו מבטיח קליטת GPS."), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        } else if (loading && stops.isEmpty()) {
            Box(Modifier.fillMaxWidth().padding(30.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        } else if (loadError != null) {
            Text(loadError!!, color = MaterialTheme.colorScheme.error)
        } else if (stops.isEmpty()) {
            Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
                Text(uiTr(currentLang, "לא נמצאו תחנות בטווח החיפוש סביב המיקום הנוכחי."), Modifier.padding(20.dp), textAlign = TextAlign.Center)
            }
        } else {
            Text(uiTr(currentLang, "${stops.size} תחנות קרובות"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 18.dp)
            ) {
                items(stops, key = { it.id }) { stop ->
                    val distance = dbHelper.distanceMeters(userLat, userLon, stop.lat, stop.lon)
                    val selected = selectedStopId == stop.id
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface),
                        onClick = { selectedStopId = if (selected) null else stop.id }
                    ) {
                        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(42.dp).clip(RoundedCornerShape(13.dp)).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
                                    Icon(Icons.Default.DirectionsBus, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                }
                                Spacer(Modifier.width(11.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(stop.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 2)
                                    Text(uiTr(currentLang, "תחנה ${stop.code}"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(if (distance >= 1000) String.format("%.1f ק״מ", distance / 1000.0) else "$distance מ׳", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                    Text(if (selected) "סגור" else "פרטים", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            if (selected) {
                                HorizontalDivider()
                                val arrivals = remember(stop.id) { dbHelper.getScheduleForStop(stop.id) }
                                if (arrivals.isEmpty()) {
                                    Text(uiTr(currentLang, "אין בלוח המקומי יציאות נוספות לתחנה זו."), style = MaterialTheme.typography.bodySmall)
                                } else {
                                    Text(uiTr(currentLang, "יציאות לפי לוח הזמנים המקומי"), fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelLarge)
                                    arrivals.take(5).forEach { arrival ->
                                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                            Column(Modifier.weight(1f)) {
                                                Text(uiTr(currentLang, "קו ${arrival.lineNumber}"), fontWeight = FontWeight.Bold)
                                                Text(arrival.operatorName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                                            }
                                            Column(horizontalAlignment = Alignment.End) {
                                                Text(arrival.arrivalTimeText, fontWeight = FontWeight.Bold)
                                                Text(uiTr(currentLang, "${arrival.minutesLeft} דק׳"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                                            }
                                        }
                                    }
                                    Text(uiTr(currentLang, "לוח זמנים מתוכנן בלבד — לא מידע בזמן אמת."), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

fun OfflineTransitHelper.distanceMeters(
    lat1: Double,
    lon1: Double,
    lat2: Double,
    lon2: Double
): Int {
    val results = FloatArray(1)

    android.location.Location.distanceBetween(
        lat1,
        lon1,
        lat2,
        lon2,
        results
    )

    return results[0].toInt()
}
