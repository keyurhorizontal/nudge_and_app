package app.nudge.data

import android.app.backup.BackupAgent
import android.app.backup.BackupDataInput
import android.app.backup.BackupDataOutput
import android.app.backup.FullBackupDataOutput
import android.content.Context
import android.os.ParcelFileDescriptor

/**
 * Android gives apps no way to ask "did Google back me up?", so nudge notes it itself:
 * [NudgeBackupAgent] records the time each cloud backup runs (and a full Google storage).
 * Kept in its own prefs file "nudge_backup", which is NOT backed up, so a restored phone never shows the old phone's time.
 */
object BackupStatus {
    enum class Kind { OK, WAITING, OLD, FULL }
    data class Status(val kind: Kind, val last: Long?, val days: Int, val lastExport: Long?)

    private const val DAY = 24 * 3_600_000L
    const val OLD_AFTER_DAYS = 3

    private fun sp(ctx: Context) = ctx.applicationContext.getSharedPreferences("nudge_backup", Context.MODE_PRIVATE)

    // commit, not apply: the backup process can be stopped right after.
    @android.annotation.SuppressLint("ApplySharedPref")
    fun recordSuccess(ctx: Context) { sp(ctx).edit().putLong("last", System.currentTimeMillis()).remove("quota").commit() }
    @android.annotation.SuppressLint("ApplySharedPref")
    fun recordQuota(ctx: Context) { sp(ctx).edit().putLong("quota", System.currentTimeMillis()).commit() }
    fun recordExport(ctx: Context) { sp(ctx).edit().putLong("export", System.currentTimeMillis()).apply() }

    fun read(ctx: Context, now: Long = System.currentTimeMillis()): Status {
        val p = sp(ctx)
        // Tracking starts with this version, so an update doesn't claim "never backed up".
        if (!p.contains("since")) p.edit().putLong("since", now).apply()
        val since = p.getLong("since", now)
        val last = p.getLong("last", 0).takeIf { it > 0 }
        val quota = p.getLong("quota", 0).takeIf { it > 0 }
        val export = p.getLong("export", 0).takeIf { it > 0 }
        val kind = when {
            quota != null && (last == null || quota > last) -> Kind.FULL
            last != null -> if (now - last > OLD_AFTER_DAYS * DAY) Kind.OLD else Kind.OK
            now - since > OLD_AFTER_DAYS * DAY -> Kind.OLD
            else -> Kind.WAITING
        }
        val days = ((now - (last ?: since)) / DAY).toInt()
        return Status(kind, last, days, export)
    }

    /** Call at app start so the "no backup for 3 days" clock starts on install/update, not when Settings is first opened. */
    fun start(ctx: Context) { read(ctx) }
}

/** Auto Backup still does the work (rules in res/xml); this only notes when a cloud backup ran. */
class NudgeBackupAgent : BackupAgent() {
    override fun onBackup(oldState: ParcelFileDescriptor?, data: BackupDataOutput?, newState: ParcelFileDescriptor?) {}
    override fun onRestore(data: BackupDataInput?, appVersionCode: Int, newState: ParcelFileDescriptor?) {}

    override fun onFullBackup(data: FullBackupDataOutput) {
        super.onFullBackup(data)
        if (data.transportFlags and FLAG_DEVICE_TO_DEVICE_TRANSFER != 0) return // phone-to-phone copy, not a Google backup
        BackupStatus.recordSuccess(this)
    }

    override fun onQuotaExceeded(backupDataBytes: Long, quotaBytes: Long) = BackupStatus.recordQuota(this)
}
