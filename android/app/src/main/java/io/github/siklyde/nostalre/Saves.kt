package io.github.siklyde.nostalre

import android.content.Context
import android.net.Uri
import android.os.Environment
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** A [World]'s save ([SaveStore]) with its backups, and the hub's picks that go with it. The current world's, unless told. */
object Saves {
	/** Below this the servers may soon be unable to write the save */
	const val LOW_SPACE = 64L * 1024 * 1024

	private const val KEY_LAST = "last_backup"
	private const val KEY_ERROR = "backup_error"

	fun store( context: Context, world: World = World.current( context ) ) =
		SaveStore( SaveDb.file( context, world ), File( context.cacheDir, world.named( "save" ) ), world.era )

	/** The app players have; a test build installs beside it with a longer ID ([folder]) */
	private const val APP_ID = "com.nostalre.nova"

	/**
	 * The folder in the shared storage that [appId]'s backups go to. One for each app: with a shared one, a test app
	 * would offer the player's characters as its own, and its backups would push the player's out ([Backups.expired]).
	 */
	fun folder( appId: String ): String = when {
		appId == APP_ID -> "nostalRE Nova"
		appId.startsWith( "$APP_ID." ) -> "nostalRE Nova ${appId.removePrefix( "$APP_ID." )}"
		else -> "nostalRE Nova ($appId)"
	}

	/** Where the rolling backups go: the shared storage, which outlives the app; its own files only without access to that. */
	fun backups( context: Context, world: World = World.current( context ) ): File =
		if( Environment.isExternalStorageManager() ) File( Environment.getExternalStorageDirectory(), "${folder( context.packageName )}/${world.named( "saves" )}" )
		else File( context.filesDir, world.named( "backups" ) )

	fun lowSpace( context: Context ) = context.filesDir.usableSpace < LOW_SPACE

	private fun info( context: Context, world: World ) = { heroes: List<BackupInfo.Hero> ->
		val version = context.packageManager.getPackageInfo( context.packageName, 0 ).versionName ?: "?"
		BackupInfo( Date(), version, SaveSchema.VERSION, world.era, heroes, ServerConf.picks( context, world ) )
	}

	/** A rolling backup; its outcome is remembered for the settings ([lastBackup]). Throws what went wrong. */
	fun snapshot( context: Context, reason: Backups.Reason, world: World = World.current( context ) ): File? {
		val prefs = prefs( context, world )
		return try {
			store( context, world ).snapshot( backups( context, world ), reason, info( context, world ) ).also {
				prefs.edit().putLong( KEY_LAST, System.currentTimeMillis() ).remove( KEY_ERROR ).apply()
			}
		} catch( e: Exception ) {
			prefs.edit().putString( KEY_ERROR, e.message ?: e.toString() ).apply()
			throw e
		}
	}

	/** When the save was last backed up (or found unchanged since), and what went wrong after that, if anything did. */
	fun lastBackup( context: Context ): Pair<Date?, String?> = prefs( context, World.current( context ) ).let { prefs ->
		prefs.getLong( KEY_LAST, 0 ).takeIf { it > 0 }?.let { Date( it ) } to prefs.getString( KEY_ERROR, null )
	}

	/**
	 * Every world's save with characters in it, whole, into the file the player picked. The worlds left out and why: the
	 * one not being played can't be opened, which must not keep the other from being exported.
	 */
	fun export( context: Context, to: Uri ): Map<World, String> {
		val file = File( context.cacheDir, "save/export.zip" )
		try {
			val left = export( context, file )
			// "wt": a longer file of that name must not keep its old end
			val out = context.contentResolver.openOutputStream( to, "wt" ) ?: throw IOException( "the chosen file can't be written" )
			out.use { file.inputStream().use { from -> from.copyTo( it ) } }
			return left
		} finally {
			file.delete()
		}
	}

	fun export( context: Context, file: File ): Map<World, String> {
		val current = World.current( context )
		val left = mutableMapOf<World, String>()
		val worlds = World.entries.filter { world ->
			if( world == current || !SaveDb.file( context, world ).isFile )
				return@filter world == current
			// opened and copied once to know: half way through the file is too late to leave it out
			runCatching {
				val store = store( context, world )
				store.withCopy( info( context, world ) ) { _, _ -> }
				store.heroes().isNotEmpty()
			}.getOrElse { error -> left[world] = error.message ?: error.toString(); false }
		}
		// an empty world being played is no reason to put the other one second
		val filled = worlds.filter { it != current || worlds.size == 1 || store( context, it ).heroes().isNotEmpty() }
		fun write( rest: List<World>, copies: List<Pair<File, BackupInfo>> ) {
			val world = rest.firstOrNull() ?: return BackupFile.write( file, copies )
			store( context, world ).withCopy( info( context, world ) ) { copy, about -> write( rest.drop( 1 ), copies + ( copy to about ) ) }
		}
		write( filled, emptyList() )
		return left
	}

	/** The file the player picked, checked and ready for [replace]: a save for each world in it. */
	fun inspect( context: Context, from: Uri ): Map<World, SaveStore.Candidate> {
		val file = File( context.cacheDir, "save/picked" ).apply { parentFile?.mkdirs() }
		try {
			val input = context.contentResolver.openInputStream( from ) ?: throw SaveException( "The chosen file can't be read." )
			input.use { FileOutputStream( file ).use { out -> it.copyTo( out ) } }
			return inspect( context, file )
		} finally {
			file.delete()
		}
	}

	/** A bare database does not say which world it is from: it is taken for the current one's. */
	fun inspect( context: Context, file: File ): Map<World, SaveStore.Candidate> {
		val worlds = BackupFile.folders( file ).associateBy { folder ->
			runCatching { BackupFile.info( file, folder ).era }.getOrNull()?.let { era ->
				World.of( era ) ?: throw SaveException( "This save is from a world this app doesn't know ($era). Update the app first." )
			} ?: World.current( context )
		}
		val here = worlds.filterKeys { it.available( context ) }
		if( here.isEmpty() )
			throw SaveException( "This save is from the ${worlds.keys.joinToString { it.label }} world, which this version of the app doesn't have." )
		return here.mapValues { ( world, folder ) -> store( context, world ).inspect( file, folder ) }
	}

	fun replace( context: Context, candidate: SaveStore.Candidate, world: World = World.current( context ) ) = replace( context, mapOf( world to candidate ) )

	/**
	 * Each of [candidates] in place of its world's save, with the picks and the account name that came with it. The
	 * servers must be stopped. The saves they replace are backed up first, or kept as they are when they can't be opened
	 * ([keep]). What can go wrong goes wrong before the first one is touched.
	 */
	fun replace( context: Context, candidates: Map<World, SaveStore.Candidate> ) {
		for( ( world, candidate ) in candidates ) {
			Installer.upgrade( context, candidate, world )
			when( store( context, world ).check() ) {
				SaveStore.Health.Ok -> snapshot( context, Backups.Reason.IMPORT, world )
				SaveStore.Health.Missing -> Unit
				else -> keep( context, world )
			}
		}
		candidates.forEach { ( world, candidate ) -> swap( context, candidate, world ) }
	}

	private fun swap( context: Context, candidate: SaveStore.Candidate, world: World ) {
		store( context, world ).replace( candidate )
		candidate.info?.let { ServerConf.restore( context, it.picks, world ) }
		Account.adopt( context, ( candidate.info?.picks?.get( "account" )?.get( "group" ) as? Int )?.let { Account.Group.picked( it ) }, world )
		// the pictures are by character number, which someone else has in this save
		world.snapshots( context ).deleteRecursively()
		GameSession.forget( context, world )
		Installer.upgraded( context, world )
	}

	/** A save this app can't open, damaged or newer, into the backup folder: a tool or a newer app may still read it. */
	private fun keep( context: Context, world: World ) = store( context, world ).copyRaw(
		File( backups( context, world ), "unopened-${SimpleDateFormat( "yyyyMMdd-HHmmss", Locale.ROOT ).format( Date() )}" ) )

	/** Gives up on a save that can't be opened ([keep]s it): the next start makes a new one. The servers must be stopped. */
	fun abandon( context: Context ) {
		keep( context, World.current( context ) )
		store( context ).putAway()
		Account.forget( context )
		Paths( context ).snapshots.deleteRecursively()
		GameSession.forget( context )
	}

	/** The backups that can be restored here, newest first, with what they hold; unreadable ones are left out. */
	fun restorable( context: Context ): List<Pair<File, BackupInfo>> = Backups.list( backups( context ) )
		.mapNotNull { file -> runCatching { file to BackupFile.info( file ) }.getOrNull() }
		.filter { ( _, info ) -> info.schema <= SaveSchema.VERSION && info.era == World.current( context ).era }

	private fun prefs( context: Context, world: World ) = world.prefs( context, "saves" )
}
