package org.aionlink.open

import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * First use of Android Auto on a phone. Until Android Auto has been opened once, its developer mode switched on and
 * its head unit server started, a car session gets no picture: Android Auto waits on the phone for consent screens
 * nobody sees, and the car closes the link after a few seconds. These steps are done once, with the phone in hand,
 * and the last one runs Android Auto here (local test) so any remaining prompt is answered before driving off.
 */
object AndroidAutoOnboarding {
    enum class Step { INSTALL, OPEN, DEVELOPER, SERVER, TEST }

    class StepState(val step: Step, val title: String, val detail: String, val done: Boolean, val auto: Boolean)

    private const val PREFS = "aa-onboarding"
    private const val VERIFIED_AT = "verified_at"

    fun verified(context: Context) = prefs(context).getLong(VERIFIED_AT, 0L) > 0L

    fun markVerified(context: Context) = prefs(context).edit().putLong(VERIFIED_AT, System.currentTimeMillis()).apply()

    fun confirm(context: Context, step: Step) = prefs(context).edit().putBoolean(step.name, true).apply()

    /** Shows the assistant again (advanced options), for example on a new phone or after reinstalling Android Auto. */
    fun reset(context: Context) = prefs(context).edit().clear().apply()

    fun steps(context: Context): List<StepState> {
        val p = prefs(context)
        val installed = PhoneReadiness.installed(context, PhoneReadiness.ANDROID_AUTO)
        val verified = verified(context)
        val server = ReceiverHost.serverReached?.invoke()
        return listOf(
            StepState(Step.INSTALL, "Instala o actualiza Android Auto", "Desde Play Store. Se detecta automáticamente",
                installed, auto = true),
            StepState(Step.OPEN, "Ábrelo una vez y acepta sus pantallas",
                "Condiciones, permisos y avisos de Android Auto. Hasta que no se aceptan, el coche no recibe imagen",
                verified || p.getBoolean(Step.OPEN.name, false), auto = false),
            StepState(Step.DEVELOPER, "Activa su modo desarrollador",
                "En los ajustes de Android Auto baja hasta «Versión» y tócala 10 veces; acepta el aviso",
                verified || p.getBoolean(Step.DEVELOPER.name, false), auto = false),
            StepState(Step.SERVER, "Enciende el servidor de unidad principal",
                if (server == false) "Estaba apagado en el último intento: menú ⋮ → «Iniciar servidor unidad princ.»"
                else "Menú ⋮ de Android Auto → «Iniciar servidor unidad princ.». Se apaga al reiniciar el teléfono o actualizar Android Auto",
                server == true || (server == null && (verified || p.getBoolean(Step.SERVER.name, false))), auto = server != null),
            StepState(Step.TEST, "Pruébalo en el teléfono",
                "Arranca Android Auto aquí. Si pide permisos o muestra avisos en el teléfono, acéptalos. Termina solo cuando llega imagen",
                verified, auto = true),
        )
    }

    /** Android Auto's settings screen (developer mode, head unit server); many phones have no launcher icon for it. */
    fun openAndroidAuto(context: Context) {
        val aa = PhoneReadiness.ANDROID_AUTO
        val settings = Intent().setClassName(aa, "$aa.companion.settings.DefaultSettingsActivity")
        val intent = if (settings.resolveActivity(context.packageManager) != null) settings
            else context.packageManager.getLaunchIntentForPackage(aa)
            ?: Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$aa"))
        try { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: RuntimeException) { }
    }

    fun openStore(context: Context) = try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=${PhoneReadiness.ANDROID_AUTO}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: RuntimeException) { }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
