package app.bridgealarm

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The picker grants access to one chosen document. No background file permission is retained. */
internal object BackupStorage {
    suspend fun save(context: Context, uri: Uri, data: ByteArray) =
        withContext(Dispatchers.IO) {
            require(uri.scheme == "content" && context.groups().access.allowed)
            checkNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { it.write(data) }
        }

    suspend fun load(context: Context, uri: Uri) =
        withContext(Dispatchers.IO) {
            require(uri.scheme == "content" && context.groups().access.allowed)
            checkNotNull(context.contentResolver.openInputStream(uri)).use(BackupArchive::read)
        }
}
