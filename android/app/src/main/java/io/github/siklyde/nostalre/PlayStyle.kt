package io.github.siklyde.nostalre

import android.content.Context

/**
 * How the world treats its one player, as a set of [ServerSettings] picks: asked once in a new world, changed in the
 * settings. Every setting of it can still be changed by hand; the values are then no style's ([of]).
 */
enum class PlayStyle( val label: String, val about: String, private val rates: Rates, private val explorer: Boolean, private val mvpRoom: Boolean ) {
	CLASSIC( "Classic feel", "The official rates and death penalty. You earn your travels: Warpras only take you where you have been.",
		Rates( base = 1, quest = 1, drops = 1, cards = 1, penalty = 100, bosses = 1 ), explorer = true, mvpRoom = false ),
	SOLO( "Solo Adventure", "Made for playing alone: 5x EXP, 3x drops, 5x cards, 3x quest EXP, no death penalty.",
		Rates( base = 5, quest = 3, drops = 3, cards = 5, penalty = 0, bosses = 2 ), explorer = false, mvpRoom = false ),
	WEEKEND( "Weekend Hero", "See it all quickly: 25x EXP and cards, 10x drops and quest EXP, no death penalty, and the MVP Room.",
		Rates( base = 25, quest = 10, drops = 10, cards = 25, penalty = 0, bosses = 5 ), explorer = false, mvpRoom = true );

	private class Rates( val base: Int, val quest: Int, val drops: Int, val cards: Int, val penalty: Int, val bosses: Int )

	/** [values] with this style's own picks; the rest stay. */
	fun apply( values: ServerSettings.Values ): ServerSettings.Values = values
		.with( ServerSettings.BASE_EXP, rates.base ).with( ServerSettings.JOB_EXP, rates.base ).with( ServerSettings.QUEST_EXP, rates.quest )
		.with( ServerSettings.ITEM_DROPS, rates.drops ).with( ServerSettings.CARD_DROPS, rates.cards )
		.with( ServerSettings.DEATH_PENALTY, rates.penalty ).with( ServerSettings.BOSS_RESPAWN, rates.bosses )
		.with( ServerSettings.EXPLORER_WARPER, explorer ).with( ServerSettings.MVP_ROOM, mvpRoom )

	companion object {
		val RECOMMENDED = SOLO
		private const val KEY_ASKED = "asked"

		/** The style [values] are, or null for the player's own mix. */
		fun of( values: ServerSettings.Values ): PlayStyle? = entries.firstOrNull { it.apply( values ) == values }

		/** Whether a new world still has to ask: never again once answered, nor of someone who has characters. */
		fun asked( context: Context ) = prefs( context ).getBoolean( KEY_ASKED, false )

		fun markAsked( context: Context ) = prefs( context ).edit().putBoolean( KEY_ASKED, true ).apply()

		private fun prefs( context: Context ) = context.getSharedPreferences( "play_style", Context.MODE_PRIVATE )
	}
}
