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

/** This app's save ([SaveStore]) with its backups, and the hub's picks that go with it. */
object Saves {
	/** Below this the servers may soon be unable to write the save */
	const val LOW_SPACE = 64L * 1024 * 1024

	private const val KEY_LAST = "last_backup"
	private const val KEY_ERROR = "backup_error"

	fun store( context: Context ) = SaveStore( SaveDb.file( context ), File( context.cacheDir, "save" ) )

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
	fun backups( context: Context ): File =
		if( Environment.isExternalStorageManager() ) File( Environment.getExternalStorageDirectory(), "${folder( context.packageName )}/saves" )
		else File( context.filesDir, "backups" )

	fun lowSpace( context: Context ) = context.filesDir.usableSpace < LOW_SPACE

	private fun info( context: Context ) = { heroes: List<BackupInfo.Hero> ->
		val version = context.packageManager.getPackageInfo( context.packageName, 0 ).versionName ?: "?"
		BackupInfo( Date(), version, SaveSchema.VERSION, "renewal", heroes, ServerConf.picks( context ) )
	}

	/** A rolling backup; its outcome is remembered for the settings ([lastBackup]). Throws what went wrong. */
	fun snapshot( context: Context, reason: Backups.Reason ): File? {
		val prefs = prefs( context )
		return try {
			store( context ).snapshot( backups( context ), reason, info( context ) ).also {
				prefs.edit().putLong( KEY_LAST, System.currentTimeMillis() ).remove( KEY_ERROR ).apply()
			}
		} catch( e: Exception ) {
			prefs.edit().putString( KEY_ERROR, e.message ?: e.toString() ).apply()
			throw e
		}
	}

	/** When the save was last backed up (or found unchanged since), and what went wrong after that, if anything did. */
	fun lastBackup( context: Context ): Pair<Date?, String?> = prefs( context ).let { prefs ->
		prefs.getLong( KEY_LAST, 0 ).takeIf { it > 0 }?.let { Date( it ) } to prefs.getString( KEY_ERROR, null )
	}

	/** The save, whole, into the file the player picked. */
	fun export( context: Context, to: Uri ) {
		val file = File( context.cacheDir, "save/export.zip" )
		try {
			store( context ).export( file, info( context ) )
			// "wt": a longer file of that name must not keep its old end
			val out = context.contentResolver.openOutputStream( to, "wt" ) ?: throw IOException( "the chosen file can't be written" )
			out.use { file.inputStream().use { from -> from.copyTo( it ) } }
		} finally {
			file.delete()
		}
	}

	/** The file the player picked, checked and ready for [replace]. */
	fun inspect( context: Context, from: Uri ): SaveStore.Candidate {
		val file = File( context.cacheDir, "save/picked" ).apply { parentFile?.mkdirs() }
		try {
			val input = context.contentResolver.openInputStream( from ) ?: throw SaveException( "The chosen file can't be read." )
			input.use { FileOutputStream( file ).use { out -> it.copyTo( out ) } }
			return store( context ).inspect( file )
		} finally {
			file.delete()
		}
	}

	/**
	 * [candidate] in place of the save, with the picks and the account name that came with it. The servers must be
	 * stopped. The save it replaces is backed up first, or kept as it is when it can't be opened ([keep]).
	 */
	fun replace( context: Context, candidate: SaveStore.Candidate ) {
		val store = store( context )
		when( store.check() ) {
			SaveStore.Health.Ok -> snapshot( context, Backups.Reason.IMPORT )
			SaveStore.Health.Missing -> Unit
			else -> keep( context )
		}
		store.replace( candidate )
		candidate.info?.let { ServerConf.restore( context, it.picks ) }
		Account.adopt( context, ( candidate.info?.picks?.get( "account" )?.get( "group" ) as? Int )?.let { Account.Group.picked( it ) } )
		// the pictures are by character number, which someone else has in this save
		Paths( context ).snapshots.deleteRecursively()
		GameSession.forget( context )
		Installer.upgradeSave( context )
	}

	/** A save this app can't open, damaged or newer, into the backup folder: a tool or a newer app may still read it. */
	private fun keep( context: Context ) = store( context ).copyRaw(
		File( backups( context ), "unopened-${SimpleDateFormat( "yyyyMMdd-HHmmss", Locale.ROOT ).format( Date() )}" ) )

	/** Gives up on a save that can't be opened ([keep]s it): the next start makes a new one. The servers must be stopped. */
	fun abandon( context: Context ) {
		keep( context )
		store( context ).putAway()
		Account.forget( context )
		Paths( context ).snapshots.deleteRecursively()
		GameSession.forget( context )
	}

	/** The backups that can be restored here, newest first, with what they hold; unreadable ones are left out. */
	fun restorable( context: Context ): List<Pair<File, BackupInfo>> = Backups.list( backups( context ) )
		.mapNotNull { file -> runCatching { file to BackupFile.info( file ) }.getOrNull() }
		.filter { ( _, info ) -> info.schema <= SaveSchema.VERSION && info.era == "renewal" }

	private fun prefs( context: Context ) = context.getSharedPreferences( "saves", Context.MODE_PRIVATE )
}
