package io.github.siklyde.nostalre

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.PowerManager
import java.io.File
import java.io.RandomAccessFile
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * What died, when and in which circumstances, each with the end of its log: a folder each in [dir], the newest
 * [KEEP]. The logs themselves only go back one run ([Logs.keepPrevious]), which two restarts use up.
 */
class ExitRecords( private val dir: File ) {
	companion object {
		const val KEEP = 8
		/** The end of a log kept with its record */
		const val LOG_BYTES = 200_000
		private const val RECORD = "record.txt"
	}

	/** Keeps [facts] about [what]'s end at [at] and the end of [logs]; a full disk keeps what fits. */
	@Synchronized
	fun add( what: String, at: Date, facts: List<Pair<String, String>>, logs: List<File> ) {
		val stamp = SimpleDateFormat( "yyyyMMdd-HHmmss-SSS", Locale.ROOT ).format( at )
		val record = File( dir, "$stamp-$what" ).apply { mkdirs() }
		runCatching {
			val time = SimpleDateFormat( "yyyy-MM-dd HH:mm:ss Z", Locale.ROOT ).format( at )
			File( record, RECORD ).writeText( ( listOf( "What" to what, "When" to time ) + facts ).joinToString( "" ) { ( key, value ) -> "$key: $value\n" } )
			for( log in logs.filter { it.isFile } )
				File( record, log.name ).writeBytes( end( log ) )
		}
		all().drop( KEEP ).forEach { it.deleteRecursively() }
	}

	private fun end( log: File ): ByteArray = RandomAccessFile( log, "r" ).use { file ->
		file.seek( ( file.length() - LOG_BYTES ).coerceAtLeast( 0 ) )
		ByteArray( ( file.length() - file.filePointer ).toInt() ).also { file.readFully( it ) }
	}

	/** The records' folders, newest first. */
	private fun all(): List<File> = dir.listFiles { file -> file.isDirectory }.orEmpty().sortedByDescending { it.name }

	/** For the log export: every record's facts, then each one's logs, newest first. */
	fun sections(): List<Pair<String, String?>> = all().let { records ->
		listOf( "abnormal exits (${records.size})" to records.joinToString( "\n" ) { File( it, RECORD ).takeIf { file -> file.isFile }?.readText() ?: "${it.name}: no record" } ) +
			records.flatMap { record ->
				record.listFiles().orEmpty().filter { it.name != RECORD }.sortedBy { it.name }.map { "${it.name} at ${record.name}" to it.readText() }
			}
	}
}

/** [ExitRecords] of this app: its servers', and what Android knows of the game's own process. */
object AppExits {
	private const val KEY_SEEN = "game_exit_seen"

	fun records( context: Context ) = ExitRecords( File( Paths( context ).logs, "exits" ) )

	/** A server ended by itself. Its log is still in place: called before the restart replaces it. */
	fun server( context: Context, name: String, exitCode: Int, uptimeMs: Long ) {
		val settings = ServerSettings.load( context )
		records( context ).add( name, Date(), listOf(
			"Ended with" to ServerProcess.describe( exitCode ),
			"After" to "${uptimeMs / 1000} s",
			"In game" to ( runCatching { inGame( context ) }.getOrNull() ?: "nobody" ),
			"AI players" to if( settings[ServerSettings.AI] ) "on, at most ${settings[ServerSettings.MAX_AI]}" else "off",
		) + device( context ), listOf( File( Paths( context ).logs, "$name.log" ) ) )
	}

	/** The character in game and the map it was last saved on. */
	private fun inGame( context: Context ): String? = SaveDb.open( context ).use { db ->
		db.rawQuery( "SELECT name, last_map FROM `char` WHERE online = 1", null ).use { c -> if( c.moveToFirst() ) "${c.getString( 0 )} on ${c.getString( 1 )}" else null }
	}

	private fun device( context: Context ): List<Pair<String, String>> {
		val memory = ActivityManager.MemoryInfo().also { context.getSystemService( ActivityManager::class.java ).getMemoryInfo( it ) }
		return listOf(
			"Free memory" to "${memory.availMem / ( 1024 * 1024 )} MB" + if( memory.lowMemory ) " (low)" else "",
			"Free storage" to "${context.filesDir.usableSpace / ( 1024 * 1024 )} MB",
			"Screen" to if( context.getSystemService( PowerManager::class.java ).isInteractive ) "on" else "off",
		)
	}

	/**
	 * Records the game's crashes since the last look, with its log: before the next game writes that anew
	 * ([NativeGame.prepare]). Android tells an app why its own processes ended, the servers aside.
	 */
	@Synchronized
	fun collectGame( context: Context ) {
		val prefs = context.getSharedPreferences( "exits", Context.MODE_PRIVATE )
		val seen = prefs.getLong( KEY_SEEN, 0 )
		val exits = history( context ).filter { it.timestamp > seen && it.processName.endsWith( ":game" ) }
		val newest = exits.maxOfOrNull { it.timestamp } ?: return
		// the log is the last run's: an older crash is told without it
		for( exit in exits.filter { abnormal( it.reason, it.status ) } )
			records( context ).add( "game", Date( exit.timestamp ), listOf( "Ended with" to describe( exit ) ),
				if( exit.timestamp == newest ) listOf( File( context.filesDir, "client.log" ) ) else emptyList() )
		prefs.edit().putLong( KEY_SEEN, newest ).apply()
	}

	/** Not left by the player, nor swiped away, nor stopped for an update. */
	fun abnormal( reason: Int, status: Int ) = when( reason ) {
		ApplicationExitInfo.REASON_CRASH, ApplicationExitInfo.REASON_CRASH_NATIVE, ApplicationExitInfo.REASON_ANR,
		ApplicationExitInfo.REASON_LOW_MEMORY, ApplicationExitInfo.REASON_SIGNALED, ApplicationExitInfo.REASON_INITIALIZATION_FAILURE,
		ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE, ApplicationExitInfo.REASON_DEPENDENCY_DIED -> true
		ApplicationExitInfo.REASON_EXIT_SELF -> status != 0
		else -> false
	}

	/** Android's own record of how the app's processes ended, for the log export. */
	fun android( context: Context ): String = history( context ).joinToString( "\n" ) {
		"${SimpleDateFormat( "yyyy-MM-dd HH:mm:ss Z", Locale.ROOT ).format( Date( it.timestamp ) )} ${it.processName}: ${describe( it )}"
	}

	private fun history( context: Context ): List<ApplicationExitInfo> = runCatching {
		context.getSystemService( ActivityManager::class.java ).getHistoricalProcessExitReasons( context.packageName, 0, 20 )
	}.getOrDefault( emptyList() )

	private fun describe( exit: ApplicationExitInfo ): String {
		val reason = when( exit.reason ) {
			ApplicationExitInfo.REASON_EXIT_SELF -> "left"
			ApplicationExitInfo.REASON_SIGNALED -> "killed by a signal"
			ApplicationExitInfo.REASON_LOW_MEMORY -> "killed for memory"
			ApplicationExitInfo.REASON_CRASH -> "crash"
			ApplicationExitInfo.REASON_CRASH_NATIVE -> "native crash"
			ApplicationExitInfo.REASON_ANR -> "not responding"
			ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "failed to start"
			ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "used too much"
			ApplicationExitInfo.REASON_USER_REQUESTED -> "closed by the player"
			ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "something it needs died"
			else -> "reason ${exit.reason}"
		}
		return "$reason, status ${exit.status}, ${exit.rss / 1024} MB in memory" + ( exit.description?.let { " ($it)" } ?: "" )
	}
}
