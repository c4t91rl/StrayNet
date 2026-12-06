package com.meow.straynet.data.db

import android.content.ContentValues
import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import android.database.sqlite.SQLiteDatabase
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        FamilyMemberEntity::class,
        MessageEntity::class,
        PointOfInterestEntity::class,
        AnchorEntity::class,
        SentTextMessageEntity::class,
    ],
    version = 5,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun familyMemberDao(): FamilyMemberDao
    abstract fun messageDao(): MessageDao
    abstract fun pointOfInterestDao(): PointOfInterestDao
    abstract fun anchorDao(): AnchorDao
    abstract fun sentTextMessageDao(): SentTextMessageDao

    companion object {
        fun build(context: Context): AppDatabase =
            Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "straynet.db")
                // Pre-release demo project, no shipped installs to preserve: rather than hand-write
                // a migration for the points_of_interest GPS/TTL columns added after v1, just rebuild
                // the local (purely cached/derivable) database on a schema bump.
                .fallbackToDestructiveMigration()
                .addCallback(object : Callback() {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        super.onCreate(db)
                        // Seed demo anchors referenced by the live-demo "Simulate passing a node" button.
                        DemoAnchors.SEED.forEach { anchor ->
                            val values = ContentValues().apply {
                                put("hash", anchor.hash)
                                put("displayName", anchor.displayName)
                            }
                            db.insert("anchors", SQLiteDatabase.CONFLICT_IGNORE, values)
                        }
                    }
                })
                .build()
    }
}

/** Fixed demo anchor hashes used by the jury-facing Live Demo Simulation panel. */
object DemoAnchors {
    const val SCHRON_POLITECHNIKA = 0x402A1001L
    const val SZPITAL_WOJEWODZKI = 0x402A1002L
    const val STACJA_402 = 0x402A1402L

    val SEED = listOf(
        AnchorEntity(SCHRON_POLITECHNIKA, "Schron Politechnika"),
        AnchorEntity(SZPITAL_WOJEWODZKI, "Szpital Wojewódzki"),
        AnchorEntity(STACJA_402, "Stacja Nadawcza #402"),
    )
}
