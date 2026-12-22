package com.example.notecraft.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        NoteEntity::class,
        FolderEntity::class,
        SpaceFolderLinkEntity::class,
        SessionComparisonEntity::class,
        AgentReceipt::class,
    ],
    version = 7,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun agentReceipts(): AgentReceiptDao
    abstract fun noteDao(): NoteDao
    abstract fun folderDao(): FolderDao
    abstract fun spaceLocalDao(): SpaceLocalDao

    companion object {
        private val migration1To2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE notes_v2 (
                        id TEXT NOT NULL, userId TEXT NOT NULL, title TEXT NOT NULL, content TEXT NOT NULL,
                        category TEXT NOT NULL, pinned INTEGER NOT NULL, createdAt INTEGER NOT NULL,
                        updatedAt INTEGER NOT NULL, isDeleted INTEGER NOT NULL, dirty INTEGER NOT NULL,
                        reminderAt INTEGER, baseHash TEXT NOT NULL DEFAULT '', PRIMARY KEY(id, userId)
                    )
                """.trimIndent())
                db.execSQL("""
                    INSERT INTO notes_v2 (id,userId,title,content,category,pinned,createdAt,updatedAt,isDeleted,dirty,reminderAt)
                    SELECT id,userId,title,content,category,pinned,createdAt,updatedAt,isDeleted,dirty,reminderAt FROM notes
                """.trimIndent())
                db.execSQL("DROP TABLE notes")
                db.execSQL("ALTER TABLE notes_v2 RENAME TO notes")
                db.execSQL("CREATE INDEX index_notes_userId ON notes(userId)")
                db.execSQL("CREATE INDEX index_notes_updatedAt ON notes(updatedAt)")
            }
        }

        /** v3: bảng thư mục (chỉ thêm bảng mới, không đụng dữ liệu ghi chú). */
        private val migration2To3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS folders (
                        userId TEXT NOT NULL, name TEXT NOT NULL, color INTEGER NOT NULL,
                        createdAt INTEGER NOT NULL, PRIMARY KEY(userId, name)
                    )
                """.trimIndent())
            }
        }

        /**
         * v4: bỏ Firebase, đồng bộ qua PostgreSQL.
         * - Thư mục có id UUID, màu "#RRGGBB"; ghi chú trỏ tới thư mục bằng folderId (bỏ category).
         * - baseHash → version; thêm isPurged (xóa vĩnh viễn).
         * - uid Firebase cũ không dùng được nữa: mọi ghi chú/thư mục chuyển về chế độ không tài khoản,
         *   đăng nhập lại sẽ nhận và gửi chúng lên server mới (không mất ghi chú trên máy).
         */
        internal fun migration3To4(context: Context) = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val owners = mutableListOf<String>()
                db.query("SELECT DISTINCT userId FROM notes WHERE userId != ''").use { c ->
                    while (c.moveToNext()) owners += c.getString(0)
                }
                val uuid = "lower(hex(randomblob(4))) || '-' || lower(hex(randomblob(2))) || '-4' || " +
                    "substr(lower(hex(randomblob(2))), 2) || '-' || substr('89ab', abs(random()) % 4 + 1, 1) || " +
                    "substr(lower(hex(randomblob(2))), 2) || '-' || lower(hex(randomblob(6)))"
                val colors = FOLDER_COLORS.mapIndexed { i, hex -> "WHEN $i THEN '$hex'" }.joinToString(" ")

                db.execSQL("""
                    CREATE TABLE folders_v4 (
                        id TEXT NOT NULL, userId TEXT NOT NULL, name TEXT NOT NULL, colorHex TEXT,
                        createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL, isDeleted INTEGER NOT NULL,
                        dirty INTEGER NOT NULL, version INTEGER NOT NULL, PRIMARY KEY(id, userId)
                    )
                """.trimIndent())
                db.execSQL("""
                    INSERT INTO folders_v4 (id, userId, name, colorHex, createdAt, updatedAt, isDeleted, dirty, version)
                    SELECT $uuid, '', name, CASE MAX(color) $colors ELSE NULL END, MIN(createdAt), MIN(createdAt), 0, 1, 0
                    FROM (
                        SELECT name, color, createdAt FROM folders
                        UNION ALL SELECT category, NULL, createdAt FROM notes WHERE category != ''
                    ) GROUP BY name COLLATE NOCASE
                """.trimIndent())
                db.execSQL("""
                    CREATE TABLE notes_v4 (
                        id TEXT NOT NULL, userId TEXT NOT NULL, title TEXT NOT NULL, content TEXT NOT NULL,
                        folderId TEXT, pinned INTEGER NOT NULL, createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL,
                        isDeleted INTEGER NOT NULL, isPurged INTEGER NOT NULL, dirty INTEGER NOT NULL,
                        version INTEGER NOT NULL, reminderAt INTEGER, PRIMARY KEY(id, userId)
                    )
                """.trimIndent())
                db.execSQL("""
                    INSERT OR IGNORE INTO notes_v4 (id, userId, title, content, folderId, pinned, createdAt, updatedAt,
                        isDeleted, isPurged, dirty, version, reminderAt)
                    SELECT n.id, '', n.title, n.content,
                        (SELECT f.id FROM folders_v4 f WHERE f.name = n.category COLLATE NOCASE),
                        n.pinned, n.createdAt, n.updatedAt, n.isDeleted, 0, 1, 0, n.reminderAt
                    FROM notes n ORDER BY n.updatedAt DESC
                """.trimIndent())
                db.execSQL("DROP TABLE notes")
                db.execSQL("DROP TABLE folders")
                db.execSQL("ALTER TABLE notes_v4 RENAME TO notes")
                db.execSQL("ALTER TABLE folders_v4 RENAME TO folders")
                db.execSQL("CREATE INDEX index_notes_userId ON notes(userId)")
                db.execSQL("CREATE INDEX index_notes_updatedAt ON notes(updatedAt)")
                db.execSQL("CREATE INDEX index_notes_folderId ON notes(folderId)")
                // Ảnh của tài khoản cũ đi theo ghi chú về chế độ không tài khoản.
                com.example.notecraft.data.sync.movePhotos(context, owners, to = "")
            }
        }

        /** v5: chia sẻ ghi chú. Ghi chú cũ đều là của chính mình (access = owner). */
        private val migration4To5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE notes ADD COLUMN access TEXT NOT NULL DEFAULT 'owner'")
                db.execSQL("ALTER TABLE notes ADD COLUMN sharedBy TEXT")
            }
        }

        /** v6: ánh xạ cục bộ Thư mục ↔ Phòng và bộ nhớ đệm kết quả đối chiếu Buổi. */
        internal val migration6To7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS agent_receipts (
                        userId TEXT NOT NULL, outputId TEXT NOT NULL, ids TEXT NOT NULL,
                        alarms TEXT NOT NULL, confirmed INTEGER NOT NULL, PRIMARY KEY(userId, outputId)
                    )""".trimIndent(),
                )
            }
        }

        internal val migration5To6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `space_folder_links` (
                        `userId` TEXT NOT NULL,
                        `spaceId` TEXT NOT NULL,
                        `spaceName` TEXT NOT NULL,
                        `memberCount` INTEGER NOT NULL,
                        `folderId` TEXT NOT NULL,
                        `pendingSync` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`userId`, `spaceId`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_space_folder_links_userId_folderId` ON `space_folder_links` (`userId`, `folderId`)",
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `session_comparisons` (
                        `userId` TEXT NOT NULL,
                        `sessionId` TEXT NOT NULL,
                        `noteId` TEXT NOT NULL,
                        `noteVersion` INTEGER NOT NULL,
                        `noteHash` TEXT NOT NULL,
                        `masterVersion` INTEGER NOT NULL,
                        `masterHash` TEXT NOT NULL,
                        `matchesJson` TEXT NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`userId`, `sessionId`, `noteId`)
                    )
                    """.trimIndent(),
                )
            }
        }

        /** Màu chữ của bảng màu thư mục (khớp FolderPalette), dùng làm colorHex khi gửi lên server. */
        val FOLDER_COLORS = listOf("#2E6B34", "#AD1F55", "#B93E0C", "#8A5F00", "#0F6E66", "#1D4FC4", "#6A2BCB", "#475569")

        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "notecraft.db")
                .addMigrations(migration1To2, migration2To3, migration3To4(context.applicationContext), migration4To5, migration5To6, migration6To7)
                .build()
    }
}
