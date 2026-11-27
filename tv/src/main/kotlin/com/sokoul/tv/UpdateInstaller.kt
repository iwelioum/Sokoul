package com.sokoul.tv

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.util.Log
import java.io.File
import java.security.MessageDigest

/**
 * Hands a verified update to Android (openspec/changes/updates-and-recovery D4). The manifest's signature and the
 * file's SHA-256 are checked before this; here the APK must be this app, newer, and signed by the same certificate as
 * the installed one, or nothing is installed. Android then installs it, asking first unless Sokoul is already its own
 * installer (forced-updates D5).
 */
object UpdateInstaller {
    enum class Outcome { Started, NeedsPermission, WrongSigner, NotNewer, Failed }

    /** The action of the intent Android's installer sends back to MainActivity. */
    const val ACTION_STATUS = "com.sokoul.tv.UPDATE_STATUS"

    /** MainActivity's part: Android asks the person to confirm (the first update after an install by adb or file). */
    fun onStatus(activity: android.app.Activity, intent: Intent): Boolean {
        if (intent.action != ACTION_STATUS) return false
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                else intent.getParcelableExtra(Intent.EXTRA_INTENT)
                confirm?.let { activity.startActivity(it) }
            }
            PackageInstaller.STATUS_SUCCESS -> Log.i("SokoulUpdate", "installed")
            else -> Log.w("SokoulUpdate", "install refused: ${intent.getIntExtra(PackageInstaller.EXTRA_STATUS, -1)}")
        }
        return true
    }

    fun install(context: Context, apk: File): Outcome = try {
        val pm = context.packageManager
        val archive = archiveInfo(pm, apk) ?: return Outcome.Failed
        val installed = installedInfo(pm, context.packageName)
        when {
            archive.packageName != context.packageName -> Outcome.WrongSigner
            signers(archive).isEmpty() || signers(archive) != signers(installed) -> Outcome.WrongSigner
            versionOf(archive) <= versionOf(installed) -> Outcome.NotNewer
            Build.VERSION.SDK_INT >= 26 && !pm.canRequestPackageInstalls() -> {
                // Android asks once whether Sokoul may install apps: its own settings page, then a second try.
                context.startActivity(
                    Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
                Outcome.NeedsPermission
            }
            else -> { commit(context, apk); Outcome.Started }
        }
    } catch (e: Exception) {
        Log.w("SokoulUpdate", "install failed: ${e.javaClass.simpleName}")
        Outcome.Failed
    }

    private fun commit(context: Context, apk: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            // forced-updates D5: once Sokoul installed itself (installer of record), Android 12+ updates it without a
            // dialog; the first update, after an install by adb or a file, still asks once.
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            // Android 14+: other installers then need the person's consent to replace it.
            if (Build.VERSION.SDK_INT >= 34) setRequestUpdateOwnership(true)
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("sokoul.apk", 0, apk.length()).use { out ->
                apk.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            // Android's answer opens Sokoul itself (forced-updates): after the install the new version starts, sent by
            // the system, which Android 14 allows where the app's own start from the background is refused. A request
            // to confirm arrives the same way and is shown by MainActivity.
            val status = Intent(context, MainActivity::class.java).setAction(ACTION_STATUS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val pending = if (Build.VERSION.SDK_INT >= 34) {
                val options = android.app.ActivityOptions.makeBasic()
                    .setPendingIntentCreatorBackgroundActivityStartMode(android.app.ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
                PendingIntent.getActivity(context, id, status, flags, options.toBundle())
            } else {
                PendingIntent.getActivity(context, id, status, flags)
            }
            session.commit(pending.intentSender)
        }
    }

    @Suppress("DEPRECATION")
    private fun archiveInfo(pm: PackageManager, apk: File): PackageInfo? {
        val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        return pm.getPackageArchiveInfo(apk.path, flags)
    }

    @Suppress("DEPRECATION")
    private fun installedInfo(pm: PackageManager, name: String): PackageInfo =
        pm.getPackageInfo(name, if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES)

    @Suppress("DEPRECATION")
    private fun signers(info: PackageInfo): Set<String> {
        val list = if (Build.VERSION.SDK_INT >= 28) info.signingInfo?.apkContentsSigners else info.signatures
        return list.orEmpty().map { sig -> MessageDigest.getInstance("SHA-256").digest(sig.toByteArray()).joinToString("") { "%02x".format(it) } }.toSet()
    }

    @Suppress("DEPRECATION")
    private fun versionOf(info: PackageInfo): Long = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
}

/** Android's answer to the install session: it may ask the person to confirm, which opens its own screen. */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                else intent.getParcelableExtra(Intent.EXTRA_INTENT)
                confirm?.let { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
            PackageInstaller.STATUS_SUCCESS -> Log.i("SokoulUpdate", "installed")
            else -> Log.w("SokoulUpdate", "install refused: ${intent.getIntExtra(PackageInstaller.EXTRA_STATUS, -1)}")
        }
    }
}

/** Sokoul was just replaced by its new version: open it again, as the update screen promised. */
class UpdatedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val launch = context.packageManager.getLeanbackLaunchIntentForPackage(context.packageName)
            ?: context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return
        // Android may refuse a start from the background; the person then opens Sokoul from the home screen.
        runCatching { context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .onFailure { Log.i("SokoulUpdate", "reopen refused: ${it.javaClass.simpleName}") }
    }
}
