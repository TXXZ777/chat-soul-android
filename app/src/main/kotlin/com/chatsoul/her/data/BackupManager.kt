package com.chatsoul.her.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.chatsoul.her.bridge.ActionResult
import com.chatsoul.her.bridge.PythonRuntime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.UUID

/**
 * Storage Access Framework (SAF) helpers for exporting/importing `.zip` snapshots
 * and desktop `engine.db` / `persona.json` files without broad storage permissions.
 */
object BackupManager {

    suspend fun exportToUri(context: Context, uri: Uri): ActionResult = withContext(Dispatchers.IO) {
        val tempZip = File(context.cacheDir, "her_export_${System.currentTimeMillis()}.zip")
        try {
            val res = PythonRuntime.exportBackup(tempZip.absolutePath)
            if (!res.ok) return@withContext res
            if (!tempZip.exists() || tempZip.length() == 0L) {
                return@withContext ActionResult(ok = false, error = "导出包为空")
            }
            context.contentResolver.openOutputStream(uri)?.use { out ->
                FileInputStream(tempZip).use { inp -> inp.copyTo(out) }
            } ?: return@withContext ActionResult(ok = false, error = "无法打开目标写入流")
            ActionResult(ok = true, message = "已导出备份 (${tempZip.length() / 1024} KB)")
        } catch (e: Exception) {
            ActionResult(ok = false, error = e.message ?: e.javaClass.simpleName)
        } finally {
            tempZip.delete()
        }
    }

    suspend fun importFromUri(context: Context, uri: Uri): ActionResult = withContext(Dispatchers.IO) {
        val name = queryDisplayName(context, uri)
        val ext = when {
            name.endsWith(".zip", ignoreCase = true) -> ".zip"
            name.endsWith(".db", ignoreCase = true) -> ".db"
            name.endsWith(".sqlite", ignoreCase = true) -> ".db"
            name.endsWith(".sqlite3", ignoreCase = true) -> ".db"
            name.endsWith(".json", ignoreCase = true) -> ".json"
            else -> ".bin"
        }
        val tempIn = File(context.cacheDir, "her_import_${System.currentTimeMillis()}$ext")
        try {
            context.contentResolver.openInputStream(uri)?.use { inp ->
                FileOutputStream(tempIn).use { out -> inp.copyTo(out) }
            } ?: return@withContext ActionResult(ok = false, error = "无法读取所选文件")
            if (!tempIn.exists() || tempIn.length() == 0L) {
                return@withContext ActionResult(ok = false, error = "所选文件为空")
            }
            PythonRuntime.importBackup(tempIn.absolutePath)
        } catch (e: Exception) {
            ActionResult(ok = false, error = e.message ?: e.javaClass.simpleName)
        } finally {
            tempIn.delete()
        }
    }

    suspend fun copyImageToCache(context: Context, uri: Uri): String? = withContext(Dispatchers.IO) {
        val mime = context.contentResolver.getType(uri).orEmpty()
        val ext = when {
            mime.contains("png") -> ".png"
            mime.contains("webp") -> ".webp"
            mime.contains("gif") -> ".gif"
            else -> ".jpg"
        }
        val outDir = File(context.cacheDir, "picked_images").apply { mkdirs() }
        val dst = File(outDir, "img_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}$ext")
        try {
            context.contentResolver.openInputStream(uri)?.use { inp ->
                FileOutputStream(dst).use { out -> inp.copyTo(out) }
            } ?: return@withContext null
            dst.absolutePath
        } catch (_: Exception) {
            dst.delete()
            null
        }
    }

    private fun queryDisplayName(context: Context, uri: Uri): String {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { c ->
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && c.moveToFirst()) {
                    return c.getString(idx).orEmpty()
                }
            }
        return uri.lastPathSegment.orEmpty()
    }
}
