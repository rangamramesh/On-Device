package com.ramesh.ondeviceai.telemetry

import android.app.Application
import android.content.Context
import android.content.pm.ApplicationInfo
import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.analytics.FirebaseAnalytics
import com.google.firebase.crashlytics.FirebaseCrashlytics
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * The app's only door to crash reports and usage statistics.
 *
 * Rules, so it can never change how the app behaves:
 * - every call returns at once and does its work on one low-priority background thread;
 * - every error is caught and dropped; without Firebase (no google-services.json) it does nothing;
 * - nothing personal: no prompts, answers, images, file paths, tokens or account data. Model
 *   names, backends, timings, RAM and reasons only, through a fixed list of events ([Events]);
 * - crash reports follow the user's "Crash reports" switch (on by default); usage statistics
 *   stay off until the user turns them on, and Google's ad features are always off.
 */
object Telemetry {
    private const val TAG = "Telemetry"

    private val executor: ExecutorService = Executors.newSingleThreadExecutor { r ->
        Thread(r, "telemetry").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }
    }

    @Volatile private var crashlytics: FirebaseCrashlytics? = null
    @Volatile private var analytics: FirebaseAnalytics? = null
    @Volatile private var usageOn = false

    /** Call once from Application.onCreate. [loadCrash] is a model load that took the last run down, if any. */
    fun init(app: Application, loadCrash: com.ramesh.ondeviceai.data.LoadGuard.Crash?) = run("init") {
        if (FirebaseApp.getApps(app).isEmpty()) return@run // this build has no Firebase project
        val consent = TelemetryConsent(app)
        crashlytics = FirebaseCrashlytics.getInstance().apply {
            setCrashlyticsCollectionEnabled(consent.crashReports)
            setCustomKey("build_type", if (isDebuggable(app)) "debug" else "release")
            setCustomKey("device_ram_gb", com.ramesh.gemmarouter.device.marketedRamGb(totalRamMb(app)))
        }
        analytics = FirebaseAnalytics.getInstance(app)
        applyUsage(consent.usageStats)
        reportPreviousExits(app, loadCrash)
    }

    // ---- Consent (Privacy screen and welcome screen) ----

    fun setCrashReports(context: Context, on: Boolean) {
        TelemetryConsent(context).crashReports = on
        run("crashConsent") {
            crashlytics?.apply {
                setCrashlyticsCollectionEnabled(on)
                if (!on) deleteUnsentReports()
            }
        }
    }

    fun setUsageStats(context: Context, on: Boolean) {
        TelemetryConsent(context).usageStats = on
        run("usageConsent") { applyUsage(on) }
    }

    private fun applyUsage(on: Boolean) {
        val a = analytics ?: return
        usageOn = on
        a.setConsent(
            mapOf(
                FirebaseAnalytics.ConsentType.ANALYTICS_STORAGE to if (on) FirebaseAnalytics.ConsentStatus.GRANTED else FirebaseAnalytics.ConsentStatus.DENIED,
                FirebaseAnalytics.ConsentType.AD_STORAGE to FirebaseAnalytics.ConsentStatus.DENIED,
                FirebaseAnalytics.ConsentType.AD_USER_DATA to FirebaseAnalytics.ConsentStatus.DENIED,
                FirebaseAnalytics.ConsentType.AD_PERSONALIZATION to FirebaseAnalytics.ConsentStatus.DENIED,
            ),
        )
        a.setAnalyticsCollectionEnabled(on)
        if (!on) a.resetAnalyticsData()
    }

    // ---- Crash context ----

    /** Short line kept with the next crash report, e.g. "load start gemma3-1b GPU". */
    fun breadcrumb(message: String) = run("breadcrumb") { crashlytics?.log(message.take(200)) }

    /** Context attached to any crash while a model loads or runs. */
    fun modelContext(context: Context, model: String, backend: String, phase: String) {
        val free = runCatching { com.ramesh.gemmarouter.device.DeviceProfiler.read(context).availableRamMb }.getOrDefault(-1L)
        val thermal = thermalStatus(context)
        run("modelContext") {
            crashlytics?.apply {
                setCustomKey("model", Events.clean(model))
                setCustomKey("backend", backend)
                setCustomKey("phase", phase)
                setCustomKey("free_ram_mb", free)
                setCustomKey("thermal", thermal)
                log("$phase $model $backend free=${free}MB thermal=$thermal")
            }
        }
    }

    /** A handled problem worth seeing in the dashboard (no user text in [error]'s message, please). */
    fun nonFatal(error: Throwable) = run("nonFatal") { crashlytics?.recordException(error) }

    // ---- Usage statistics (only when the user turned them on) ----

    fun event(name: String, vararg params: Pair<String, Any?>) {
        if (!usageOn) return
        val bundle = Events.bundle(name, params.toList()) ?: return
        run("event") { analytics?.logEvent(name, bundle) }
    }

    // ---- Startup report of how the previous run ended ----

    /** Out-of-memory kills, freezes and system kills aren't crashes to Crashlytics: report them once. */
    private fun reportPreviousExits(app: Application, loadCrash: com.ramesh.ondeviceai.data.LoadGuard.Crash?) {
        val prefs = app.getSharedPreferences("telemetry", Context.MODE_PRIVATE)
        val lastSeen = prefs.getLong("last_exit_ms", 0)
        val exits = ExitReasons.recent(app).filter { it.timestampMs > lastSeen && it.processName == app.packageName }
        if (exits.isEmpty()) return
        prefs.edit().putLong("last_exit_ms", exits.maxOf { it.timestampMs }).apply()
        val c = crashlytics ?: return
        exits.filter { Events.isReportedExit(it.reason) }.forEach { exit ->
            c.setCustomKey("exit_reason", ExitReasons.name(exit.reason))
            c.setCustomKey("exit_pss_mb", exit.pssKb / 1024)
            loadCrash?.let { c.setCustomKey("exit_during_load", "${Events.clean(it.model)} ${it.backend}") }
            c.recordException(AppExitReport(ExitReasons.name(exit.reason), exit.description))
        }
    }

    private fun run(what: String, block: () -> Unit) {
        try {
            executor.execute {
                try { block() } catch (t: Throwable) { Log.w(TAG, "$what skipped: ${t.message}") }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "$what not queued: ${t.message}")
        }
    }

    private fun isDebuggable(context: Context) = (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0

    private fun totalRamMb(context: Context): Long =
        runCatching { com.ramesh.gemmarouter.device.DeviceProfiler.read(context).info.totalRamMb }.getOrDefault(0L)

    private fun thermalStatus(context: Context): Int =
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            runCatching { (context.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager).currentThermalStatus }.getOrDefault(-1)
        } else -1
}

/** A previous run ended without a crash report (e.g. killed for memory); shown in Crashlytics as non-fatal. */
class AppExitReport(reason: String, description: String?) :
    Exception("Previous run ended: $reason" + (description?.take(120)?.let { " ($it)" } ?: ""))

/** The user's choices, kept on the phone. */
class TelemetryConsent(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("privacy", Context.MODE_PRIVATE)

    /** Crash reports: on unless turned off. */
    var crashReports: Boolean
        get() = prefs.getBoolean("crash_reports", true)
        set(v) { prefs.edit().putBoolean("crash_reports", v).apply() }

    /** Usage statistics: off until turned on. */
    var usageStats: Boolean
        get() = prefs.getBoolean("usage_stats", false)
        set(v) { prefs.edit().putBoolean("usage_stats", v).apply() }
}
