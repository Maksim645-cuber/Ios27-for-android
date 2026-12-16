package com.ios27.appstore

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.content.pm.PackageInstaller
import java.io.File

class StoreInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val message = if (status == PackageInstaller.STATUS_SUCCESS) "Install complete" else intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "Install failed ($status)"
        context.sendBroadcast(Intent(ACTION_RESULT).setPackage(context.packageName).putExtra("status", status).putExtra("message", message))
    }
    companion object { const val ACTION_RESULT = "com.ios27.appstore.INSTALL_RESULT" }
}

class StoreInstaller(private val context: Context) {
    fun install(packageName: String, apk: File): Int {
        require(apk.isFile && apk.length() > 0) { "Downloaded APK is missing" }
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(packageName); setSize(apk.length()); setInstallReason(PackageInstaller.SessionParams.INSTALL_REASON_USER)
        }
        val id = installer.createSession(params)
        try { installer.openSession(id).use { session ->
            apk.inputStream().use { input -> session.openWrite("base.apk", 0, apk.length()).use { output -> input.copyTo(output); session.fsync(output) } }
            val callback = Intent(context, StoreInstallReceiver::class.java).setAction(StoreInstallReceiver.ACTION_RESULT)
            val pending = PendingIntent.getBroadcast(context, id, callback, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
            session.commit(pending.intentSender)
        } } catch (t: Throwable) { installer.abandonSession(id); throw t }
        return id
    }
}
