/*
 * Added for the Elsy Phone, 2026. Not part of Aurora Store.
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.aurora.store.elsy

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInstaller
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Bundle
import android.util.Log
import androidx.core.content.edit
import androidx.core.content.pm.PackageInfoCompat
import androidx.core.content.getSystemService
import androidx.core.graphics.drawable.toBitmap
import androidx.core.graphics.scale
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.aurora.gplayapi.PlayClient
import com.aurora.gplayapi.PlayException
import com.aurora.store.AuroraApp
import com.aurora.store.BuildConfig
import com.aurora.store.data.event.InstallerEvent
import com.aurora.store.data.helper.DownloadHelper
import com.aurora.store.data.model.DownloadStatus
import com.aurora.store.data.room.download.Download
import com.aurora.store.data.room.download.DownloadDao
import com.aurora.store.module.NoAuth
import com.aurora.store.util.CertUtil
import com.aurora.store.util.PackageUtil
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * What stands behind [ElsyAppsProvider]: which apps Elsy wants, how far each one is, and trying again
 * until it is here. The list of wanted apps lies outside the database, which an older version may drop.
 */
@Singleton
class ElsyStore @Inject constructor(
    @ApplicationContext private val context: Context,
    private val downloadDao: DownloadDao,
    private val downloadHelper: DownloadHelper,
    private val okHttpClient: OkHttpClient,
    @NoAuth private val playClient: PlayClient
) {
    companion object {
        private const val TAG = "ElsyStore"
        private const val PREFS = "elsy_store"
        private const val WANTED = "wanted"
        private const val UNAVAILABLE = "unavailable"
        private const val CHECK = "check"
        private const val UPDATE = "update"
        private const val UPDATE_FROM = "update_from_"
        private const val CATALOGUE_FAILING = "catalogue_failing_since"
        private const val LAST_UNMETERED = "last_unmetered"
        private const val WORK = "elsy-wanted"
        private const val RETRY_MINUTES = 2L
        private const val ICON_SIZE = 192
        private const val SPARE_ROOM = 300L * 1024 * 1024
        val WITHOUT_WIFI: Long = TimeUnit.DAYS.toMillis(7)

        val STATE: Uri = Uri.parse("content://${BuildConfig.APPLICATION_ID}/state")

        /** Updates run on Wi-Fi. Only a phone that has seen none for a week uses mobile data. */
        fun mayUpdate(unmetered: Boolean, now: Long, lastUnmetered: Long): Boolean =
            unmetered || now - lastUnmetered >= WITHOUT_WIFI
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val connectivity = context.getSystemService<ConnectivityManager>()!!

    @Volatile private var rows: Map<String, Download>? = null
    private val trouble = ConcurrentHashMap<String, String>()
    private val answers = ConcurrentHashMap<String, String>()
    private val fresh: MutableSet<String> = Collections.newSetFromMap(ConcurrentHashMap())
    private val removing: MutableSet<String> = Collections.newSetFromMap(ConcurrentHashMap())
    private val iconsOnTheWay: MutableSet<String> = Collections.newSetFromMap(ConcurrentHashMap())
    private val changes = Channel<Unit>(Channel.CONFLATED)

    /** Once, when the app's process starts. */
    fun start() {
        // Google or the maker may have changed their mind since
        prefs.edit { remove(UNAVAILABLE) }
        if (!prefs.contains(LAST_UNMETERED)) seen(LAST_UNMETERED)
        downloadDao.downloads().onEach { list ->
            rows = list.associateBy { it.packageName }
            changed()
        }.launchIn(scope)
        AuroraApp.events.installerEvent.onEach { event ->
            when (event) {
                is InstallerEvent.Installed -> arrived(event.packageName)
                is InstallerEvent.Uninstalled -> removing.remove(event.packageName)
                is InstallerEvent.Failed -> if (event.packageName in wanted() + names(UPDATE)) {
                    trouble[event.packageName] = why(event.packageName)
                }
            }
            changed()
        }.launchIn(scope)
        // At most one word a second, and never the last one lost
        scope.launch {
            for (change in changes) {
                context.contentResolver.notifyChange(STATE, null)
                delay(1000)
            }
        }
        if (waiting()) schedule(ExistingWorkPolicy.KEEP)
        connectivity.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            private var online = false

            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                if (isUnmetered(caps)) seen(LAST_UNMETERED)
                val now = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                // Back again: no waiting for the next try. Also once after each start
                if (now && !online && waiting()) schedule(ExistingWorkPolicy.REPLACE)
                online = now
                changed()
            }

            override fun onLost(network: Network) {
                online = false
                changed()
            }
        })
    }

    // What the door asks. Every one of these answers at once.

    fun state(): Bundle = Bundle().apply {
        val online = isOnline()
        val downloads = rows()
        putInt("version", 2)
        putBoolean("online", online)
        putParcelableArrayList(
            "apps",
            ArrayList(
                ElsyApps.offered.map { name ->
                    val state = state(name, downloads[name], online)
                    Bundle().apply {
                        putString("package", name)
                        putString("state", state.name)
                        putInt("progress", state.progress)
                        state.reason?.let { putString("reason", it) }
                        putUpdate(name, downloads[name], online)
                    }
                }
            )
        )
        // For the system updater: may this app be replaced now, and does it still reach its catalogue
        putBundle(
            "service",
            Bundle().apply {
                putInt("versionCode", BuildConfig.VERSION_CODE)
                putBoolean("busy", isBusy(downloads))
                putLong("catalogueFailingSince", prefs.getLong(CATALOGUE_FAILING, 0))
            }
        )
    }

    private fun Bundle.putUpdate(packageName: String, row: Download?, online: Boolean) {
        val update = ElsyUpdate.of(
            asked = packageName in asked(),
            answer = answers[packageName],
            status = row?.status.takeIf { packageName in names(UPDATE) && packageName !in fresh },
            progress = row?.progress ?: 0,
            online = online,
            trouble = trouble[packageName]
        ) ?: return
        putString("update", update.name)
        putInt("updateProgress", update.progress)
        update.reason?.let { putString("updateReason", it) }
        if (update.name == ElsyUpdate.NEWEST) {
            val from = prefs.getLong(UPDATE_FROM + packageName, Long.MAX_VALUE)
            putBoolean("updated", versionOf(packageName) > from)
        }
    }

    /** Is a newer version there, and with [update] get it now. Only for what came from here. */
    fun ask(packageName: String, update: Boolean): Boolean {
        if (!isOurs(packageName)) return false
        // Asked again: harmless while it is on its way
        if (packageName in names(UPDATE) && rows()[packageName]?.status in busy) return true
        Log.i(TAG, "Asked: ${if (update) "update" else "check"} $packageName")
        answers.remove(packageName)
        trouble.remove(packageName)
        prefs.edit(commit = true) { putLong(UPDATE_FROM + packageName, versionOf(packageName)) }
        fresh.add(packageName)
        put(if (update) UPDATE else CHECK, packageName, true)
        schedule(ExistingWorkPolicy.REPLACE)
        changed()
        return true
    }

    private fun answered(packageName: String, answer: String) {
        answers[packageName] = answer
        forget(packageName)
        trouble.remove(packageName)
    }

    private fun forget(packageName: String) {
        put(UPDATE, packageName, false)
        put(CHECK, packageName, false)
        fresh.remove(packageName)
    }

    fun install(packageName: String) {
        if (isInstalled(packageName)) return
        // Asked again: harmless while it is on its way, otherwise the next try starts now
        if (!want(packageName, true) && rows()[packageName]?.status in busy) return
        Log.i(TAG, "Wanted: $packageName")
        trouble.remove(packageName)
        setUnavailable(packageName, false)
        schedule(ExistingWorkPolicy.REPLACE)
        changed()
    }

    fun cancel(packageName: String) {
        want(packageName, false)
        forget(packageName)
        answers.remove(packageName)
        trouble.remove(packageName)
        scope.launch {
            if (rows()[packageName]?.status in stoppable) downloadHelper.cancelDownload(packageName)
        }
        changed()
    }

    /** Only what came through this service or this store. False: not allowed. */
    fun remove(packageName: String): Boolean {
        if (!isInstalled(packageName)) {
            cancel(packageName)
            return true
        }
        if (!isOurs(packageName)) return false
        cancel(packageName)
        removing.add(packageName)
        changed()
        val answer = Intent(context, ElsyRemovedReceiver::class.java)
            .setData(Uri.fromParts("package", packageName, null))
        context.packageManager.packageInstaller.uninstall(
            packageName,
            PendingIntent.getBroadcast(
                context,
                0,
                answer,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            ).intentSender
        )
        return true
    }

    /** PNG, or null while it is still being fetched. A change is announced when it is here. */
    fun icon(packageName: String): ByteArray? {
        if (isInstalled(packageName)) {
            return runCatching {
                png(
                    context.packageManager.getApplicationIcon(packageName)
                        .toBitmap(ICON_SIZE, ICON_SIZE)
                )
            }.getOrNull()
        }
        val file = iconFile(packageName)
        if (file.isFile) return file.readBytes()
        if (isOnline() && iconsOnTheWay.add(packageName)) {
            scope.launch {
                try {
                    fetchIcon(packageName, catalogue { it.apps.details(packageName) }.iconArtwork.url)
                    changed()
                } catch (exception: CancellationException) {
                    throw exception
                } catch (exception: Exception) {
                    Log.w(TAG, "No icon for $packageName", exception)
                } finally {
                    iconsOnTheWay.remove(packageName)
                }
            }
        }
        return null
    }

    /** The file was not its maker's. Fetching it again would bring the same one. */
    fun refused(packageName: String) {
        Log.e(TAG, "$packageName is not from its maker")
        want(packageName, false)
        setUnavailable(packageName, true)
        if (packageName in asked()) answered(packageName, ElsyUpdate.UNAVAILABLE)
        changed()
    }

    fun removed(packageName: String, status: Int) {
        if (status != PackageInstaller.STATUS_SUCCESS) Log.w(TAG, "$packageName stays: $status")
        removing.remove(packageName)
        changed()
    }

    // The work

    /** One look at everything wanted. True: something is not here yet, look again later. */
    suspend fun pass(): Boolean {
        unblock()
        makeWay()
        for (packageName in asked()) look(packageName)
        val downloads = downloadDao.downloads().first().associateBy { it.packageName }
        for (packageName in wanted()) {
            if (isInstalled(packageName)) {
                arrived(packageName)
                continue
            }
            if (downloads[packageName]?.status in busy) continue
            try {
                val app = catalogue { it.apps.details(packageName) }
                if (!hasRoom(app.size)) {
                    trouble[packageName] = ElsyState.FULL
                } else {
                    Log.i(TAG, "Getting $packageName ${app.versionCode}")
                    runCatching { fetchIcon(packageName, app.iconArtwork.url) }
                    // Cancelled while the catalogue answered
                    if (packageName in wanted()) downloadHelper.enqueueApp(app)
                }
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                Log.w(TAG, "$packageName not now", exception)
                if (isFinal(exception)) {
                    want(packageName, false)
                    setUnavailable(packageName, true)
                } else {
                    trouble[packageName] = ElsyState.RETRY
                }
            }
            changed()
        }
        return waiting()
    }

    private fun isFinal(exception: Exception) = exception is PlayException.AppNotSupported ||
        exception is PlayException.AppRemoved ||
        exception is PlayException.NotFound

    /** Somebody asked about a newer version of an app that is here. */
    private suspend fun look(packageName: String) {
        if (!isInstalled(packageName)) return forget(packageName)
        val update = packageName in names(UPDATE)
        val row = downloadDao.downloads().first().find { it.packageName == packageName }
        if (update && row?.status in busy) {
            // The automatic update of the same app may be waiting for Wi-Fi. This one must not
            if (packageName !in fresh || row?.isInstalled != true || !isOnMobileData() ||
                row.status == DownloadStatus.INSTALLING
            ) {
                fresh.remove(packageName)
                return
            }
            downloadHelper.cancelDownload(packageName)
        }
        try {
            val app = catalogue { it.apps.details(packageName) }
            when {
                app.versionCode <= versionOf(packageName) -> answered(packageName, ElsyUpdate.NEWEST)
                !update -> answered(packageName, ElsyUpdate.AVAILABLE)
                !hasRoom(app.size) -> trouble[packageName] = ElsyState.FULL
                packageName in names(UPDATE) -> {
                    Log.i(TAG, "Updating $packageName to ${app.versionCode}")
                    trouble.remove(packageName)
                    downloadHelper.enqueueAsked(app)
                }
            }
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            Log.w(TAG, "$packageName: no answer about its update", exception)
            if (isFinal(exception)) {
                answered(packageName, ElsyUpdate.UNAVAILABLE)
            } else {
                trouble[packageName] = ElsyState.RETRY
            }
        }
        fresh.remove(packageName)
        changed()
    }

    /** Aurora fetches one app at a time. An update that lost its Wi-Fi must not hold up what somebody waits for. */
    private suspend fun makeWay() {
        if (!isOnMobileData() || DownloadHelper.updatesOnAnyNetwork) return
        downloadDao.downloads().first()
            .filter { it.isInstalled && it.status in DownloadStatus.processing }
            .forEach { downloadHelper.stepAside(it) }
    }

    /**
     * Android may drop a download without a word. Its row would then say "downloading" for ever and
     * hold up all others, because Aurora fetches one app at a time.
     */
    suspend fun unblock() {
        val first = dropped()
        if (first.isEmpty()) return
        // One that was asked for a moment ago has no work yet either
        delay(5000)
        val still = dropped().associateBy { it.packageName }
        for (row in first) {
            if (still[row.packageName]?.status != row.status) continue
            Log.w(TAG, "${row.packageName} was dropped while ${row.status}")
            downloadDao.updateStatus(row.packageName, DownloadStatus.FAILED)
        }
    }

    private suspend fun dropped(): List<Download> {
        val rows = downloadDao.downloads().first()
        val dead = rows.filter { it.status in DownloadStatus.processing && !hasWork(it) }
        val running = rows.any { it.status in DownloadStatus.processing && it !in dead }
        return dead +
            rows.filter { it.status == DownloadStatus.QUEUED && !running && !hasWork(it) }
    }

    private suspend fun hasWork(row: Download) = WorkManager.getInstance(context)
        .getWorkInfosByTagFlow("${DownloadHelper.PACKAGE_NAME}:${row.packageName}").first()
        .any { !it.state.isFinished }

    /** Runs [ask] and keeps since when the catalogue has been failing while the phone was online. */
    suspend fun <T> catalogue(ask: suspend (PlayClient) -> T): T = try {
        ask(playClient).also { fine(CATALOGUE_FAILING) }
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        if (isOnline()) failing(CATALOGUE_FAILING)
        throw exception
    }

    fun mayUpdate(): Boolean {
        val caps = connectivity.getNetworkCapabilities(connectivity.activeNetwork)
        val unmetered = caps != null && isUnmetered(caps)
        if (unmetered) seen(LAST_UNMETERED)
        val now = System.currentTimeMillis()
        // A clock that was wrong once must not keep updates away for good
        if (prefs.getLong(LAST_UNMETERED, 0) > now) seen(LAST_UNMETERED)
        return mayUpdate(unmetered, now, prefs.getLong(LAST_UNMETERED, 0))
    }

    fun isOnMobileData(): Boolean {
        val caps = connectivity.getNetworkCapabilities(connectivity.activeNetwork)
        return caps != null && !isUnmetered(caps)
    }

    private fun schedule(policy: ExistingWorkPolicy) {
        val work = OneTimeWorkRequestBuilder<ElsyWorker>()
            .setConstraints(
                Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
            )
            // 2, 4, 6 ... minutes, at most five hours. Kept by Android across a restart
            .setBackoffCriteria(BackoffPolicy.LINEAR, RETRY_MINUTES, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(WORK, policy, work)
    }

    private val busy = setOf(
        DownloadStatus.QUEUED,
        DownloadStatus.PURCHASING,
        DownloadStatus.DOWNLOADING,
        DownloadStatus.VERIFYING,
        DownloadStatus.COMPLETED,
        DownloadStatus.INSTALLING
    )
    private val stoppable = busy - DownloadStatus.INSTALLING + DownloadStatus.AWAITING_INSTALL

    private fun state(packageName: String, row: Download?, online: Boolean) = ElsyState.of(
        installed = isInstalled(packageName),
        wanted = packageName in wanted(),
        removing = packageName in removing,
        unavailable = packageName in names(UNAVAILABLE),
        status = row?.status,
        progress = row?.progress ?: 0,
        online = online,
        trouble = trouble[packageName]
    )

    private fun isBusy(downloads: Map<String, Download>) =
        removing.isNotEmpty() || downloads.values.any { it.status in busy }

    /** The rows as last seen. Right after a start they are read once, with a limit on the waiting. */
    private fun rows(): Map<String, Download> = rows ?: runBlocking {
        withTimeoutOrNull(1500) { downloadDao.downloads().first().associateBy { it.packageName } }
    }.orEmpty()

    private fun arrived(packageName: String) {
        if (want(packageName, false)) Log.i(TAG, "Here: $packageName")
        if (packageName in names(UPDATE)) answered(packageName, ElsyUpdate.NEWEST)
        trouble.remove(packageName)
        iconFile(packageName).delete()
    }

    private fun why(packageName: String): String =
        if (hasRoom(rows()[packageName]?.size ?: 0)) ElsyState.RETRY else ElsyState.FULL

    /** The files and their installed copy lie side by side for a moment. */
    private fun hasRoom(size: Long) = context.filesDir.usableSpace > size * 2 + SPARE_ROOM

    private fun isInstalled(packageName: String) = PackageUtil.isInstalled(context, packageName)

    private fun isOnline(): Boolean {
        val caps = connectivity.getNetworkCapabilities(connectivity.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    private fun isUnmetered(caps: NetworkCapabilities) =
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)

    private fun changed() {
        changes.trySend(Unit)
    }

    private fun wanted() = names(WANTED)

    private fun asked() = names(UPDATE) + names(CHECK)

    private fun waiting() = wanted().isNotEmpty() || asked().isNotEmpty()

    private fun versionOf(packageName: String): Long = runCatching {
        PackageInfoCompat.getLongVersionCode(PackageUtil.getPackageInfo(context, packageName))
    }.getOrDefault(0)

    /** On the phone, not part of the system, and fetched by this store. */
    private fun isOurs(packageName: String): Boolean {
        if (!isInstalled(packageName)) return false
        val flags = PackageUtil.getPackageInfo(context, packageName).applicationInfo?.flags ?: 0
        return flags and ApplicationInfo.FLAG_SYSTEM == 0 &&
            CertUtil.isAuroraStoreApp(context, packageName)
    }

    private fun names(key: String): Set<String> =
        prefs.getStringSet(key, emptySet())!!.filter(ElsyApps::isOffered).toSet()

    /** True if this changed the list. */
    private fun want(packageName: String, on: Boolean) = put(WANTED, packageName, on)

    private fun setUnavailable(packageName: String, on: Boolean) = put(UNAVAILABLE, packageName, on)

    @Synchronized
    private fun put(key: String, packageName: String, on: Boolean): Boolean {
        val before = prefs.getStringSet(key, emptySet())!!
        val after = if (on) before + packageName else before - packageName
        // commit: a wish must outlive a phone that is switched off the next second
        if (after != before) prefs.edit(commit = true) { putStringSet(key, after) }
        return after != before
    }

    private fun seen(key: String) = prefs.edit { putLong(key, System.currentTimeMillis()) }

    private fun fine(key: String) {
        if (prefs.contains(key)) prefs.edit { remove(key) }
    }

    private fun failing(key: String) {
        if (!prefs.contains(key)) seen(key)
    }

    private fun iconFile(packageName: String) = File(context.filesDir, "elsy-icons/$packageName.png")

    private fun fetchIcon(packageName: String, url: String) {
        val file = iconFile(packageName)
        if (file.isFile) return
        val bitmap = okHttpClient.newCall(Request(url = url.toHttpUrl())).execute().use {
            BitmapFactory.decodeStream(it.body.byteStream())
        } ?: return
        file.parentFile?.mkdirs()
        val part = File(file.path + ".part")
        part.writeBytes(png(bitmap.scale(ICON_SIZE, ICON_SIZE)))
        part.renameTo(file)
    }

    private fun png(bitmap: Bitmap): ByteArray = ByteArrayOutputStream().also {
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
    }.toByteArray()
}
