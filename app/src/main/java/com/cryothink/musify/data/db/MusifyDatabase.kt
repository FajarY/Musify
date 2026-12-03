package com.cryothink.musify.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [PlaylistEntity::class, TrackEntity::class, PlaylistTrackRef::class],
    version = 2,
    exportSchema = false,
)
abstract class MusifyDatabase : RoomDatabase() {
    abstract fun playlists(): PlaylistDao
    abstract fun tracks(): TrackDao
    abstract fun refs(): PlaylistTrackDao

    companion object {
        fun create(context: Context): MusifyDatabase =
            Room.databaseBuilder(context, MusifyDatabase::class.java, "musify.db")
                .addMigrations(MIGRATION_1_2)
                .build()

        /** v2: optional downloaded video per song. Existing library is kept as-is. */
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tracks ADD COLUMN videoPath TEXT DEFAULT NULL")
                db.execSQL("ALTER TABLE tracks ADD COLUMN videoSize INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE tracks ADD COLUMN videoHeight INTEGER NOT NULL DEFAULT 0")
            }
        }
    }
}
