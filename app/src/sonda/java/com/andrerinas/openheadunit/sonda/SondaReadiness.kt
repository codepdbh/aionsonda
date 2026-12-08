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
import org.aionlink.open.R as AionStrings

/**
 * The built-in Android Auto receiver's part of AionLink's "Antes de conectar" list. In the two-app setup the Lite
 * screen showed these; in AionSonda that screen is no longer the launcher, so they are reported to AionLink.
 */
object SondaReadiness {
    private const val ANDROID_AUTO = "com.google.android.projection.gearhead"

    fun checks(context: Context): List<ReceiverHost.Check> = buildList {
        val settings = Settings(context)
        add(ReceiverHost.Check(context.getString(AionStrings.string.sonda_receiver_safety_title),
            context.getString(AionStrings.string.sonda_receiver_safety_detail),
            settings.hasAcceptedDisclaimer, required = true, actionLabel = context.getString(AionStrings.string.sonda_receiver_safety_read)) { actions ->
            AlertDialog.Builder(actions.activity)
                .setTitle(R.string.disclaimer_header)
                .setMessage(HtmlCompat.fromHtml(context.getString(R.string.disclaimer_text), HtmlCompat.FROM_HTML_MODE_COMPACT))
                .setPositiveButton(R.string.disclaimer_accept) { _, _ -> settings.hasAcceptedDisclaimer = true; actions.refresh() }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        })

        val missing = AppPermissions.missingNormalPermissions(context)
        add(ReceiverHost.Check(context.getString(AionStrings.string.sonda_receiver_permissions),
            if (missing.isEmpty()) context.getString(AionStrings.string.sonda_receiver_permissions_granted)
            else context.getString(AionStrings.string.sonda_receiver_permissions_missing,
                missing.map { describe(context, it) }.distinct().joinToString(", ")),
            missing.isEmpty(), required = false, actionLabel = context.getString(AionStrings.string.sonda_allow)) { actions ->
            actions.requestPermissions(missing.toTypedArray())
        })

        val server = serverOn()
        add(ReceiverHost.Check(context.getString(AionStrings.string.sonda_receiver_server),
            context.getString(when (server) {
                false -> if (stuckNow()) AionStrings.string.sonda_receiver_stuck else AionStrings.string.sonda_receiver_off
                true -> AionStrings.string.sonda_receiver_on
                null -> AionStrings.string.sonda_receiver_unknown
            }), server != false, required = true, actionLabel = context.getString(AionStrings.string.sonda_open_aa)) { actions -> openAndroidAuto(actions.activity) }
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

    private fun describe(context: Context, permission: String) = context.getString(when (permission) {
        Manifest.permission.RECORD_AUDIO -> AionStrings.string.sonda_receiver_mic
        Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION -> AionStrings.string.sonda_receiver_location
        Manifest.permission.POST_NOTIFICATIONS -> AionStrings.string.sonda_receiver_notifications
        Manifest.permission.WRITE_EXTERNAL_STORAGE -> AionStrings.string.sonda_receiver_storage
        else -> AionStrings.string.sonda_receiver_bluetooth
    })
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
