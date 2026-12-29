package com.ilsecondodasinistra.parakeet.sync

import com.ilsecondodasinistra.parakeet.data.SettingsRepository
import kotlinx.serialization.json.Json
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton

/** Backup in one `.parakeet` file. Restoring merges (it never wipes what is newer here). */
@Singleton
class BackupManager @Inject constructor(
    private val store: RoomSyncStore,
    private val settings: SettingsRepository,
    private val clock: Clock,
) {
    suspend fun export(): String = BackupCodec.encode(
        BackupFile(createdAt = clock.millis(), state = store.fullSnapshot(), device = DeviceSettings(settings.deviceValues())),
    )

    /** Number of things changed, or why the file is not usable. */
    suspend fun restore(text: String): Result<Int> {
        val file = BackupCodec.decode(text).getOrElse { return Result.failure(it) }
        val changed = store.apply(BackupCodec.restored(store.fullSnapshot(), file))
        settings.applyDeviceValues(file.device.values, onlyMissing = true)
        return Result.success(changed)
    }
}

/** The backup file itself: how it is written, which files are accepted and what restoring one leads to. */
object BackupCodec {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = true }

    fun encode(file: BackupFile): String = json.encodeToString(BackupFile.serializer(), file)

    /** The file, or why it is not usable (the message is `unreadable`, `format` or `newer`). */
    fun decode(text: String): Result<BackupFile> {
        val file = try { json.decodeFromString(BackupFile.serializer(), text) } catch (_: Exception) {
            return Result.failure(IllegalArgumentException("unreadable"))
        }
        if (file.format != BackupFile.FORMAT) return Result.failure(IllegalArgumentException("format"))
        if (file.version > BackupFile.VERSION) return Result.failure(IllegalArgumentException("newer"))
        return Result.success(file)
    }

    /** [local] with what [file] has newer. */
    fun restored(local: SyncState, file: BackupFile): SyncState = local.mergedWith(file.state).withExclusiveDays()
}
