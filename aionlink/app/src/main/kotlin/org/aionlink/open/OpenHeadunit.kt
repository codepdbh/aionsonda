package org.aionlink.open

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager

/**
 * Talks to the Android Auto receiver built into this same app (AionSonda, flavor "sonda": el receptor Android Auto's code,
 * AGPL-3.0). Self mode starts through its documented automation broadcast (headunit.andrerinas.com/guides/automation),
 * now addressed to this package; video, touch and sound go through its surface bridge service, bound in-process.
 * AionLink handles none of Android Auto's authentication.
 */
object OpenHeadunit {
    /** The receiver is this app itself. */
    fun packageName(context: Context): String = context.packageName

    /** For diagnostics. */
    fun label(context: Context): String = "receptor Android Auto integrado"

    private const val RECEIVER = "com.andrerinas.openheadunit.automation.AutomationReceiver"
    private const val PROJECTION_ACTIVITY = "com.andrerinas.openheadunit.aap.AapProjectionActivity"
    private const val ACTION_SELF_MODE = "com.andrerinas.openheadunit.ACTION_START_SELF_MODE"
    private const val ACTION_DISCONNECT = "com.andrerinas.openheadunit.ACTION_DISCONNECT"

    /** Always true: the receiver ships inside this app. Kept so call sites read the same as before. */
    @Suppress("UNUSED_PARAMETER")
    fun installed(context: Context): Boolean = true

    private fun selfModeBroadcast(context: Context, noUi: Boolean) =
        context.sendBroadcast(Intent(ACTION_SELF_MODE).setComponent(ComponentName(packageName(context), RECEIVER)).putExtra("no_ui", noUi))

    fun requestSelfModeWithoutUi(context: Context) = selfModeBroadcast(context, noUi = true)

    /** Mirror mode: returns a diagnostic line without any Android Auto content. */
    fun startSelfMode(context: Context): String {
        if (!installed(context)) return "receptor Android Auto no disponible"
        val launch = context.packageManager.getLaunchIntentForPackage(packageName(context))
            ?: return "el receptor Android Auto instalada, sin actividad principal"
        // Bring the receiver UI to the front first so Android Auto has a visible, landscape surface to mirror.
        context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        selfModeBroadcast(context, noUi = false)
        return "el receptor Android Auto abierto y self mode solicitado (broadcast documentado); Android Auto lo gestiona el receptor Android Auto"
    }

    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private var generation = 0
    private var initiatedSession = false

    /** Refuse a denied launch before sending any command to the separately installed receiver. */
    fun startOnDisplay(context: Context, displayId: Int, report: (String) -> Unit, onLaunched: () -> Unit = {}) {
        if (!installed(context)) { report("receptor Android Auto no disponible"); return }
        if (!context.packageManager.hasSystemFeature(PackageManager.FEATURE_ACTIVITIES_ON_SECONDARY_DISPLAYS)) {
            report("Android no admite actividades en pantallas secundarias"); return
        }
        val intent = projectionIntent(context)
        val allowed = try {
            context.getSystemService(android.app.ActivityManager::class.java)
                .isActivityStartAllowedOnDisplay(context, displayId, intent)
        } catch (error: RuntimeException) {
            report("No se pudo comprobar el acceso a la pantalla: ${error.javaClass.simpleName}"); return
        }
        if (!allowed) {
            report("Android no autoriza esta actividad en la pantalla virtual; no se inició ni detuvo el receptor Android Auto")
            return
        }
        val attempt = ++generation
        initiatedSession = true
        context.sendBroadcast(Intent(ACTION_STOP_SERVICE).setComponent(ComponentName(packageName(context), RECEIVER)))
        handler.postDelayed({
            if (attempt == generation) {
                selfModeBroadcast(context, noUi = true)
                handler.postDelayed({
                    if (attempt == generation) {
                        val shown = showOnDisplay(context, displayId)
                        report("$shown; self mode solicitado sin interfaz propia")
                        if (shown.startsWith("SOLICITADO")) handler.postDelayed({
                            if (attempt == generation) onLaunched()
                        }, PLACEHOLDER_HOLD_MS)
                    }
                }, LAUNCH_AFTER_SELF_MODE_MS)
            }
        }, STOP_SETTLE_MS)
    }

    private fun projectionIntent(context: Context) = Intent().setComponent(ComponentName(packageName(context), PROJECTION_ACTIVITY))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    private const val ACTION_STOP_SERVICE = "com.andrerinas.openheadunit.ACTION_STOP_SERVICE"
    /** Time for a previous Open Headunit session and its activity to finish before starting a new one. */
    private const val STOP_SETTLE_MS = 2000L
    /** Measured window: at 0 ms the activity closes (no session yet); at ~1 s Open Headunit has opened its own task. */
    private const val LAUNCH_AFTER_SELF_MODE_MS = 300L
    /** Keep AionLink's placeholder until Open Headunit's window exists, then remove it so it does not cover it. */
    private const val PLACEHOLDER_HOLD_MS = 1500L

    /** Requires a visible AionLink activity (Android limits background starts) and an embeddable activity. */
    fun showOnDisplay(context: Context, displayId: Int): String {
        if (!installed(context)) return "receptor Android Auto no disponible"
        val intent = projectionIntent(context)
        if (!context.packageManager.hasSystemFeature(PackageManager.FEATURE_ACTIVITIES_ON_SECONDARY_DISPLAYS))
            return "Android no admite actividades en pantallas secundarias"
        return try {
            context.startActivity(intent, android.app.ActivityOptions.makeBasic().setLaunchDisplayId(displayId).toBundle())
            "SOLICITADO: Android recibió la petición; la imagen aún no está verificada"
        } catch (error: RuntimeException) {
            "No se pudo abrir el receptor Android Auto en pantalla virtual: ${error.javaClass.simpleName}" +
                if (!CarDisplayHostActivity.present) " (la anfitriona de AionLink no está en la pantalla)" else ""
        }
    }

    /**
     * Ends display mode: stops Open Headunit (its activities finish) and removes AionLink's host, so nothing is moved
     * onto the phone screen when the virtual display is released.
     */
    fun stopOnDisplay(context: Context) {
        ++generation
        if (initiatedSession && installed(context)) context.sendBroadcast(Intent(ACTION_STOP_SERVICE).setComponent(ComponentName(packageName(context), RECEIVER)))
        initiatedSession = false
        CarDisplayHostActivity.finishCurrent()
    }

    /**
     * Ends the receiver's Android Auto session at once (its notification, Android Auto projection and car mode go
     * away). Used when the car session ends: every car connection starts a new session, so waiting is pointless.
     */
    fun stopSession(context: Context) {
        context.sendBroadcast(Intent(ACTION_STOP_SERVICE).setComponent(ComponentName(packageName(context), RECEIVER)))
    }

    fun disconnect(context: Context) {
        if (installed(context)) context.sendBroadcast(Intent(ACTION_DISCONNECT).setComponent(ComponentName(packageName(context), RECEIVER)))
    }
}
