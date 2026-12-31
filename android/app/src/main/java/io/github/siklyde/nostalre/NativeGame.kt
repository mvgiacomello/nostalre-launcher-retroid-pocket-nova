package io.github.siklyde.nostalre

import android.app.Activity
import android.system.Os
import java.io.File

/**
 * The game: nostalRE (client/, Rust/wgpu), built into the APK by scripts/build-apk.sh. It runs in a NativeActivity
 * whose working directory is filesDir:
 * config.json there tells it the game files, the local servers and the hub's account and character.
 */
object NativeGame {
	private const val LIB = "libnostalre_client.so"

	fun available( activity: Activity ) = File( activity.applicationInfo.nativeLibraryDir, LIB ).isFile

	fun start( activity: Activity ) = GameSession.show( activity )

	/**
	 * What [start] needs: the game's config ([GameConfig]) and loose files, and the last run's traces put aside.
	 * Off the main thread: it walks the game folder's loose files. [pad]: [GameConfig.Launch.pad].
	 */
	fun prepare( activity: Activity, gameDir: File, charId: Int, pad: Boolean ) {
		val world = World.current( activity )
		val data = looseFiles( activity, gameDir, world )
		// only what the menu shows: the servers go by the account itself
		val gameMaster = runCatching { Account.group( activity, world ) }.getOrNull() == Account.Group.GM
		GameConfig.save( activity ) { look, touchControls ->
			GameConfig.Launch( gameDir, data, EnglishText.tableDirs( EnglishText.Dirs( activity ) ), Account.name( activity ), charId, GameConfig.frameRate( activity ), look, world, pad, touchControls, gameMaster )
		}
		GameSession.played( activity, charId )
		// a crash of the last run goes on record with its log
		runCatching { AppExits.collectGame( activity ) }
		// the client writes client.log anew each run: keep the one before, maybe a crash's
		Logs.keepPrevious( File( activity.filesDir, "client.log" ) )
	}

	/**
	 * The loose data/ files as the client wants them: the game folder's own, then the installed English text
	 * ([LooseFiles]). The client gets a mirror of symlinks under decoded names, rebuilt each launch so removed files
	 * go too.
	 */
	private fun looseFiles( activity: Activity, gameDir: File, world: World ): File? {
		val files = LooseFiles.layers( ( listOf( gameDir ) + EnglishText.folders( activity, world ) ).map { File( it, "data" ) } )
		if( files.isEmpty() )
			return null
		val mirror = File( activity.filesDir, "nostalre-data" )
		mirror.deleteRecursively()
		for( ( decoded, source ) in files ) {
			val link = File( mirror, decoded )
			link.parentFile?.mkdirs()
			Os.symlink( source.path, link.path )
		}
		return mirror
	}
}
