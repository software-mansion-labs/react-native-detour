package com.swmansion.detour.attribution

import android.app.ActivityManager
import android.content.Context
import android.net.Uri
import android.os.Process
import android.os.SystemClock
import android.util.Log
import com.google.android.gms.ads.identifier.AdvertisingIdClient
import com.google.android.gms.appset.AppSet
import com.google.android.gms.appset.AppSetIdInfo
import com.google.android.gms.tasks.Tasks
import expo.modules.kotlin.exception.Exceptions
import expo.modules.kotlin.modules.Module
import expo.modules.kotlin.functions.Coroutine
import expo.modules.kotlin.modules.ModuleDefinition
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

class DetourAttributionModule : Module() {
  override fun definition() = ModuleDefinition {
    Name("DetourAttribution")

    // PROVISIONAL: Meta's sample reads only the first app it finds. Each app keeps its own last
    // touch, so all are read and the latest one wins, as the last touch before the install.
    // One app at a time, in Meta's order: Facebook's provider asks Instagram's while it answers,
    // and in a live test both hung for minutes when they were asked at once. With no touch found,
    // a read that failed or did not answer in time rejects, so the core SDK reads again later; an
    // app that is missing or has nothing answers null. The reader process asks first (see
    // MetaReferrerReader); this process asks only when the reader process cannot be used.
    AsyncFunction("metaInstallReferrer") Coroutine { facebookAppId: String ->
      val context = appContext.reactContext ?: throw Exceptions.ReactContextLost()
      val reads = MetaApp.entries.map { app ->
        // This process gets only what the reader process left of the app's limit, so the three
        // apps stay below the core SDK's 10 s limit also when the reader process fails.
        val deadline = SystemClock.elapsedRealtime() + META_QUERY_LIMIT_MS
        readInReaderProcess(context, app, facebookAppId)
          ?: readMetaReferrerWithinLimit(
            context,
            app,
            facebookAppId,
            limitMs = deadline - SystemClock.elapsedRealtime(),
          )
      }
      if (reads.any { it.exceptionOrNull() is ReaderDidNotAnswer }) closeReaderProcess(context)
      reads.mapNotNull { it.getOrNull() }.maxByOrNull { it["actual_timestamp"] as Long }
        ?: reads.firstNotNullOfOrNull { it.exceptionOrNull() }?.let { throw it }
    }

    // Blocks while it binds to Google Play services, so it runs off the JS thread.
    AsyncFunction("advertisingId") Coroutine { ->
      val context = appContext.reactContext ?: throw Exceptions.ReactContextLost()
      withContext(Dispatchers.IO) { readAdvertisingId(context) }
    }

    AsyncFunction("appSetId") Coroutine { ->
      val context = appContext.reactContext ?: throw Exceptions.ReactContextLost()
      withContext(Dispatchers.IO) { readAppSetId(context) }
    }
  }
}

private const val ZERO_ADVERTISING_ID = "00000000-0000-0000-0000-000000000000"

// The Google libraries are added by the app, so each read checks for its own first.
private fun hasClass(name: String) = runCatching { Class.forName(name) }.isSuccess

private val hasAdvertisingIdLibrary by lazy {
  hasClass("com.google.android.gms.ads.identifier.AdvertisingIdClient")
}

// Null without the library or after the user opted out of ads personalization (Android 12+ then
// gives zeros). Throws when Play services fails, so the promise rejects and the core SDK does not
// take it for an opt-out.
private fun readAdvertisingId(context: Context): String? {
  if (!hasAdvertisingIdLibrary) return null
  val info = AdvertisingIdClient.getAdvertisingIdInfo(context)
  if (info.isLimitAdTrackingEnabled) return null
  return info.id?.lowercase()?.takeIf { it.isNotBlank() && it != ZERO_ADVERTISING_ID }
}

internal enum class MetaApp(val authority: String, val sourceApp: String) {
  FACEBOOK("com.facebook.katana.provider.InstallReferrerProvider", "facebook"),
  INSTAGRAM("com.instagram.contentprovider.InstallReferrerProvider", "instagram"),
  FACEBOOK_LITE("com.facebook.lite.provider.InstallReferrerProvider", "facebook_lite"),
}

// As Meta describes it: https://developers.facebook.com/documentation/app-ads/meta-install-referrer
// (read 19.11.2026). Without the app, a supported app version or the app's <queries> entries there
// is nothing to read (null), and that is not an error. An exception is: the Meta app's process can
// die during the query.
internal fun readMetaReferrer(
  context: Context,
  app: MetaApp,
  facebookAppId: String,
): Result<Map<String, Any>?> = runCatching {
  val uri = Uri.parse("content://${app.authority}/$facebookAppId")
  val projection = arrayOf("install_referrer", "is_ct", "actual_timestamp")
  context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
    if (!cursor.moveToFirst()) return@use null
    val referrer = cursor.getString(cursor.getColumnIndexOrThrow("install_referrer"))
      ?.takeIf { it.isNotBlank() } ?: return@use null
    mapOf(
      "install_referrer" to referrer,
      "is_ct" to (cursor.getInt(cursor.getColumnIndexOrThrow("is_ct")) == 1),
      "actual_timestamp" to cursor.getLong(cursor.getColumnIndexOrThrow("actual_timestamp")),
      "source_app" to app.sourceApp,
    )
  }
}.onFailure { e ->
  Log.d("Detour", "[Detour:ATTRIBUTION] No Meta Install Referrer from ${app.sourceApp}: ${e.message}")
}

// In live tests Facebook and Instagram did not answer the first query for minutes, and fresh
// queries from the same launch got no answer either (an older Instagram runs its queries one at a
// time). So a read waits this long, and the query runs on: a later read waits for that same query
// and takes its answer. The apps are asked one at a time, so the three limits stay below the core
// SDK's 10 s limit for a read again. A Meta app started by the query answered in under 1 s.
private const val META_QUERY_LIMIT_MS = 3_000L

// A blocked query cannot be stopped, so it runs on threads of its own, where it cannot hold up the
// app's other background work.
private val metaQueries = CoroutineScope(
  SupervisorJob() + Executors.newCachedThreadPool().asCoroutineDispatcher(),
)

// One query per Meta app at a time. A finished query is taken by one read and then dropped, so the
// next read asks again.
private val runningMetaQueries =
  ConcurrentHashMap<Pair<MetaApp, String>, Deferred<Result<Map<String, Any>?>>>()

private suspend fun readMetaReferrerWithinLimit(
  context: Context,
  app: MetaApp,
  facebookAppId: String,
  limitMs: Long,
): Result<Map<String, Any>?> {
  // With no time left a query would only start, and one a Meta app never answers stays stuck in
  // this process, where later reads of that app would wait for it too.
  if (limitMs <= 0) {
    return Result.failure<Map<String, Any>?>(
      TimeoutException("${app.sourceApp} had no time left to be read in this process"),
    ).onFailure { e -> Log.d("Detour", "[Detour:ATTRIBUTION] ${e.message}") }
  }
  val key = app to facebookAppId
  val query = runningMetaQueries.computeIfAbsent(key) { startMetaQuery(context, app, facebookAppId) }
  val answer = withTimeoutOrNull(limitMs) { query.await() }
    ?: return Result.failure<Map<String, Any>?>(
      TimeoutException("${app.sourceApp} did not answer within $limitMs ms"),
    ).onFailure { e -> Log.d("Detour", "[Detour:ATTRIBUTION] ${e.message}") }
  runningMetaQueries.remove(key, query)
  return answer
}

private class ReaderDidNotAnswer(message: String) : TimeoutException(message)

/**
 * The app's read in the reader process, or null when that process cannot be used (it failed to
 * start, say), so this process reads instead. Every outcome is logged with its time, so a live
 * test shows which way gets Meta's answer.
 */
private suspend fun readInReaderProcess(
  context: Context,
  app: MetaApp,
  facebookAppId: String,
): Result<Map<String, Any>?>? {
  val startedAt = SystemClock.elapsedRealtime()
  val call = metaQueries.async {
    runCatching {
      // Unstable, because Android kills a process that holds a stable link to a provider whose
      // process dies, and ContentResolver.call holds one: closing the reader would close the app.
      context.contentResolver.acquireUnstableContentProviderClient(readerUri(context))?.use {
        it.call(READER_METHOD, readerCallArg(app, facebookAppId), null)
      }
    }
  }
  val answer = withTimeoutOrNull(META_QUERY_LIMIT_MS) { call.await() }
    ?: return Result.failure<Map<String, Any>?>(
      ReaderDidNotAnswer(
        "${app.sourceApp} did not answer the reader process within $META_QUERY_LIMIT_MS ms",
      ),
    ).onFailure { e -> Log.d("Detour", "[Detour:ATTRIBUTION] ${e.message}") }
  val bundle = answer.getOrElse { e ->
    Log.d("Detour", "[Detour:ATTRIBUTION] Reader process unavailable, reading here: ${e.message}")
    return null
  } ?: return null
  return readResultOf(bundle, app).also { read ->
    val what = read.fold({ if (it == null) "no touch" else "a touch" }, { "an error" })
    val tookMs = SystemClock.elapsedRealtime() - startedAt
    Log.d(
      "Detour",
      "[Detour:ATTRIBUTION] ${app.sourceApp} answered the reader process with $what after $tookMs ms",
    )
  }
}

// A query a Meta app never answers ends only with the process that asked: closing the reader
// process frees the threads still waiting on it, and the next read starts a fresh process.
private fun closeReaderProcess(context: Context) {
  val processName = context.packageName + READER_PROCESS_SUFFIX
  val activityManager = context.getSystemService(ActivityManager::class.java) ?: return
  activityManager.runningAppProcesses
    ?.filter { it.processName == processName }
    ?.forEach { process ->
      Log.d("Detour", "[Detour:ATTRIBUTION] Closing the reader process ${process.pid}")
      Process.killProcess(process.pid)
    }
}

// Logs how long a late answer took, so a live test shows how long the Meta apps need.
private fun startMetaQuery(context: Context, app: MetaApp, facebookAppId: String) =
  metaQueries.async {
    val startedAt = SystemClock.elapsedRealtime()
    readMetaReferrer(context, app, facebookAppId).also { answer ->
      val tookMs = SystemClock.elapsedRealtime() - startedAt
      if (tookMs > META_QUERY_LIMIT_MS) {
        val what = answer.fold({ if (it == null) "no touch" else "a touch" }, { "an error" })
        Log.d(
          "Detour",
          "[Detour:ATTRIBUTION] ${app.sourceApp} answered late with $what after $tookMs ms",
        )
      }
    }
  }

private val hasAppSetLibrary by lazy { hasClass("com.google.android.gms.appset.AppSet") }

// Null without play-services-appset. Throws when Play services fails or takes longer than 2 s, so
// the promise rejects and the core SDK keeps the ID the server has.
private fun readAppSetId(context: Context): Map<String, String>? {
  if (!hasAppSetLibrary) return null
  // With a limit: a Play services that never answers would block an IO thread for good.
  val info = Tasks.await(AppSet.getClient(context).appSetIdInfo, 2, TimeUnit.SECONDS)
  val scope = if (info.scope == AppSetIdInfo.SCOPE_DEVELOPER) "developer" else "app"
  return info.id.takeIf { it.isNotBlank() }?.let { mapOf("id" to it.lowercase(), "scope" to scope) }
}
