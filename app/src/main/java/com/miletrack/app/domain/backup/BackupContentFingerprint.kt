package com.miletrack.app.domain.backup

import java.security.MessageDigest

object BackupContentFingerprint {
    fun compute(backup: MileTrackBackupFile): String {
        val payload = BackupCodec.encodeContentOnly(backup)
        val digest = MessageDigest.getInstance("SHA-256").digest(payload.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}