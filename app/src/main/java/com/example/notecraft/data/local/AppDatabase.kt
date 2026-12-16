package com.example.notecraft.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(entities = [NoteEntity::class, FolderEntity::class], version = 3, exportSchema = true)
abstract class AppDatabase : RoomDatabase() {
    abstract fun noteDao(): NoteDao
    abstract fun folderDao(): FolderDao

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

        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "notecraft.db")
                .addMigrations(migration1To2, migration2To3)
                .build()
    }
}
