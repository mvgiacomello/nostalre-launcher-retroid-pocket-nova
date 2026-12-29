package io.github.siklyde.nostalre

import android.content.Context
import java.io.File
import java.util.Locale

/** What takes room on the device, for the settings. */
object Storage {
	class Use( val game: Long, val gameFree: Long, val app: Long, val backups: Long, val appFree: Long )

	/** Off the main thread: it looks at every file. */
	fun use( context: Context ): Use {
		val game = GameDir.picked( context )
		return Use(
			game?.let { size( it ) } ?: 0, game?.usableSpace ?: 0,
			size( context.filesDir ), World.entries.sumOf { size( Saves.backups( context, it ) ) }, context.filesDir.usableSpace,
		)
	}

	/** Every file under [dir]; links count as nothing, not as what they point to (the game's own mirror of the loose files). */
	fun size( dir: File ): Long = dir.walkTopDown().onEnter { !java.nio.file.Files.isSymbolicLink( it.toPath() ) }
		.filter { it.isFile && !java.nio.file.Files.isSymbolicLink( it.toPath() ) }.sumOf { it.length() }

	fun show( bytes: Long ): String = when {
		bytes >= 1L shl 30 -> String.format( Locale.ROOT, "%.1f GB", bytes / ( 1L shl 30 ).toDouble() )
		else -> "${( bytes + ( 1 shl 19 ) ) shr 20} MB"
	}
}
