package org.aionlink.open

import android.Manifest
import android.app.Activity
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings

/** What an action button may do: open a screen, ask for permissions, or redraw the list after a dialog. */
class ReadinessActions(val activity: Activity, val requestPermissions: (Array<String>) -> Unit, val refresh: () -> Unit,
                       /** Accessibility or notification access: direct switch, or the restricted-settings guide first. */
                       val special: (SpecialAccess.Kind) -> Unit = { SpecialAccess.openTarget(activity, it) })

/**
 * Checks contributed by the app that hosts AionLink (AionSonda: the built-in Android Auto receiver), registered at
 * startup. AionLink cannot see the receiver's own settings, so the host reports them here.
 */
object ReceiverHost {
    class Check(val title: String, val detail: String, val done: Boolean, val required: Boolean,
                val actionLabel: String?, val onAction: ((ReadinessActions) -> Unit)?)

    @Volatile var checks: ((Context) -> List<Check>)? = null

    /** Last head unit server result: true reached, false refused (off), null not tried since the app started. */
    @Volatile var serverReached: (() -> Boolean?)? = null
}

/**
 * Everything the phone must have switched on or granted before connecting, each with the screen that fixes it.
 * Required items block "Listo para conectar"; recommended ones only show a reminder.
 */
object PhoneReadiness {
    const val ANDROID_AUTO = "com.google.android.projection.gearhead"

    fun items(context: Context, actions: ReadinessActions, carMode: Boolean, androidAuto: Boolean,
              linkPermissions: Boolean, requestLinkPermissions: () -> Unit): List<SetupItem> = buildList {
        fun open(intent: Intent) = try {
            actions.activity.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: RuntimeException) {
            actions.activity.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }

        add(SetupItem("Bluetooth y dispositivos cercanos", "Permiso para encontrar el coche y crear su red Wi-Fi Direct",
            linkPermissions, "Permitir", { requestLinkPermissions() }))

        val bluetooth = context.getSystemService(BluetoothManager::class.java)?.adapter
        add(SetupItem("Bluetooth encendido", if (bluetooth == null) "Este teléfono no tiene Bluetooth" else "El coche se encuentra por Bluetooth",
            bluetooth?.isEnabled == true, "Encender", { open(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }))

        val wifi = context.applicationContext.getSystemService(WifiManager::class.java)
        add(SetupItem("Wi-Fi encendido", "La imagen viaja por Wi-Fi Direct; no hace falta conectarse a ninguna red",
            wifi?.isWifiEnabled == true, "Encender", { open(Intent(Settings.Panel.ACTION_WIFI)) }))

        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.S_V2) {
            val location = context.getSystemService(LocationManager::class.java)
            add(SetupItem("Ubicación activada", "En Android 10 a 12 la búsqueda Bluetooth necesita la ubicación encendida",
                location?.isLocationEnabled == true, "Activar", { open(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }))
        }

        if (carMode && androidAuto) {
            add(SetupItem("Android Auto instalado", "Necesario para mostrar Android Auto en el coche",
                installed(context, ANDROID_AUTO), "Instalar", {
                open(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$ANDROID_AUTO")))
            }))
            add(SetupItem("Acceso a notificaciones", "Para saber si el servidor de Android Auto está encendido (y mostrar música y ruta)",
                CarInfoListener.granted(context), "Permitir", { actions.special(SpecialAccess.Kind.NOTIFICATIONS) }))
            ReceiverHost.checks?.invoke(context)?.forEach { check ->
                add(SetupItem(check.title, check.detail, check.done, check.actionLabel,
                    check.onAction?.let { act -> { act(actions) } }, check.required))
            }
        }

        // Touch in Android Auto travels through the bridge; accessibility is only needed for the other modes.
        // Switched on in Settings but not running means Android stopped it (for example after an app update) and only
        // switching it off and on again brings it back.
        val touchEnabled = (Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: "")
            .split(':').any { it.equals("${context.packageName}/${TouchInjectionService::class.java.name}", ignoreCase = true) }
        val touchRunning = TouchInjectionService.instance != null
        add(SetupItem("Táctil del coche", when {
                touchEnabled && !touchRunning -> "Activado pero detenido por Android (pasa al actualizar la app): desactívalo y vuelve a activarlo en Accesibilidad"
                carMode && androidAuto -> "Opcional con Android Auto. Para los otros modos: Accesibilidad → «AionSonda: táctil del coche»"
                else -> "Accesibilidad → «AionSonda: táctil del coche», para tocar la pantalla del coche"
            }, touchRunning, if (touchEnabled) "Reactivar" else "Activar",
            { actions.special(SpecialAccess.Kind.ACCESSIBILITY) }, required = !(carMode && androidAuto)))

        if (carMode && !androidAuto) add(SetupItem("Música y navegación", "Acceso a notificaciones para mostrar la canción y la ruta en el panel",
            CarInfoListener.granted(context), "Permitir", { actions.special(SpecialAccess.Kind.NOTIFICATIONS) }, required = false))

        if (Build.VERSION.SDK_INT >= 33) {
            val granted = context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            add(SetupItem("Notificaciones", "Muestra que la conexión sigue activa y permite detenerla",
                granted, "Permitir", { actions.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS)) }, required = false))
        }

        val power = context.getSystemService(PowerManager::class.java)
        add(SetupItem("Sin restricción de batería", "Evita que el teléfono corte la conexión con la pantalla apagada (importante en Xiaomi/Redmi)",
            power?.isIgnoringBatteryOptimizations(context.packageName) == true, "Quitar", {
                @Suppress("BatteryLife")
                val request = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}"))
                try { actions.activity.startActivity(request) } catch (_: RuntimeException) { open(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
            }, required = false))
    }

    fun installed(context: Context, name: String) = try {
        context.packageManager.getPackageInfo(name, 0); true
    } catch (_: PackageManager.NameNotFoundException) { false }
}
