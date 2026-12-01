package com.miletrack.app.data.backup

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.miletrack.app.domain.backup.BACKUP_FILE_PREFIX
import com.miletrack.app.domain.backup.BACKUPS_SUBFOLDER
import com.miletrack.app.domain.backup.BackupPrunePolicy
import com.miletrack.app.domain.backup.REPORTS_SUBFOLDER

class SafTreeStorage(private val context: Context) {
    fun treeWritable(uriString: String?): Boolean {
        if (uriString.isNullOrBlank()) return false
        val uri = Uri.parse(uriString)
        val doc = DocumentFile.fromTreeUri(context, uri) ?: return false
        return doc.canWrite()
    }

    fun persistTreePermission(uri: Uri) {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        context.contentResolver.takePersistableUriPermission(uri, flags)
    }

    fun ensureSubfolder(treeUriString: String, subfolderName: String): DocumentFile? {
        val tree = DocumentFile.fromTreeUri(context, Uri.parse(treeUriString)) ?: return null
        tree.findFile(subfolderName)?.takeIf { it.isDirectory }?.let { return it }
        return tree.createDirectory(subfolderName)
    }

    fun listFileNamesInSubfolder(treeUriString: String, subfolderName: String): List<String> {
        val sub = ensureSubfolder(treeUriString, subfolderName) ?: return emptyList()
        return sub.listFiles().mapNotNull { it.name }
    }

    fun readTextFileInSubfolder(treeUriString: String, subfolderName: String, fileName: String): String? {
        val sub = ensureSubfolder(treeUriString, subfolderName) ?: return null
        val file = sub.findFile(fileName) ?: return null
        return context.contentResolver.openInputStream(file.uri)?.use { input ->
            input.readBytes().toString(Charsets.UTF_8)
        }
    }

    /**
     * Creates [fileName] under [subfolderName]. Never deletes unrelated files.
     * For backups, [replaceIfExists] may delete the same file name before write.
     */
    fun writeTextFileInSubfolder(
        treeUriString: String,
        subfolderName: String,
        fileName: String,
        content: String,
        mime: String = "application/json",
        replaceIfExists: Boolean = false,
    ): Boolean {
        val sub = ensureSubfolder(treeUriString, subfolderName) ?: return false
        if (replaceIfExists) {
            sub.findFile(fileName)?.delete()
        } else if (sub.findFile(fileName) != null) {
            return false
        }
        val file = sub.createFile(mime, fileName) ?: return false
        context.contentResolver.openOutputStream(file.uri)?.use { out ->
            out.write(content.toByteArray(Charsets.UTF_8))
        } ?: return false
        return true
    }

    fun renameFileInSubfolder(
        treeUriString: String,
        subfolderName: String,
        fromName: String,
        toName: String,
    ): Boolean {
        val sub = ensureSubfolder(treeUriString, subfolderName) ?: return false
        val file = sub.findFile(fromName) ?: return false
        return file.renameTo(toName)
    }

    fun readUriText(uri: Uri): String? =
        context.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }

    fun pruneBackups(treeUriString: String, keepCount: Int = 10) {
        val sub = ensureSubfolder(treeUriString, BACKUPS_SUBFOLDER) ?: return
        val entries = sub.listFiles().map { BACKUPS_SUBFOLDER to it.name }
        val rootNoise = DocumentFile.fromTreeUri(context, Uri.parse(treeUriString))
            ?.listFiles()
            ?.filter { it.name != BACKUPS_SUBFOLDER && it.name != REPORTS_SUBFOLDER }
            ?.map { null as String? to it.name }
            .orEmpty()
        val toDelete = BackupPrunePolicy.fileNamesEligibleForPrune(entries + rootNoise, keepCount)
        for (name in toDelete) {
            val target = if (entries.any { it.second == name }) {
                sub.findFile(name)
            } else {
                DocumentFile.fromTreeUri(context, Uri.parse(treeUriString))?.findFile(name)
            }
            target?.delete()
        }
    }
}