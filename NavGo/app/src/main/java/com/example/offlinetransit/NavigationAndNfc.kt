
package com.example.offlinetransit

import android.content.Context
import android.location.Location
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.speech.tts.TextToSpeech
import android.nfc.Tag
import android.nfc.tech.IsoDep
import java.util.Locale
import kotlin.math.roundToInt

// ==========================================
// מודל של שלב ניווט
// ==========================================

data class RouteStep(
    val title: String,
    val subtitle: String,
    val transportType: String,
    val targetLat: Double,
    val targetLon: Double,
    val isAlightingStep: Boolean = false,
    val isDestinationStep: Boolean = false
)

// ==========================================
// מידע על כרטיס רב-קו
// ==========================================

data class RavKavInfo(
    val cardNumber: String? = null,
    val balanceShekels: Double? = null,
    val profileName: String,
    val applicationSelected: Boolean = false,
    val protocolName: String = "ISO-DEP / ISO 7816",
    val statusWord: String? = null
)

// ==========================================
// מנהל ניווט חי, GPS, הקראה ורטט
// ==========================================

class LiveNavController(
    private val context: Context
) : TextToSpeech.OnInitListener {

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var ttsLanguageSupported = false

    private var currentLocale = Locale.forLanguageTag("he-IL")
    private var currentLanguage: String = "iw"

    private var hasAlerted = false
    private var hasReachedTarget = false
    private var lastStep: RouteStep? = null

    init {
        tts = TextToSpeech(context, this)
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            ttsReady = true
            updateLanguage(currentLanguage)
        }
    }

    fun updateLanguage(language: String) {
        currentLanguage = language
        currentLocale = when (language) {
            "en" -> Locale.forLanguageTag("en-US")
            "fr" -> Locale.forLanguageTag("fr-FR")
            "es" -> Locale.forLanguageTag("es-ES")
            else -> Locale.forLanguageTag("he-IL")
        }

        if (ttsReady) {
            val result = tts?.setLanguage(currentLocale)
            ttsLanguageSupported = result != null &&
                result != TextToSpeech.LANG_MISSING_DATA &&
                result != TextToSpeech.LANG_NOT_SUPPORTED
        }
    }

    fun announce(message: String) {
        if (ttsReady && ttsLanguageSupported) {
            tts?.speak(
                message,
                TextToSpeech.QUEUE_FLUSH,
                null,
                "NAVIGATION_MESSAGE"
            )
        }
    }

    // ==========================================
    // בדיקת התקדמות באמצעות GPS
    // ==========================================

    fun checkLiveProgress(
        userLat: Double,
        userLon: Double,
        step: RouteStep,
        vibrationEnabled: Boolean
    ): Int {

        if (lastStep != step) {
            hasAlerted = false
            hasReachedTarget = false
            lastStep = step
        }

        val results = FloatArray(1)

        Location.distanceBetween(
            userLat,
            userLon,
            step.targetLat,
            step.targetLon,
            results
        )

        val distance = results[0].roundToInt()

        // Early spoken prompt for a real BRouter maneuver, then advance at the turn point.
        if (
            step.transportType in listOf("CAR", "BICYCLE", "FOOT") &&
            distance <= 300 && distance > 40 && !hasAlerted
        ) {
            hasAlerted = true
            announce(tr(currentLanguage, "בעוד כ-${distance} מטר, ${step.title}.", "In about ${distance} meters, ${step.title}.", "Dans environ ${distance} mètres, ${step.title}.", "En unos ${distance} metros, ${step.title}."))
        }

        // Alert before a transit alighting stop.
        if (step.isAlightingStep && distance <= 350 && distance > 40 && !hasAlerted) {
            hasAlerted = true
            announce(tr(currentLanguage, "שים לב! מתקרבים לתחנת הירידה שלך. התכונן לרדת בתחנה הבאה.", "Attention! Your stop is approaching. Get ready to exit at the next stop.", "Attention ! Votre arrêt approche. Préparez-vous à descendre au prochain arrêt.", "¡Atención! Se acerca tu parada. Prepárate para bajar en la próxima parada."))
            if (vibrationEnabled) vibrate()
        }

        // Arrival / maneuver reached.
        if (distance <= 40 && !hasReachedTarget) {
            hasReachedTarget = true
            when {
                step.isAlightingStep -> {
                    announce(tr(currentLanguage, "הגענו לתחנת הירידה שלך. יש לרדת מהאוטובוס.", "You have reached your stop. Please exit the bus.", "Vous êtes arrivé à votre arrêt. Veuillez descendre du bus.", "Has llegado a tu parada. Por favor, baja del autobús."))
                    if (vibrationEnabled) vibrate()
                }
                step.isDestinationStep -> announce(tr(currentLanguage, "הגעת ליעד.", "You have arrived at your destination.", "Vous êtes arrivé à destination.", "Has llegado a tu destino."))
                step.transportType in listOf("CAR", "BICYCLE", "FOOT") -> Unit
                else -> announce(tr(currentLanguage, "הגעת לנקודת היעד.", "You have reached the waypoint.", "Vous avez atteint le point de passage.", "Has llegado al punto de destino."))
            }
        }

        return distance
    }

    // ==========================================
    // מנגנון רטט
    // ==========================================

    private fun vibrate() {
        val vibrator: Vibrator = if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        ) {
            val manager = context.getSystemService(
                Context.VIBRATOR_MANAGER_SERVICE
            ) as VibratorManager

            manager.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(
                Context.VIBRATOR_SERVICE
            ) as Vibrator
        }

        if (!vibrator.hasVibrator()) return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrator.vibrate(
                VibrationEffect.createWaveform(
                    longArrayOf(0, 400, 200, 400),
                    -1
                )
            )
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(
                longArrayOf(0, 400, 200, 400),
                -1
            )
        }
    }

    // ==========================================
    // שחרור משאבים
    // ==========================================

    fun release() {
        tts?.stop()
        tts?.shutdown()
        tts = null
        ttsReady = false
        ttsLanguageSupported = false
    }
}

/** Builds a reviewable Kal-Kav dial URI. Commas are dialer pauses; %23 encodes '#'. */
object KalKavDialSequence {
    fun buildTelUri(stopNumber: String, lineNumber: String): String? {
        val stop = stopNumber.filter(Char::isDigit).take(6)
        val line = lineNumber.filter(Char::isDigit).take(4)
        if (stop.isEmpty() || line.isEmpty()) return null
        return "tel:1700707050,,1,,$stop%23,,$line"
    }
}

// ==========================================
// סורק NFC לרב-קו
// ==========================================

object RavKavScanner {
    // Rav-Kav Calypso application identifier used by the open Rav-Kav reader ecosystem.
    private val RAVKAV_AID = byteArrayOf(
        0x63, 0x64, 0x63, 0x00, 0x00, 0x00, 0x00, 0x32, 0x32, 0x31
    )

    /** Builds a read-only ISO 7816 SELECT-by-AID command. */
    internal fun buildSelectAidCommand(): ByteArray = byteArrayOf(
        0x00, 0xA4.toByte(), 0x04, 0x00, RAVKAV_AID.size.toByte()
    ) + RAVKAV_AID + byteArrayOf(0x00)

    /** Selects the Rav-Kav Calypso application over Android ISO-DEP. No balance is fabricated. */
    fun scan(tag: Tag, language: String = "iw"): Result<RavKavInfo> {
        val isoDep = IsoDep.get(tag)
            ?: return Result.failure(Exception(tr(language, "הכרטיס שזוהה אינו מציג ממשק ISO-DEP/Calypso.", "The detected card does not expose an ISO-DEP/Calypso interface.", "La carte détectée ne présente pas d’interface ISO-DEP/Calypso.", "La tarjeta detectada no ofrece una interfaz ISO-DEP/Calypso.")))
        return try {
            isoDep.timeout = 7000
            isoDep.connect()
            val response = isoDep.transceive(buildSelectAidCommand())
            if (response.size < 2) {
                Result.failure(Exception(tr(language, "הכרטיס החזיר תגובה לא מלאה לבחירת יישום Calypso.", "The card returned an incomplete response when selecting the Calypso application.", "La carte a renvoyé une réponse incomplète lors de la sélection de l’application Calypso.", "La tarjeta devolvió una respuesta incompleta al seleccionar la aplicación Calypso.")))
            } else {
                val sw1 = response[response.size - 2].toInt() and 0xFF
                val sw2 = response[response.size - 1].toInt() and 0xFF
                val statusWord = "%02X%02X".format(sw1, sw2)
                if (sw1 == 0x90 && sw2 == 0x00) {
                    Result.success(
                        RavKavInfo(
                            cardNumber = null,
                            balanceShekels = null,
                            profileName = tr(language, "יישום רב־קו Calypso זוהה", "Rav-Kav Calypso application detected", "Application Calypso Rav-Kav détectée", "Aplicación Calypso de Rav-Kav detectada"),
                            applicationSelected = true,
                            protocolName = "ISO-DEP / ISO 7816",
                            statusWord = statusWord
                        )
                    )
                } else {
                    Result.failure(Exception(tr(language, "הכרטיס ענה, אך בחירת יישום רב־קו לא אושרה (SW=$statusWord).", "The card responded, but selection of the Rav-Kav application was not accepted (SW=$statusWord).", "La carte a répondu, mais la sélection de l’application Rav-Kav a été refusée (SW=$statusWord).", "La tarjeta respondió, pero no se aceptó la selección de la aplicación Rav-Kav (SW=$statusWord).")))
                }
            }
        } catch (error: Exception) {
            Result.failure(Exception(tr(language, "קריאת NFC נכשלה: ${error.localizedMessage ?: "שגיאת תקשורת"}", "NFC read failed: ${error.localizedMessage ?: "communication error"}", "Échec de la lecture NFC : ${error.localizedMessage ?: "erreur de communication"}", "Falló la lectura NFC: ${error.localizedMessage ?: "error de comunicación"}")))
        } finally {
            runCatching { isoDep.close() }
        }
    }
}
