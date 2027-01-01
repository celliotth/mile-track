package com.miletrack.app.data.backup

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.miletrack.app.domain.backup.APP_ROOT_FOLDER
import com.miletrack.app.domain.backup.BACKUP_FILE_PREFIX
import com.miletrack.app.domain.backup.BackupFolderLayout
import com.miletrack.app.domain.backup.BackupPrunePolicy
import com.miletrack.app.domain.backup.DAILY_BACKUPS_SUBFOLDER
import com.miletrack.app.domain.backup.LEGACY_APP_ROOT_FOLDER
import com.miletrack.app.domain.backup.LEGACY_BACKUP_FILE_PREFIX
import com.miletrack.app.domain.backup.MileTrackStoragePaths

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

    fun listRootChildNames(treeUriString: String): List<String> {
        val tree = DocumentFile.fromTreeUri(context, Uri.parse(treeUriString)) ?: return emptyList()
        return tree.listFiles().mapNotNull { it.name }
    }

    fun pickerDisplayName(treeUriString: String): String {
        val tree = DocumentFile.fromTreeUri(context, Uri.parse(treeUriString)) ?: return "Google Drive"
        return tree.name?.trim().takeUnless { it.isNullOrEmpty() } ?: "Google Drive"
    }

    fun ensurePath(treeUriString: String, pathSegments: List<String>): DocumentFile? {
        if (pathSegments.isEmpty()) return null
        var current = DocumentFile.fromTreeUri(context, Uri.parse(treeUriString)) ?: return null
        for (segment in pathSegments) {
            val next = current.findFile(segment)?.takeIf { it.isDirectory }
                ?: current.createDirectory(segment)
            if (next == null) return null
            current = next
        }
        return current
    }

    fun prepareMileTrackFolderTree(treeUriString: String): MileTrackStoragePaths {
        val rootNames = listRootChildNames(treeUriString)
        val layout = BackupFolderLayout.resolve(rootNames)
        BackupFolderLayout.requiredSubfolders(layout.rootFolder).forEach { path ->
            ensurePath(treeUriString, path)
        }
        return layout
    }

    fun listFileNames(treeUriString: String, pathSegments: List<String>): List<String> {
        val dir = ensurePath(treeUriString, pathSegments) ?: return emptyList()
        return dir.listFiles().mapNotNull { it.name }
    }

    /** Backup files in the chosen folder, newest first. Only looks: makes no folders. Null if the folder can't be read. */
    fun listDailyBackups(treeUriString: String): List<Pair<String, Uri>>? {
        val tree = DocumentFile.fromTreeUri(context, Uri.parse(treeUriString))?.takeIf { it.canRead() } ?: return null
        // Both roots: a phone set up again after the rename can have its older backups under MileTrack.
        return tree.listFiles()
            .filter { it.isDirectory && (it.name == APP_ROOT_FOLDER || it.name == LEGACY_APP_ROOT_FOLDER) }
            .flatMap { root -> root.findFile(DAILY_BACKUPS_SUBFOLDER)?.listFiles().orEmpty().toList() }
            .mapNotNull { file -> file.name?.let { it to file.uri } }
            .filter { (name, _) -> name.startsWith(BACKUP_FILE_PREFIX) || name.startsWith(LEGACY_BACKUP_FILE_PREFIX) }
            .sortedByDescending { (name, _) -> name.substringAfter("-backup-") }
    }

    fun readTextFile(treeUriString: String, pathSegments: List<String>, fileName: String): String? {
        val dir = ensurePath(treeUriString, pathSegments) ?: return null
        val file = dir.findFile(fileName) ?: return null
        return context.contentResolver.openInputStream(file.uri)?.use { input ->
            input.readBytes().toString(Charsets.UTF_8)
        }
    }

    fun writeTextFile(
        treeUriString: String,
        pathSegments: List<String>,
        fileName: String,
        content: String,
        mime: String = "application/json",
        replaceIfExists: Boolean = false,
    ): Boolean {
        val dir = ensurePath(treeUriString, pathSegments) ?: return false
        if (replaceIfExists) {
            dir.findFile(fileName)?.delete()
        } else if (dir.findFile(fileName) != null) {
            return false
        }
        val file = dir.createFile(mime, fileName) ?: return false
        context.contentResolver.openOutputStream(file.uri)?.use { out ->
            out.write(content.toByteArray(Charsets.UTF_8))
        } ?: return false
        return true
    }

    fun renameFile(
        treeUriString: String,
        pathSegments: List<String>,
        fromName: String,
        toName: String,
    ): Boolean {
        val dir = ensurePath(treeUriString, pathSegments) ?: return false
        val file = dir.findFile(fromName) ?: return false
        return file.renameTo(toName)
    }

    fun readUriText(uri: Uri): String? =
        context.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }

    fun pruneDailyBackups(treeUriString: String, paths: MileTrackStoragePaths, keepCount: Int = 10) {
        val dir = ensurePath(treeUriString, paths.dailyBackups) ?: return
        val entries = dir.listFiles().map { DAILY_BACKUPS_SUBFOLDER to it.name }
        val toDelete = BackupPrunePolicy.fileNamesEligibleForPrune(entries, keepCount)
        for (name in toDelete) {
            dir.findFile(name)?.delete()
        }
    }

    // --- legacy helpers (delegate to path APIs) ---

    fun ensureSubfolder(treeUriString: String, subfolderName: String): DocumentFile? =
        ensurePath(treeUriString, listOf(subfolderName))

    fun listFileNamesInSubfolder(treeUriString: String, subfolderName: String): List<String> =
        listFileNames(treeUriString, listOf(subfolderName))

    fun writeTextFileInSubfolder(
        treeUriString: String,
        subfolderName: String,
        fileName: String,
        content: String,
        mime: String = "application/json",
        replaceIfExists: Boolean = false,
    ): Boolean = writeTextFile(treeUriString, listOf(subfolderName), fileName, content, mime, replaceIfExists)

    fun readTextFileInSubfolder(treeUriString: String, subfolderName: String, fileName: String): String? =
        readTextFile(treeUriString, listOf(subfolderName), fileName)

    fun renameFileInSubfolder(
        treeUriString: String,
        subfolderName: String,
        fromName: String,
        toName: String,
    ): Boolean = renameFile(treeUriString, listOf(subfolderName), fromName, toName)

    fun pruneBackups(treeUriString: String, keepCount: Int = 10) {
        val paths = BackupFolderLayout.resolve(listRootChildNames(treeUriString))
        pruneDailyBackups(treeUriString, paths, keepCount)
    }
}