package com.stayhard.app.data.db

import androidx.room.TypeConverter
import java.time.LocalDate

/** Local dates are stored as ISO-8601 text (yyyy-MM-dd): no time zone, sortable, readable in JSON. */
class Converters {
    @TypeConverter fun fromDate(d: LocalDate?): String? = d?.toString()
    @TypeConverter fun toDate(s: String?): LocalDate? = s?.let(LocalDate::parse)
}
