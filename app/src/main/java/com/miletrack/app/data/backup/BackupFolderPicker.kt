package com.miletrack.app.data.backup

import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract

object BackupFolderPicker {
    /**
     * Initial location for [android.content.Intent.ACTION_OPEN_DOCUMENT_TREE].
     * Biases toward Google Drive My Drive when supported; otherwise primary storage.
     */
    fun initialTreeUri(): Uri? {
        val candidates = listOf(
            "content://com.google.android.apps.docs.storage/document/primary%3A",
            "content://com.android.externalstorage.documents/document/primary%3A",
        )
        return candidates.firstOrNull { uri ->
            runCatching { Uri.parse(uri) }.isSuccess
        }?.let { Uri.parse(it) }
    }

    fun createOpenTreeIntent(): android.content.Intent? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return null
        val initial = initialTreeUri() ?: return null
        return android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            putExtra(DocumentsContract.EXTRA_INITIAL_URI, initial)
        }
    }
}