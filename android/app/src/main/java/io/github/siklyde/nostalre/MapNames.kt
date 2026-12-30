package io.github.siklyde.nostalre

import android.content.Context
import java.io.File
import java.nio.charset.Charset
import kotlin.concurrent.thread

/**
 * Map display names ("pay_fild02.rsw#Payon Forest#"): the installed English text's, and for a map it lacks the game
 * files' own, cached once read.
 */
object MapNames {
	private const val TABLE = "data/mapnametable.txt"

	/** The tables as last read, and what they were read from: the English text comes and goes while the app runs */
	private class Read( val from: List<Long>, val names: Map<String, String> )
	@Volatile private var read: Read? = null

	private fun cache( context: Context ) = File( context.filesDir, "mapnametable.txt" )

	/** The tables there are, the one that wins last */
	private fun tables( context: Context ) =
		listOf( cache( context ) ) + listOfNotNull( File( EnglishText.Dirs( context ).root, TABLE ).takeIf { EnglishText.installed( context ) } )

	private fun names( context: Context ): Map<String, String> {
		val tables = tables( context ).filter { it.isFile }
		val from = tables.map { it.lastModified() }
		read?.takeIf { it.from == from }?.let { return it.names }
		return tables.map { parse( it.readBytes() ) }.fold( emptyMap<String, String>() ) { all, more -> all + more }.also { read = Read( from, it ) }
	}

	/** Display name of a map code, or the code until a table is there. */
	fun get( context: Context, map: String ): String = names( context )[map.lowercase()] ?: map

	/**
	 * Caches the game's table from grf-server (which may still be starting), then calls [done] on a background thread.
	 * Not while the English text is installed: grf-server answers with that one then.
	 */
	fun fetch( context: Context, done: () -> Unit ) {
		if( cache( context ).exists() || EnglishText.installed( context ) )
			return
		thread( name = "map-names" ) {
			val bytes = runCatching { GameFiles.get( TABLE ) }.getOrNull() ?: return@thread
			// unwritten (storage full) they are fetched again next time
			runCatching { cache( context ).writeBytes( bytes ) }.onSuccess { done() }
		}
	}

	private fun parse( bytes: ByteArray ): Map<String, String> =
		String( bytes, Charset.forName( "EUC-KR" ) ).lineSequence()
			.mapNotNull { line ->
				val parts = line.split( '#' )
				if( parts.size >= 2 && parts[0].endsWith( ".rsw" ) ) parts[0].removeSuffix( ".rsw" ).lowercase() to parts[1].trim() else null
			}
			.toMap()
}
