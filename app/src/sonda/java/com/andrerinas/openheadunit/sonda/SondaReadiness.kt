package com.andrerinas.openheadunit.sonda

import android.Manifest
import android.app.AlertDialog
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import androidx.core.text.HtmlCompat
import com.andrerinas.openheadunit.R
import com.andrerinas.openheadunit.connection.self.HeadunitServerStatus
import com.andrerinas.openheadunit.utils.AppPermissions
import com.andrerinas.openheadunit.utils.Settings
import org.aionlink.open.CarInfoListener
import org.aionlink.open.ReceiverHost

/**
 * The built-in Android Auto receiver's part of AionLink's "Antes de conectar" list. In the two-app setup the Lite
 * screen showed these; in AionSonda that screen is no longer the launcher, so they are reported to AionLink.
 */
object SondaReadiness {
    private const val ANDROID_AUTO = "com.google.android.projection.gearhead"

    fun checks(context: Context): List<ReceiverHost.Check> = buildList {
        val settings = Settings(context)
        add(ReceiverHost.Check("Aviso de seguridad de Android Auto", "Léelo y acéptalo una vez; usa Android Auto solo con el coche estacionado o de forma segura",
            settings.hasAcceptedDisclaimer, required = true, actionLabel = "Leer") { actions ->
            AlertDialog.Builder(actions.activity)
                .setTitle(R.string.disclaimer_header)
                .setMessage(HtmlCompat.fromHtml(context.getString(R.string.disclaimer_text), HtmlCompat.FROM_HTML_MODE_COMPACT))
                .setPositiveButton(R.string.disclaimer_accept) { _, _ -> settings.hasAcceptedDisclaimer = true; actions.refresh() }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        })

        val missing = AppPermissions.missingNormalPermissions(context)
        add(ReceiverHost.Check("Permisos de Android Auto", if (missing.isEmpty()) "Concedidos"
            else "Faltan: " + missing.map(::describe).distinct().joinToString(", ") + ". Sin ellos no funcionan la voz o el GPS",
            missing.isEmpty(), required = false, actionLabel = "Permitir") { actions -> actions.requestPermissions(missing.toTypedArray()) })

        val server = serverOn()
        add(ReceiverHost.Check("Servidor de unidad principal de Android Auto",
            when (server) {
                false -> if (stuckNow())
                    "Bloqueado: no respondió en el último intento. Android Auto → menú ⋮ → «Detener serv. unidad principal» y luego «Iniciar servidor unidad princ.»"
                else "Apagado: Android Auto → menú ⋮ → «Iniciar servidor unidad princ.». Se apaga al reiniciar el teléfono o actualizar Android Auto"
                true -> "Encendido"
                null -> "Sin acceso a notificaciones no se puede saber hasta conectar. Se apaga al reiniciar el teléfono o actualizar Android Auto"
            }, server != false, required = true, actionLabel = "Abrir Android Auto") { actions -> openAndroidAuto(actions.activity) }
        )
    }

    /**
     * Android Auto's own notification says whether the server runs (needs notification access); a later real attempt
     * that found it stuck overrides it until the server is restarted. Without notification access, the last real
     * Self Mode attempt decides. Never probed separately: a bare connection to the server leaves it stuck.
     */
    fun serverOn(): Boolean? {
        if (stuckNow()) return false
        CarInfoListener.headunitServer.value?.let { return it }
        return when {
            HeadunitServerStatus.refusedAt == 0L && HeadunitServerStatus.reachedAt == 0L -> null
            else -> !HeadunitServerStatus.off
        }
    }

    private fun stuckNow() = HeadunitServerStatus.stuck && HeadunitServerStatus.off &&
        HeadunitServerStatus.refusedAt > CarInfoListener.headunitServerSince

    fun openAndroidAuto(activity: android.app.Activity) {
        val pm = activity.packageManager
        val screen = Intent().setClassName(ANDROID_AUTO, "$ANDROID_AUTO.companion.settings.DefaultSettingsActivity")
        val intent = if (screen.resolveActivity(pm) != null) screen else pm.getLaunchIntentForPackage(ANDROID_AUTO)
        try { intent?.let { activity.startActivity(it) } } catch (_: RuntimeException) { }
    }

    private fun describe(permission: String) = when (permission) {
        Manifest.permission.RECORD_AUDIO -> "micrófono"
        Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION -> "ubicación"
        Manifest.permission.POST_NOTIFICATIONS -> "notificaciones"
        Manifest.permission.WRITE_EXTERNAL_STORAGE -> "almacenamiento"
        else -> "Bluetooth y dispositivos cercanos"
    }
}

/** Registers [SondaReadiness] with AionLink before any screen opens. Not exported; serves no data. */
class SondaReadinessProvider : ContentProvider() {
    override fun onCreate(): Boolean {
        ReceiverHost.checks = SondaReadiness::checks
        ReceiverHost.serverReached = SondaReadiness::serverOn
        return true
    }
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
}
