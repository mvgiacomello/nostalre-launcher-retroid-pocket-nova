package io.github.siklyde.nostalre

import android.content.Context
import android.content.SharedPreferences
import java.io.File

/**
 * The two games rAthena knows, each a world of its own: its servers (the era is compiled into them), its save and
 * backups, its settings and account. Nothing goes from one to the other. The world being played ([current]) only
 * changes while the servers are stopped ([switch]).
 */
enum class World(
	/** rAthena's word for it, in the client's config and in backups */
	val era: String,
	val label: String,
	val about: String,
	/** What tells this world's folders and settings from [RENEWAL]'s, which keep the names from before there were two */
	private val suffix: String,
) {
	RENEWAL( "renewal", "Renewal", "The game as it is today: third and fourth jobs, Dorams, levels past 99 and the newest maps and quests.", "" ),
	CLASSIC( "classic", "Classic", "The game before 2010: up to level 99 and the transcendent jobs, with the old damage, stats and monsters.", "-classic" );

	/** The world's save folder: the servers keep ragnarok.db in it. */
	fun saveDir( context: Context ): File = Paths( context ).save.let { if( this == RENEWAL ) it else File( it, era ) }

	/** [name] for this world: a folder, a program or a settings file. */
	fun named( name: String ) = "$name$suffix"

	fun prefs( context: Context, name: String ): SharedPreferences = context.getSharedPreferences( named( name ), Context.MODE_PRIVATE )

	/** rAthena's program for [server] ("map-server") as the APK packs it: Android unpacks only lib*.so. */
	fun program( server: String ) = "lib${named( server ).replace( "-", "" )}.so"

	/** Whether this APK has the world's servers. */
	fun available( context: Context ) = this == RENEWAL ||
		listOf( "login-server", "char-server", "map-server" ).all { File( Paths( context ).bin, program( it ) ).isFile }

	/** The characters' pictures while another world is played: the game itself knows only [Paths.snapshots]. */
	private fun parkedSnapshots( context: Context ) = File( context.filesDir, "snapshots-$era" )

	/** The characters' pictures, wherever they are now. */
	fun snapshots( context: Context ): File = if( snapshotsOwner( context ) == this ) Paths( context ).snapshots else parkedSnapshots( context )

	companion object {
		private const val KEY = "world"
		private const val KEY_SNAPSHOTS = "snapshots"

		/** The worlds this APK can run: with one there is nothing to choose. */
		fun choices( context: Context ) = entries.filter { it.available( context ) }

		fun of( era: String ): World? = entries.firstOrNull { it.era == era }

		/** The world to play. An APK without its servers plays Renewal; the other one's characters wait for one that has them. */
		fun current( context: Context ): World =
			entries.firstOrNull { it.name == state( context ).getString( KEY, null ) }?.takeIf { it.available( context ) } ?: RENEWAL

		/** Plays [world] from now on. The servers and the game must be stopped. */
		fun switch( context: Context, world: World ) {
			state( context ).edit().putString( KEY, world.name ).commit()
			settle( context )
		}

		/**
		 * Gives the current world its characters' pictures: both number their characters from 150000. Before the hub
		 * shows, as well as in [switch]: one cut short is finished here.
		 */
		fun settle( context: Context ) {
			val world = current( context )
			val owner = snapshotsOwner( context )
			if( owner == world )
				return
			val shown = Paths( context ).snapshots
			val parked = owner.parkedSnapshots( context )
			// there from the first step on, also when there is nothing to put in it: what is shown is then [world]'s
			if( !parked.exists() && !shown.renameTo( parked ) )
				parked.mkdirs()
			world.parkedSnapshots( context ).renameTo( shown )
			state( context ).edit().putString( KEY_SNAPSHOTS, world.name ).commit()
		}

		private fun snapshotsOwner( context: Context ) =
			entries.firstOrNull { it.name == state( context ).getString( KEY_SNAPSHOTS, null ) } ?: RENEWAL

		private fun state( context: Context ) = context.getSharedPreferences( "world", Context.MODE_PRIVATE )
	}
}
