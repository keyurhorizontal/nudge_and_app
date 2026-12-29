package app.nudge.data

import android.content.Context
import androidx.room.*
import app.nudge.domain.RepeatRule
import kotlinx.coroutines.flow.Flow
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

fun LocalDateTime.millis(): Long = atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
fun Long.ldt(): LocalDateTime = LocalDateTime.ofInstant(Instant.ofEpochMilli(this), ZoneId.systemDefault())

/** One reminder. For repeating ones, `at` is the current/next occurrence and `fired` counts occurrences used. */
@Entity(tableName = "reminders")
data class Reminder(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val at: Long,
    val rule: String? = null,
    val phone: String? = null,
    val contactName: String? = null,
    val fired: Int = 0,
    val notifiedAt: Long? = null,
    val createdAt: Long = System.currentTimeMillis(),
    /** Own tone for this reminder (see Tones keys); null = the default from Settings. */
    val tone: String? = null,
) {
    @delegate:Ignore val repeat: RepeatRule? by lazy { RepeatRule.fromJson(rule) }
    val time: LocalDateTime get() = at.ldt()
}

@Entity(tableName = "done")
data class DoneItem(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val doneAt: Long,
    val at: Long,
    val phone: String? = null,
    val contactName: String? = null,
)

/** Something that happened on [day] (epoch day). Never rings, and stays until deleted. */
@Entity(tableName = "notes")
data class Note(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val body: String = "",
    val day: Long,
    val createdAt: Long = System.currentTimeMillis(),
) {
    val date: java.time.LocalDate get() = java.time.LocalDate.ofEpochDay(day)
}

/** What the app learned from past reminders with the same title. */
@Entity(tableName = "usage")
data class Usage(
    @PrimaryKey val key: String,
    val title: String,
    val timeMin: Int,
    val rule: String? = null,
    val phone: String? = null,
    val contactName: String? = null,
    val count: Int = 1,
    val lastUsed: Long = System.currentTimeMillis(),
)

@Dao
interface NudgeDao {
    @Query("SELECT * FROM reminders ORDER BY at") fun reminders(): Flow<List<Reminder>>
    @Query("SELECT * FROM done ORDER BY doneAt DESC") fun done(): Flow<List<DoneItem>>
    @Query("SELECT * FROM usage ORDER BY lastUsed DESC") fun usage(): Flow<List<Usage>>

    @Query("SELECT * FROM notes ORDER BY day DESC, createdAt DESC, id DESC") fun notes(): Flow<List<Note>>
    @Query("SELECT * FROM notes") suspend fun allNotes(): List<Note>
    @Query("SELECT * FROM notes WHERE id = :id") suspend fun note(id: Long): Note?
    @Upsert suspend fun upsert(n: Note): Long
    @Query("DELETE FROM notes WHERE id = :id") suspend fun deleteNote(id: Long)
    @Query("DELETE FROM notes") suspend fun wipeNotes()
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putNotes(l: List<Note>)
    @Transaction suspend fun replaceNotes(l: List<Note>) { wipeNotes(); putNotes(l) }

    @Query("SELECT * FROM reminders") suspend fun allReminders(): List<Reminder>
    @Query("SELECT * FROM done") suspend fun allDone(): List<DoneItem>
    @Query("SELECT * FROM usage") suspend fun allUsage(): List<Usage>
    @Query("SELECT * FROM reminders WHERE id = :id") suspend fun reminder(id: Long): Reminder?
    @Query("SELECT * FROM usage WHERE `key` = :key") suspend fun usage(key: String): Usage?

    @Insert suspend fun insert(r: Reminder): Long
    @Insert suspend fun insert(d: DoneItem): Long
    @Upsert suspend fun upsert(u: Usage)
    @Update suspend fun update(r: Reminder)
    @Query("DELETE FROM reminders WHERE id = :id") suspend fun deleteReminder(id: Long)
    @Query("DELETE FROM done WHERE id = :id") suspend fun deleteDone(id: Long)
    @Query("DELETE FROM done") suspend fun clearDone()
    @Query("DELETE FROM done WHERE doneAt < :before") suspend fun purgeDone(before: Long)

    @Query("DELETE FROM reminders") suspend fun wipeReminders()
    @Query("DELETE FROM usage") suspend fun wipeUsage()
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putReminders(l: List<Reminder>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putDone(l: List<DoneItem>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putUsage(l: List<Usage>)

    /** Undo / import: put back an exact copy of both lists. Notes are separate, so undoing a reminder never touches them. */
    @Transaction
    suspend fun replaceAll(r: List<Reminder>, d: List<DoneItem>) {
        wipeReminders(); clearDone(); putReminders(r); putDone(d)
    }
}

@Database(entities = [Reminder::class, DoneItem::class, Usage::class, Note::class], version = 3, exportSchema = true)
abstract class NudgeDb : RoomDatabase() {
    abstract fun dao(): NudgeDao

    companion object {
        @Volatile private var inst: NudgeDb? = null
        fun get(ctx: Context): NudgeDb = inst ?: synchronized(this) {
            inst ?: Room.databaseBuilder(ctx.applicationContext, NudgeDb::class.java, "nudge.db")
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3).build().also { inst = it }
        }

        /** 2.5: per-reminder tone. */
        val MIGRATION_1_2 = object : androidx.room.migration.Migration(1, 2) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE reminders ADD COLUMN tone TEXT")
            }
        }

        /** Notes. */
        val MIGRATION_2_3 = object : androidx.room.migration.Migration(2, 3) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `notes` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, " +
                    "`body` TEXT NOT NULL, `day` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL)")
            }
        }
    }
}
