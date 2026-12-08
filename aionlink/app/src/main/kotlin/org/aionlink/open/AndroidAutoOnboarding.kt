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
            StepState(Step.INSTALL, context.getString(R.string.sonda_install_or_update_android_auto), context.getString(R.string.sonda_install_from_the_play_store),
                installed, auto = true),
            StepState(Step.OPEN, context.getString(R.string.sonda_open_android_auto_and_accept_its_prompts),
                context.getString(R.string.sonda_accept_android_auto_terms_permissions_and_prompts),
                verified || p.getBoolean(Step.OPEN.name, false), auto = false),
            StepState(Step.DEVELOPER, context.getString(R.string.sonda_enable_developer_mode),
                context.getString(R.string.sonda_in_android_auto_settings_tap_version_times),
                verified || p.getBoolean(Step.DEVELOPER.name, false), auto = false),
            StepState(Step.SERVER, context.getString(R.string.sonda_start_the_head_unit_server),
                if (server == false) context.getString(R.string.sonda_the_server_was_off_on_the_last)
                else context.getString(R.string.sonda_in_android_auto_tap_start_head_unit),
                server == true || (server == null && (verified || p.getBoolean(Step.SERVER.name, false))), auto = server != null),
            StepState(Step.TEST, context.getString(R.string.sonda_test_on_the_phone),
                context.getString(R.string.sonda_start_android_auto_here_and_accept_any),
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
