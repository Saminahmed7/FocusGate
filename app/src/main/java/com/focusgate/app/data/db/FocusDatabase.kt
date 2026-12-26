package com.focusgate.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import com.focusgate.app.data.model.ActivePass
import com.focusgate.app.data.model.CooldownEntry
import com.focusgate.app.data.model.DailyUsageRecord
import com.focusgate.app.data.model.FocusRule
import com.focusgate.app.data.model.GateLogEntry
import com.focusgate.app.data.model.PolicyStatus
import com.focusgate.app.data.model.TargetType

class FocusTypeConverters {
    @TypeConverter
    fun fromTargetType(value: TargetType): String = value.name

    @TypeConverter
    fun toTargetType(value: String): TargetType = runCatching { TargetType.valueOf(value) }.getOrDefault(TargetType.APP)

    @TypeConverter
    fun fromPolicyStatus(value: PolicyStatus): String = value.name

    @TypeConverter
    fun toPolicyStatus(value: String): PolicyStatus = runCatching { PolicyStatus.valueOf(value) }.getOrDefault(PolicyStatus.UNREVIEWED)
}

@Database(
    entities = [
        FocusRule::class,
        DailyUsageRecord::class,
        ActivePass::class,
        CooldownEntry::class,
        GateLogEntry::class
    ],
    version = 1,
    exportSchema = false
)
@TypeConverters(FocusTypeConverters::class)
abstract class FocusDatabase : RoomDatabase() {
    abstract fun focusDao(): FocusDao

    companion object {
        @Volatile
        private var INSTANCE: FocusDatabase? = null

        fun getInstance(context: Context): FocusDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    FocusDatabase::class.java,
                    "focusgate.db"
                )
                    .fallbackToDestructiveMigration()
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
