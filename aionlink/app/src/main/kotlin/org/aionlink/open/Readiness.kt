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

        add(SetupItem(context.getString(R.string.sonda_bluetooth_and_nearby_devices), context.getString(R.string.sonda_allows_the_app_to_find_the_car),
            linkPermissions, context.getString(R.string.sonda_allow), { requestLinkPermissions() }))

        val bluetooth = context.getSystemService(BluetoothManager::class.java)?.adapter
        add(SetupItem(context.getString(R.string.sonda_bluetooth_is_on), if (bluetooth == null) context.getString(R.string.sonda_this_phone_does_not_support_bluetooth) else context.getString(R.string.sonda_aionsonda_finds_the_car_over_bluetooth),
            bluetooth?.isEnabled == true, context.getString(R.string.sonda_turn_on), { open(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }))

        val wifi = context.applicationContext.getSystemService(WifiManager::class.java)
        add(SetupItem(context.getString(R.string.sonda_wi_fi_is_on), context.getString(R.string.sonda_video_uses_wi_fi_direct_leave_wi),
            wifi?.isWifiEnabled == true, context.getString(R.string.sonda_turn_on), { open(Intent(Settings.Panel.ACTION_WIFI)) }))

        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.S_V2) {
            val location = context.getSystemService(LocationManager::class.java)
            add(SetupItem(context.getString(R.string.sonda_location_is_on), context.getString(R.string.sonda_bluetooth_discovery_on_android_requires_location),
                location?.isLocationEnabled == true, context.getString(R.string.sonda_readiness_enable), { open(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }))
        }

        if (carMode && androidAuto) {
            add(SetupItem(context.getString(R.string.sonda_android_auto_installed), context.getString(R.string.sonda_required_to_display_android_auto_in_the),
                installed(context, ANDROID_AUTO), context.getString(R.string.sonda_install), {
                open(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$ANDROID_AUTO")))
            }))
            add(SetupItem(context.getString(R.string.sonda_notification_access), context.getString(R.string.sonda_detects_the_android_auto_server_and_shows),
                CarInfoListener.granted(context), context.getString(R.string.sonda_allow), { actions.special(SpecialAccess.Kind.NOTIFICATIONS) }))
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
        add(SetupItem(context.getString(R.string.sonda_car_touchscreen), when {
                touchEnabled && !touchRunning -> context.getString(R.string.sonda_android_stopped_the_service_turn_it_off)
                carMode && androidAuto -> context.getString(R.string.sonda_optional_for_android_auto_for_other_modes)
                else -> context.getString(R.string.sonda_enable_aionsonda_car_touchscreen_in_accessibility_to)
            }, touchRunning, if (touchEnabled) context.getString(R.string.sonda_enable_again) else context.getString(R.string.sonda_readiness_enable),
            { actions.special(SpecialAccess.Kind.ACCESSIBILITY) }, required = !(carMode && androidAuto)))

        if (carMode && !androidAuto) add(SetupItem(context.getString(R.string.sonda_music_and_navigation), context.getString(R.string.sonda_notification_access_shows_the_current_song_and),
            CarInfoListener.granted(context), context.getString(R.string.sonda_allow), { actions.special(SpecialAccess.Kind.NOTIFICATIONS) }, required = false))

        if (Build.VERSION.SDK_INT >= 33) {
            val granted = context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            add(SetupItem(context.getString(R.string.sonda_notifications), context.getString(R.string.sonda_shows_the_active_connection_and_lets_you),
                granted, context.getString(R.string.sonda_allow), { actions.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS)) }, required = false))
        }

        val power = context.getSystemService(PowerManager::class.java)
        add(SetupItem(context.getString(R.string.sonda_unrestricted_battery_use), context.getString(R.string.sonda_helps_keep_the_connection_active_with_the),
            power?.isIgnoringBatteryOptimizations(context.packageName) == true, context.getString(R.string.sonda_remove_restriction), {
                @Suppress("BatteryLife")
                val request = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}"))
                try { actions.activity.startActivity(request) } catch (_: RuntimeException) { open(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
            }, required = false))
    }

    fun installed(context: Context, name: String) = try {
        context.packageManager.getPackageInfo(name, 0); true
    } catch (_: PackageManager.NameNotFoundException) { false }
}
