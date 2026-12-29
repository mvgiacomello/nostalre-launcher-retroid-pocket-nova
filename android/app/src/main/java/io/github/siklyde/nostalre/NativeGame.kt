package io.github.siklyde.nostalre

import android.app.Activity
import android.system.Os
import org.json.JSONArray
import org.json.JSONObject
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
	 * config.json for [start]: keeps what the client saved (window layout, options), sets what the app decides.
	 * Off the main thread: it walks the game folder's loose files.
	 */
	fun prepare( activity: Activity, gameDir: File, charId: Int ) {
		val file = File( activity.filesDir, "config.json" )
		val config = runCatching { JSONObject( file.readText() ) }.getOrElse { JSONObject() }
		config.put( "grf_paths", JSONArray( GameDir.archives( gameDir ).map { it.path } ) )
		config.put( "bgm_path", File( gameDir, "BGM" ).path )
		// kRO's tables beside its archive (System/, SystemEN/: map titles, pop-ups, titles, damage skins), which the
		// client folder WARPGATE downloads has; scripts/run-nostalre.sh gives a desktop run the same
		config.put( "install_dir", gameDir.path )
		config.put( "data_dir", looseFiles( activity, gameDir )?.path ?: JSONObject.NULL )
		config.put( "login_servers", JSONArray().put( JSONObject().apply {
			put( "name", "nostalRE" )
			put( "host", "127.0.0.1" )
			put( "port", 6900 )
		} ) )
		config.put( "solo", JSONObject().apply {
			put( "username", Account.name( activity ) )
			put( "password", Account.PASSWORD )
			put( "char_id", charId )
		} )
		teleportPicksLevel( config )
		file.writeText( config.toString( 2 ) )
		GameSession.played( activity, charId )
		// a crash of the last run goes on record with its log
		runCatching { AppExits.collectGame( activity ) }
		// the client writes client.log anew each run: keep the one before, maybe a crash's
		Logs.keepPrevious( File( activity.filesDir, "client.log" ) )
	}

	/**
	 * Teleport picks its level, as Heal does, so Lv 1 can sit on the skill bar beside Lv 2. The client saves it off,
	 * so it is set at every launch. Whether Lv 1 asks first is the server's Quick Teleport Lv 1 (Settings, Skills).
	 */
	private fun teleportPicksLevel( config: JSONObject ) {
		val custom = config.optJSONObject( "custom" ) ?: JSONObject().also { config.put( "custom", it ) }
		val skill = custom.optJSONObject( "skill" ) ?: JSONObject().also { custom.put( "skill", it ) }
		val teleport = skill.optJSONObject( "al_teleport" ) ?: JSONObject().also { skill.put( "al_teleport", it ) }
		teleport.put( "separate_lvl", true )
	}

	/**
	 * The loose data/ files as the client wants them: the game folder's own, then the installed English text
	 * ([LooseFiles]). The client gets a mirror of symlinks under decoded names, rebuilt each launch so removed files
	 * go too.
	 */
	private fun looseFiles( activity: Activity, gameDir: File ): File? {
		val files = LooseFiles.layers( listOf( File( gameDir, "data" ), EnglishText.Dirs( activity ).data ) )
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
