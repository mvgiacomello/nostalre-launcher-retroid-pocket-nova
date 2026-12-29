package io.github.siklyde.nostalre

import android.app.Activity
import android.app.ActivityManager
import android.content.Context
import android.content.Intent

/** Getting back to the game: a running one is resumed, not covered or started twice; else the last character is offered. */
object GameSession {
	private const val KEY_CHARACTER = "character"
	private const val KEY_CONTINUE = "continue"

	/** What a new hub activity does. */
	enum class Entry { HUB, STEP_ASIDE, CHOOSE_FOLDER }

	/**
	 * For an activity started with [action], [root] of its task or above others: a launcher (or ES-DE) that starts the
	 * app with an intent of its own puts a second hub on top of the running game, which only has to go away again.
	 */
	fun entry( action: String?, root: Boolean ) = when {
		action == MainActivity.ACTION_CHOOSE_DIR -> Entry.CHOOSE_FOLDER
		root -> Entry.HUB
		else -> Entry.STEP_ASIDE
	}

	/** Brings the app to the front as its icon does: with whatever is on top, the game when it runs. */
	fun resumeIntent( context: Context ): Intent = Intent( Intent.ACTION_MAIN )
		.addCategory( Intent.CATEGORY_LAUNCHER )
		.setClass( context, MainActivity::class.java )
		.addFlags( Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED )

	/** Setup's folder step, in the running hub: the game above it is closed. */
	fun chooseFolderIntent( context: Context ): Intent = Intent( context, MainActivity::class.java )
		.setAction( MainActivity.ACTION_CHOOSE_DIR )
		.addFlags( Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP )

	/** Whether the game is still open somewhere in the app's tasks, under the hub or beside it. */
	fun open( context: Context ): Boolean = runCatching {
		context.getSystemService( ActivityManager::class.java ).appTasks.any { task ->
			val info = task.taskInfo
			info.topActivity?.className == GameActivity::class.java.name ||
				( info.baseActivity?.className == MainActivity::class.java.name && info.numActivities > 1 )
		}
	}.getOrDefault( false )

	/** To the front if it is open, else a new one. */
	fun show( activity: Activity ) = activity.startActivity(
		Intent( activity, GameActivity::class.java ).addFlags( Intent.FLAG_ACTIVITY_REORDER_TO_FRONT ) )

	/** The character last played in this world, 0 for none. */
	fun character( context: Context ): Int = World.current( context ).prefs( context, "session" ).getInt( KEY_CHARACTER, 0 )

	fun played( context: Context, charId: Int ) = World.current( context ).prefs( context, "session" ).edit().putInt( KEY_CHARACTER, charId ).apply()

	/** Whether starting the app goes on with the character last played, without a stop at the hub. */
	fun continues( context: Context ): Boolean = prefs( context ).getBoolean( KEY_CONTINUE, false )

	fun setContinues( context: Context, on: Boolean ) = prefs( context ).edit().putBoolean( KEY_CONTINUE, on ).apply()

	fun forget( context: Context, world: World = World.current( context ) ) = world.prefs( context, "session" ).edit().remove( KEY_CHARACTER ).apply()

	private fun prefs( context: Context ) = context.getSharedPreferences( "session", Context.MODE_PRIVATE )
}
