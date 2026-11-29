package org.aionlink.open

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.InstallSourceInfo
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings

/**
 * Accessibility and notification access for an app installed from an APK file. Since Android 13 those switches stay
 * greyed out ("Ajuste restringido") until the owner allows restricted settings in the app's info screen; nothing an
 * app can or should bypass, so this only explains it and opens each screen directly instead of a long list.
 */
object SpecialAccess {
    enum class Kind(val title: String) { ACCESSIBILITY("Táctil del coche (accesibilidad)"), NOTIFICATIONS("Acceso a notificaciones") }

    /** True when Android 13+ applies "restricted settings": installed from a downloaded or local APK file. */
    fun restricted(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
        val info: InstallSourceInfo = try { context.packageManager.getInstallSourceInfo(context.packageName) }
            catch (_: Exception) { return true }
        return when (info.packageSource) {
            PackageInstaller.PACKAGE_SOURCE_DOWNLOADED_FILE, PackageInstaller.PACKAGE_SOURCE_LOCAL_FILE -> true
            // Android restricts only downloaded or local APK files; store, ADB and other sources are not restricted.
            else -> false
        }
    }

    /** The app's own info screen, where ⋮ → "Permitir ajustes restringidos" lives. */
    fun appInfo(context: Context) = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))

    /** The switch for this app itself where Android supports it, otherwise the general list. */
    fun target(context: Context, kind: Kind): Intent {
        if (kind == Kind.ACCESSIBILITY) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            val intent = Intent("android.settings.ACCESSIBILITY_DETAILS_SETTINGS")
            intent.putExtra(Intent.EXTRA_COMPONENT_NAME, ComponentName(context, TouchInjectionService::class.java).flattenToString())
            return intent
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
        val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
        intent.putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, ComponentName(context, CarInfoListener::class.java).flattenToString())
        return intent
    }

    /** Opens [intent], falling back to [fallback] when the phone's Settings app lacks that screen. */
    fun open(context: Context, intent: Intent, fallback: Intent) {
        try { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        catch (_: RuntimeException) {
            try { context.startActivity(fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: RuntimeException) { }
        }
    }

    fun openTarget(context: Context, kind: Kind) = open(context, target(context, kind),
        Intent(if (kind == Kind.ACCESSIBILITY) Settings.ACTION_ACCESSIBILITY_SETTINGS else Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))

    /** Per-brand wording of the hidden menu entry, shown in the guide. */
    fun brandHint(): String = when (Build.MANUFACTURER.lowercase()) {
        "samsung" -> "En Samsung: menú ⋮ (arriba a la derecha) → «Permitir ajustes restringidos»."
        "xiaomi", "redmi", "poco" -> "En Xiaomi/Redmi/POCO: menú ⋮ o «Más» → «Permitir ajustes restringidos». Si no aparece, primero intenta activar el interruptor una vez para que Android lo muestre."
        "google" -> "En Pixel: menú ⋮ (arriba a la derecha) → «Permitir ajustes restringidos»."
        else -> "Busca el menú ⋮ (arriba a la derecha) → «Permitir ajustes restringidos»."
    }
}
