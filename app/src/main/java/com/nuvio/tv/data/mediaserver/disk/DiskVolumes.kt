package com.nuvio.tv.data.mediaserver.disk

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import android.os.storage.StorageVolume
import androidx.core.content.ContextCompat
import com.nuvio.tv.data.mediaserver.ServerMediaKind
import java.io.File

/** A hard drive or USB key plugged into the device. */
data class DiskVolume(val id: String, val name: String, val root: File)

internal object DiskVolumes {
    fun mounted(context: Context): List<DiskVolume> {
        val manager = context.getSystemService(StorageManager::class.java) ?: return emptyList()
        return manager.storageVolumes.mapNotNull { volume ->
            val ready = volume.state == Environment.MEDIA_MOUNTED || volume.state == Environment.MEDIA_MOUNTED_READ_ONLY
            if (!ready || volume.isPrimary || volume.isEmulated || !volume.isRemovable) return@mapNotNull null
            val root = root(volume) ?: return@mapNotNull null
            // The number of the disk is what recognises it the next time. ':' separates the parts of an id.
            val id = (volume.uuid ?: root.name).filter { it.isLetterOrDigit() || it == '-' }
            DiskVolume(id, volume.getDescription(context).orEmpty().ifBlank { id }, root)
        }
    }

    /** Whether the app may read the files of a plugged disk. */
    fun allowed(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        }

    private fun root(volume: StorageVolume): File? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            volume.directory
        } else {
            // Not public before Android 11, but present on every version since 7.
            runCatching { File(StorageVolume::class.java.getMethod("getPath").invoke(volume) as String) }.getOrNull()
        }

    /** The videos of the disk. Null when it can no longer be read, for instance unplugged halfway. */
    fun files(root: File): List<DiskFile>? {
        if (root.listFiles() == null) return null
        val found = mutableListOf<DiskFile>()
        fun visit(folder: File, prefix: String, depth: Int) {
            folder.listFiles()?.forEach { entry ->
                when {
                    entry.isDirectory -> if (depth < MAX_DEPTH && !DiskNames.isSkippedFolder(entry.name)) {
                        visit(entry, "$prefix${entry.name}/", depth + 1)
                    }
                    DiskNames.isVideo(entry.name) -> found += describe(prefix + entry.name, entry)
                }
            }
        }
        visit(root, "", 0)
        return found.takeIf { root.listFiles() != null }?.sortedBy { it.path }
    }

    private fun describe(path: String, file: File): DiskFile {
        val name = DiskNames.read(path)
        return DiskFile(
            path = path,
            size = file.length(),
            modified = file.lastModified(),
            kind = if (name.isEpisode) ServerMediaKind.SERIES else ServerMediaKind.MOVIE,
            title = name.title.ifBlank { file.nameWithoutExtension },
            year = name.year,
            season = name.season,
            episode = name.episode,
            lastEpisode = name.lastEpisode,
            searchable = name.searchable
        )
    }

    private const val MAX_DEPTH = 8
}
