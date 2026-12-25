package io.github.ksvxydv.bunkmath.data.backup

import android.content.Context
import android.net.Uri
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/** Abstraction for reading and writing Storage Access Framework document [Uri]s. */
interface BackupDocumentIO {
    suspend fun writeText(uri: Uri, content: String)
    suspend fun readText(uri: Uri): String
}

/** Production [BackupDocumentIO] using Android's `ContentResolver` on [Dispatchers.IO]. */
@Singleton
class ContentResolverBackupDocumentIO @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : BackupDocumentIO {

    override suspend fun writeText(uri: Uri, content: String) {
        withContext(Dispatchers.IO) {
            val stream = context.contentResolver.openOutputStream(uri, "wt")
                ?: throw IOException("Unable to open destination file for writing.")
            stream.bufferedWriter(Charsets.UTF_8).use { writer ->
                writer.write(content)
                writer.flush()
            }
        }
    }

    override suspend fun readText(uri: Uri): String {
        return withContext(Dispatchers.IO) {
            val stream = context.contentResolver.openInputStream(uri)
                ?: throw IOException("Unable to open selected backup file.")
            stream.bufferedReader(Charsets.UTF_8).use { reader ->
                reader.readText()
            }
        }
    }
}
