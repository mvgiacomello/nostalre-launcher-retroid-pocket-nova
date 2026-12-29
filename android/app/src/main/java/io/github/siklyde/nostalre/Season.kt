package io.github.siklyde.nostalre

import java.time.LocalDate
import java.time.MonthDay

/**
 * The official servers' seasonal events this one can run: [file] in npc/events. None of them checks the date itself;
 * some need items and monsters the Classic world lacks.
 */
enum class Season( val label: String, val file: String? = null, private val renewalOnly: Boolean = false ) {
	OFF( "Off" ),
	BY_DATE( "By date" ),
	VALENTINE( "Valentine", "valentinesday_2009" ),
	EASTER( "Easter", "easter_2010", renewalOnly = true ),
	HALLOWEEN( "Halloween", "halloween_2013", renewalOnly = true ),
	CHRISTMAS( "Christmas", "christmas_2013", renewalOnly = true );

	fun inWorld( world: World ) = world == World.RENEWAL || !renewalOnly

	/** The event to run on [today], or none. */
	fun running( today: LocalDate ): Season? = when( this ) {
		OFF -> null
		BY_DATE -> on( today )
		else -> this
	}

	companion object {
		/** About as long as the official servers ran them. */
		fun on( day: LocalDate ): Season? {
			val date = MonthDay.from( day )
			val easter = easter( day.year )
			return when {
				date >= MonthDay.of( 12, 1 ) || date <= MonthDay.of( 1, 6 ) -> CHRISTMAS
				date >= MonthDay.of( 10, 15 ) && date <= MonthDay.of( 11, 7 ) -> HALLOWEEN
				date >= MonthDay.of( 2, 7 ) && date <= MonthDay.of( 2, 21 ) -> VALENTINE
				day >= easter.minusDays( 7 ) && day <= easter.plusDays( 7 ) -> EASTER
				else -> null
			}
		}

		/** Easter Sunday (the Gregorian calendar's, by the Meeus/Jones/Butcher method). */
		fun easter( year: Int ): LocalDate {
			val a = year % 19
			val b = year / 100
			val c = year % 100
			val h = ( 19 * a + b - b / 4 - ( b - ( b + 8 ) / 25 + 1 ) / 3 + 15 ) % 30
			val l = ( 32 + 2 * ( b % 4 ) + 2 * ( c / 4 ) - h - c % 4 ) % 7
			val m = ( a + 11 * h + 22 * l ) / 451
			val n = h + l - 7 * m + 114
			return LocalDate.of( year, n / 31, n % 31 + 1 )
		}
	}
}
