package com.example.util

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class ExportedExcelResult(
  val fileName: String,
  val shareUri: Uri,
  val savedToDownloads: Boolean,
  val rawBytes: ByteArray? = null,
)

object ExcelFileManager {

  private const val MIME_XLSX =
    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"

  suspend fun saveBase64Excel(
    context: Context,
    base64OrDataUrl: String,
    rawFileName: String,
    mimeType: String?,
  ): Result<ExportedExcelResult> =
    withContext(Dispatchers.IO) {
      runCatching {
        val cleanBase64 =
          base64OrDataUrl.substringAfter("base64,", base64OrDataUrl).replace("\\s".toRegex(), "")
        val bytes = Base64.decode(cleanBase64, Base64.DEFAULT)
        val safeName = sanitizeFileName(rawFileName)

        // Always save a shareable copy inside cacheDir/exports for FileProvider open/share
        val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val cacheFile = File(exportDir, safeName)
        FileOutputStream(cacheFile).use { it.write(bytes) }

        val shareUri =
          FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", cacheFile)

        var savedToDownloads = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
          savedToDownloads = saveToMediaStoreDownloads(context, safeName, mimeType ?: MIME_XLSX, bytes)
        }

        ExportedExcelResult(
          fileName = safeName,
          shareUri = shareUri,
          savedToDownloads = savedToDownloads,
          rawBytes = if (savedToDownloads) null else bytes,
        )
      }
    }

  private fun saveToMediaStoreDownloads(
    context: Context,
    fileName: String,
    mimeType: String,
    bytes: ByteArray,
  ): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
    return runCatching {
        val resolver = context.contentResolver
        val values =
          ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, fileName)
            put(MediaStore.Downloads.MIME_TYPE, mimeType)
            put(
              MediaStore.Downloads.RELATIVE_PATH,
              "${Environment.DIRECTORY_DOWNLOADS}/QuanLyHoDan",
            )
            put(MediaStore.Downloads.IS_PENDING, 1)
          }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return false
        resolver.openOutputStream(uri)?.use { out -> out.write(bytes) }
        values.clear()
        values.put(MediaStore.Downloads.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
        true
      }
      .getOrDefault(false)
  }

  suspend fun writeBytesToUri(context: Context, uri: Uri, bytes: ByteArray): Result<Unit> =
    withContext(Dispatchers.IO) {
      runCatching {
        context.contentResolver.openOutputStream(uri)?.use { out -> out.write(bytes) }
          ?: error("Không thể mở tệp đích để ghi dữ liệu")
        Unit
      }
    }

  fun createOpenFileIntent(uri: Uri): Intent =
    Intent(Intent.ACTION_VIEW).apply {
      setDataAndType(uri, MIME_XLSX)
      addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }

  fun createShareFileIntent(uri: Uri, fileName: String): Intent {
    val sendIntent =
      Intent(Intent.ACTION_SEND).apply {
        type = MIME_XLSX
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, fileName)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
      }
    return Intent.createChooser(sendIntent, "Chia sẻ tệp Excel").apply {
      addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
  }

  private fun sanitizeFileName(raw: String): String {
    val trimmed = raw.trim().ifEmpty { "Bao_Cao_Ho_Dan.xlsx" }
    val safe = trimmed.replace(Regex("[^a-zA-Z0-9._\\-\\p{L}]"), "_")
    return if (safe.endsWith(".xlsx", ignoreCase = true) || safe.endsWith(".xls", ignoreCase = true)) {
      safe
    } else {
      "$safe.xlsx"
    }
  }
}
