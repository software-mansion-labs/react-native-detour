package com.swmansion.detour.attribution

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Bundle

internal const val READER_METHOD = "readMetaReferrer"

// The manifest puts this provider in a process of its own, named with this suffix.
internal const val READER_PROCESS_SUFFIX = ":detour_meta_referrer"

internal fun readerUri(context: Context): Uri =
  Uri.parse("content://${context.packageName}.detour.metareferrer")

/**
 * Reads one Meta app's install referrer for the module, in the process the manifest gives it. In
 * live tests a Meta app never answered the queries of the launch that asked first, while a new
 * process got the answer at once, so the module closes this process when a query hangs and the
 * next read starts a fresh one.
 */
class MetaReferrerReader : ContentProvider() {
  override fun onCreate() = true

  override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
    val context = context ?: return null
    if (method != READER_METHOD || arg == null) return null
    val (appName, facebookAppId) = arg.split("/", limit = 2).takeIf { it.size == 2 } ?: return null
    val app = MetaApp.entries.find { it.name == appName } ?: return null
    return readMetaReferrer(context, app, facebookAppId).toBundle()
  }

  override fun query(
    uri: Uri,
    projection: Array<out String>?,
    selection: String?,
    selectionArgs: Array<out String>?,
    sortOrder: String?,
  ): Cursor? = null

  override fun getType(uri: Uri): String? = null

  override fun insert(uri: Uri, values: ContentValues?): Uri? = null

  override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0

  override fun update(
    uri: Uri,
    values: ContentValues?,
    selection: String?,
    selectionArgs: Array<out String>?,
  ) = 0
}

internal fun readerCallArg(app: MetaApp, facebookAppId: String) = "${app.name}/$facebookAppId"

private fun Result<Map<String, Any>?>.toBundle() = Bundle().apply {
  fold(
    { touch ->
      putBoolean("found", touch != null)
      touch?.let {
        putString("install_referrer", it["install_referrer"] as String)
        putBoolean("is_ct", it["is_ct"] as Boolean)
        putLong("actual_timestamp", it["actual_timestamp"] as Long)
      }
    },
    { e -> putString("error", e.message ?: e.javaClass.name) },
  )
}

internal fun readResultOf(bundle: Bundle, app: MetaApp): Result<Map<String, Any>?> {
  bundle.getString("error")?.let { return Result.failure(IllegalStateException(it)) }
  if (!bundle.getBoolean("found")) return Result.success(null)
  return Result.success(
    mapOf(
      "install_referrer" to bundle.getString("install_referrer").orEmpty(),
      "is_ct" to bundle.getBoolean("is_ct"),
      "actual_timestamp" to bundle.getLong("actual_timestamp"),
      "source_app" to app.sourceApp,
    ),
  )
}
