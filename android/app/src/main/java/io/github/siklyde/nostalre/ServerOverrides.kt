package io.github.siklyde.nostalre

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * The player's own files for the servers: scripts, items, monsters and settings in [FOLDER] of the game folder, laid out
 * as in rAthena ([ROOTS]). Copied over the app's [server] files before every start, after the last run's were taken back
 * out: a file removed from the folder is gone from the servers too.
 *
 * What the app itself writes ([ServerConf]) wins over them: it goes after theirs ([mergeAppFiles]).
 */
class ServerOverrides( private val server: File ) {
	/** What a run took from the folder: paths as in it, and what could not be used and why. */
	class Applied( val files: List<String>, val problems: List<String> ) {
		val isEmpty get() = files.isEmpty() && problems.isEmpty()
	}

	companion object {
		const val FOLDER = "server_override"
		val ROOTS = listOf( "npc", "db/import", "conf/import" )

		/** Written by the app at every start: a player's file of that name is read before it, not copied over it */
		private val APP_TEXTS = listOf( "battle_conf", "char_conf", "map_conf", "login_conf", "packet_conf" ).map { "conf/import/$it.txt" }
		private val APP_YAMLS = listOf( "conf/import/groups.yml", "db/import/item_db.yml" )
		private const val SCRIPT_SWITCHES = "npc/nostalre_off.conf"
		private const val SCRIPT_LIST = "npc/scripts_custom.conf"

		/** The names go into rAthena's own lists, which have no quoting; nothing hidden, no `..` */
		private val NAME = Regex( "[A-Za-z0-9_()+-][A-Za-z0-9_()+ .-]*" )
		private const val MAX_FILES = 2000
		private const val MAX_BYTES = 128L * 1024 * 1024

		private const val PREFS = "server_override"
		private const val KEY_ENABLED = "enabled"

		fun enabled( context: Context ) = context.getSharedPreferences( PREFS, Context.MODE_PRIVATE ).getBoolean( KEY_ENABLED, true )

		/** Off, the servers start with the app's own files alone: the way out of a script that stops them. */
		fun setEnabled( context: Context, on: Boolean ) =
			context.getSharedPreferences( PREFS, Context.MODE_PRIVATE ).edit().putBoolean( KEY_ENABLED, on ).apply()

		fun of( context: Context ) = ServerOverrides( Paths( context ).server )

		/** The end of the map server's start, its scripts read ([errors] has them all by then) */
		fun loaded( log: String ) = "Server is 'ready'" in log

		private val ANSI = Regex( "\u001b\\[[0-9;]*m" )
		private val STAMP = Regex( """^(\[[^\]]*\d\d:\d\d:\d\d])?\s*""" )
		private val LINE = Regex( """line,?\s*'?(\d+)""" )

		/**
		 * What the map server's [log] says is wrong in [files], the player's: "npc/custom/my.txt, line 12: what". One for
		 * each place, in the log's order.
		 */
		fun errors( log: String, files: List<String> ): List<String> {
			val lines = log.replace( ANSI, "" ).lines().map { it.replace( STAMP, "" ).trim() }
			// the app's own file reads a player's item_db.yml under this name
			val names = files.associateBy { if( it in APP_YAMLS ) userYaml( it ) else it }
			val found = LinkedHashMap<String, String>()
			for( ( i, line ) in lines.withIndex() ) {
				val name = names.keys.filter { it in line }.maxByOrNull { it.length } ?: continue
				val error = "error" in line.lowercase() || line.startsWith( "[Warning]" )
				if( !error )
					continue
				// both name the place and put the reason on another line: scripts on the next, YAML files on the one before
				val why = when {
					line.startsWith( "script error" ) -> lines.getOrNull( i + 1 )
					"Occurred in file" in line -> lines.getOrNull( i - 1 )
					else -> line
				}.orEmpty().substringAfter( "]: " ).trim()
				val at = names.getValue( name ) + ( LINE.find( line.substringAfter( name ) )?.let { ", line ${it.groupValues[1]}" } ?: "" )
				found.putIfAbsent( at, why.removePrefix( "* " ).take( 160 ) )
			}
			return found.map { ( at, why ) -> "$at: $why" }
		}

		private fun userYaml( app: String ) = app.replace( ".yml", "_user.yml" )
	}

	// inside the server's folder: an app update unpacks that anew and so takes the record with the files it is about
	private val state = File( server, ".overridden" )
	private val originals = File( state, "files" )
	private val list = File( state, "list" )
	private val problems = File( state, "problems" )

	/** Of the last [apply]. */
	fun applied() = Applied( lines( list ), lines( problems ) )

	private fun lines( file: File ) = runCatching { file.readLines().filter { it.isNotEmpty() } }.getOrDefault( emptyList() )

	/** Takes the last run's files out again and puts the app's back. Cut short, the next one does it all again. */
	fun restore() {
		if( list.isFile ) {
			// the app writes its own again right after this
			for( path in lines( list ).filterNot { isApps( it ) } + APP_YAMLS.flatMap { listOf( userYaml( it ), appYaml( it ) ) } ) {
				val original = File( originals, path )
				val target = File( server, path )
				if( original.isFile ) original.copyTo( target, overwrite = true ) else target.delete()
			}
			if( !list.delete() )
				throw IOException( "couldn't take back your server files" )
		}
		state.deleteRecursively()
	}

	/** Copies what [folder] has over the servers' files. All or, when that fails, nothing. Not without a [restore] before it. */
	fun apply( folder: File ): Applied {
		val problems = mutableListOf<String>()
		val files = find( folder, problems )
		try {
			// what they replace is safe, then recorded, and only then touched
			for( ( path, _ ) in files )
				File( server, path ).takeIf { it.isFile && !isApps( path ) }?.copyTo( File( originals, path ), overwrite = true )
			if( files.isNotEmpty() )
				record( list, files.keys )
			for( ( path, source ) in files )
				if( !isApps( path ) )
					source.copyTo( File( server, path ), overwrite = true )
		} catch( e: IOException ) {
			restore()
			record( this.problems, listOf( "Your server files were not used: ${e.message}" ) )
			return applied()
		}
		if( problems.isNotEmpty() )
			record( this.problems, problems )
		return applied()
	}

	/**
	 * After the app wrote its own files: a player's file of the same name goes in front of them, as the later of two
	 * wins, and new scripts are loaded.
	 */
	fun mergeAppFiles( folder: File ) {
		val files = lines( list ).ifEmpty { return }
		for( path in files.filter { it in APP_TEXTS } )
			// the player's bytes as they are: rAthena's texts are in the game's encoding, not UTF-8
			File( server, path ).let { it.writeBytes( File( folder, path ).readBytes() + '\n'.code.toByte() + it.readBytes() ) }
		for( path in files.filter { it in APP_YAMLS } )
			mergeYaml( path, File( folder, path ) )
		if( SCRIPT_LIST in files )
			// without it no script the player turned on or off would follow
			File( server, SCRIPT_LIST ).let { if( SCRIPT_SWITCHES !in it.readText() ) it.appendText( "\nimport: $SCRIPT_SWITCHES\n" ) }
		val scripts = files.filter { it.startsWith( "npc/" ) && it.endsWith( ".txt" ) && !File( originals, it ).isFile }
		if( scripts.isNotEmpty() )
			File( server, SCRIPT_SWITCHES ).appendText( "// from $FOLDER in the game folder\n" + scripts.joinToString( "" ) { "npc: $it\n" } )
	}

	/** Two YAML files can't be one after the other in one: the app's becomes a list of both. */
	private fun mergeYaml( path: String, user: File ) {
		val file = File( server, path )
		val app = file.readText()
		val header = app.substringAfter( "Header:" ).lines().drop( 1 ).takeWhile { it.startsWith( " " ) }
		user.copyTo( File( server, userYaml( path ) ), overwrite = true )
		File( server, appYaml( path ) ).writeText( app )
		file.writeText( "# Written by the nostalRE app at every server start: the player's file, then the app's\nHeader:\n" +
			header.joinToString( "\n" ) + "\nFooter:\n  Imports:\n  - Path: ${userYaml( path )}\n  - Path: ${appYaml( path )}\n" )
	}

	private fun appYaml( path: String ) = path.replace( ".yml", "_app.yml" )

	private fun isApps( path: String ) = path in APP_TEXTS || path in APP_YAMLS

	/** The files of [folder] to use, by their path in it; for the rest, why not in [problems]. */
	private fun find( folder: File, problems: MutableList<String> ): Map<String, File> {
		if( !folder.isDirectory )
			return emptyMap()
		val inside = folder.canonicalPath + File.separator
		val found = sortedMapOf<String, File>()
		var bytes = 0L
		for( file in folder.walkTopDown().onEnter { it == folder || !it.name.startsWith( "." ) }.filter { it.isFile } ) {
			val path = file.relativeTo( folder ).invariantSeparatorsPath
			val name = file.name
			when {
				// what file managers and computers leave behind
				name.startsWith( "." ) || name.equals( "desktop.ini", true ) || name.equals( "Thumbs.db", true ) -> continue
				ROOTS.none { path.startsWith( "$it/" ) } ->
					problems += "$path: only files in ${ROOTS.joinToString( ", " )} are used"
				path == SCRIPT_SWITCHES -> problems += "$path: this one is the app's own"
				!path.split( '/' ).all { NAME.matches( it ) } -> problems += "$path: use plain letters, digits, spaces and _ - . in the name"
				!file.canonicalPath.startsWith( inside ) -> problems += "$path: it is a link to somewhere else"
				!file.canRead() -> problems += "$path: it can't be read"
				else -> {
					bytes += file.length()
					found[path] = file
				}
			}
			if( found.size > MAX_FILES || bytes > MAX_BYTES ) {
				problems.clear()
				problems += "Your server files were not used: more than $MAX_FILES files or ${MAX_BYTES / ( 1024 * 1024 )} MB"
				return emptyMap()
			}
		}
		return found
	}

	/** In one step: half a list would leave files behind. */
	private fun record( file: File, lines: Collection<String> ) {
		state.mkdirs()
		val part = File( file.path + ".part" )
		FileOutputStream( part ).use { out ->
			out.write( lines.joinToString( "" ) { "$it\n" }.toByteArray() )
			out.fd.sync()
		}
		if( !part.renameTo( file ) )
			throw IOException( "couldn't write ${file.path}" )
	}
}
