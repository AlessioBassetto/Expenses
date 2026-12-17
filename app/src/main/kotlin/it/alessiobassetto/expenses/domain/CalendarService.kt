package it.alessiobassetto.expenses.domain

import it.alessiobassetto.expenses.data.db.AppDatabase
import it.alessiobassetto.expenses.data.repository.SettingKeys
import it.alessiobassetto.expenses.data.repository.SettingsRepository
import it.alessiobassetto.expenses.engine.calendar.ItalianCalendar
import it.alessiobassetto.expenses.engine.calendar.Paydays

/** Calendario italiano con il patrono scelto e giorni di paga con le correzioni dei singoli mesi. */
class CalendarService(private val db: AppDatabase, private val settings: SettingsRepository) {

    suspend fun calendar(): ItalianCalendar =
        ItalianCalendar(ItalianCalendar.parsePatronDay(settings.get(SettingKeys.PATRON_DAY)))

    suspend fun paydays(): Paydays {
        val overrides = db.salaryMonthDao().getPaydayOverrides()
            .mapNotNull { month -> month.paydayOverride?.let { month.yearMonth to it } }
            .toMap()
        return Paydays(calendar(), overrides)
    }
}
