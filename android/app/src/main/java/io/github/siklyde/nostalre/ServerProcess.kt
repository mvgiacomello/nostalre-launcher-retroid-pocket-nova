package io.github.siklyde.nostalre

import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.TimeUnit

/** A server's process writing [log], as [Supervisor] handles it. */
class ServerProcess( private val process: Process, private val log: File ) : Supervisor.Child {

	companion object {
		/** Starts [program] in [server] (conf, db, npc) on the database in [save]. */
		fun start( program: File, args: List<String>, server: File, save: File, log: File, started: ( Process ) -> Unit = { } ) = ServerProcess(
			ProcessBuilder( listOf( program.path ) + args )
				.directory( server )
				.redirectErrorStream( true )
				.redirectOutput( log )
				.apply {
					// keep the working directory: the binaries live apart from conf/ (rAthena chdirs to argv[0]'s dir)
					environment()["RA_KEEP_CWD"] = "1"
					environment()["RA_SQLITE_DIR"] = save.path
				}
				.start().also( started ),
			log,
		)

		/** The signal that ended a process, from Java's exit code (128 and the signal), or null when it exited itself. */
		fun signal( exitCode: Int ): Int? = ( exitCode - 128 ).takeIf { it in 1..64 }

		/** "signal 11 (SIGSEGV)" or "exit code 1" */
		fun describe( exitCode: Int ): String = signal( exitCode )?.let { signal ->
			val name = mapOf( 4 to "SIGILL", 6 to "SIGABRT", 7 to "SIGBUS", 8 to "SIGFPE", 9 to "SIGKILL", 11 to "SIGSEGV", 15 to "SIGTERM" )[signal]
			"signal $signal" + if( name != null ) " ($name)" else ""
		} ?: "exit code $exitCode"
	}

	override val alive: Boolean get() = process.isAlive

	override fun waitFor( timeoutMs: Long ): Int? =
		if( process.waitFor( timeoutMs, TimeUnit.MILLISECONDS ) ) process.exitValue() else null

	// not waitFor with a time limit: Android 11 to 13 look every 100 ms then
	override fun awaitExit() {
		process.waitFor()
	}

	override fun terminate() = process.destroy()

	override fun kill() {
		process.destroyForcibly()
	}

	override fun logSize(): Long = log.length()

	override fun logged( text: String, from: Long ): Boolean = runCatching {
		RandomAccessFile( log, "r" ).use { file ->
			file.seek( from.coerceIn( 0, file.length() ) )
			val rest = ByteArray( ( file.length() - file.filePointer ).coerceAtMost( 8L * 1024 * 1024 ).toInt() )
			file.readFully( rest )
			// the logs may hold any bytes (player names): one byte, one char
			String( rest, Charsets.ISO_8859_1 ).contains( text )
		}
	}.getOrDefault( false )
}
