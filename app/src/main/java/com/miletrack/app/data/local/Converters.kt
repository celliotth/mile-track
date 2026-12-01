package com.miletrack.app.data.local

import androidx.room.TypeConverter
import com.miletrack.app.domain.model.DriveCategory
import com.miletrack.app.domain.model.RuleAnchor

class Converters {
    @TypeConverter
    fun fromDriveCategory(value: DriveCategory): String = value.name

    @TypeConverter
    fun toDriveCategory(value: String): DriveCategory = DriveCategory.valueOf(value)

    @TypeConverter
    fun fromRuleAnchor(value: RuleAnchor): String = value.name

    @TypeConverter
    fun toRuleAnchor(value: String): RuleAnchor = RuleAnchor.valueOf(value)
}