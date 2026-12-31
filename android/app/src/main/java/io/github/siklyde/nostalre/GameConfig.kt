package io.github.siklyde.nostalre

import android.content.Context
import android.view.Display
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlin.math.abs

/** How the game looks and how much battery that takes: a set of the client's own options, which it can change too. */
enum class Look( val label: String, val about: String, val frameRate: Int ) {
	ORIGINAL( "Original", "The world as the original game draws it, at 60 frames a second.", 60 ),
	ENHANCED( "Enhanced", "Lighting, bloom, grass and sun shadows at 60 frames a second, with crisper characters. Uses the most battery.", 60 ),
	BATTERY( "Battery", "The original look at 30 frames a second: cooler, and the longest play on one charge.", 30 );

	/** This look's options into the client's [config], the others (bloom, volume...) as the player has them. */
	fun apply( config: JSONObject ) {
		val hd = config.child( "custom" ).child( "hd" )
		hd.put( "enabled", this == ENHANCED )
		if( this == ENHANCED ) {
			// Medium: a shorter bloom chain and half the grass, what a handheld keeps up at 60 without getting hot
			hd.put( "preset", "medium" )
			hd.put( "grass", 0.5 )
			// on a small screen outdoors the full night is too dark to play in
			hd.put( "night_darkness", 0.4 )
		}
		config.child( "custom" ).child( "filtering" ).put( "sprite_upscale", this == ENHANCED )
	}

	companion object {
		/** The look [config] has, with the frame rate the app gives it: the client's own settings may have changed it. */
		fun of( config: JSONObject, frameRate: Int ): Look = when {
			config.optJSONObject( "custom" )?.optJSONObject( "hd" )?.optBoolean( "enabled" ) == true -> ENHANCED
			frameRate == BATTERY.frameRate -> BATTERY
			else -> ORIGINAL
		}
	}
}

private fun JSONObject.child( name: String ): JSONObject = optJSONObject( name ) ?: JSONObject().also { put( name, it ) }

/**
 * The client's config.json (its working directory is filesDir). It keeps what the client saved (window layout,
 * options) and sets what the app decides.
 */
object GameConfig {
	val FRAME_RATES = listOf( 30, 60, 120 )
	private const val DEFAULT_FRAME_RATE = 60
	private const val KEY_FRAME_RATE = "frame_rate"
	private const val KEY_LOOK = "look"
	private const val KEY_TOUCH_CONTROLS = "touch_controls"

	/** What the app decides for one run of the game. */
	class Launch(
		val gameDir: File,
		/** Loose data/ files over the archives, or null for none */
		val dataDir: File?,
		/** Folders with System/ tables to look in after the game folder's: the installed English text's */
		val tableDirs: List<File>,
		val username: String?,
		val charId: Int,
		val frameRate: Int,
		/** Picked since the last run, else null: what the player changed in the game stays */
		val look: Look?,
		val world: World = World.RENEWAL,
		/** Play was not pressed with a finger: the game starts with the controller's hints and no on-screen controls */
		val pad: Boolean = true,
		/** The on-screen stick and buttons: picked since the last run, else null, as with [look] */
		val touchControls: Boolean? = null,
		/** The account is a GM's: the game's menu has its Game Master page */
		val gameMaster: Boolean = false,
	)

	fun file( context: Context ) = File( context.filesDir, "config.json" )

	fun read( context: Context ): JSONObject = runCatching { JSONObject( file( context ).readText() ) }.getOrElse { JSONObject() }

	/**
	 * Whether the game's windows are in its Dwarven Forge look, which only its frameless HUD has and which it starts in.
	 * Null while the file cannot be read: the game may be writing it.
	 */
	fun forge( context: Context ): Boolean? {
		if( !file( context ).exists() )
			return true
		val config = runCatching { JSONObject( file( context ).readText() ) }.getOrNull() ?: return null
		return !config.optString( "ui_theme" ).equals( "plain", ignoreCase = true ) && config.optString( "hud_layout" ) != "Classic"
	}

	fun write( config: JSONObject, launch: Launch ) {
		config.put( "grf_paths", JSONArray( GameDir.archives( launch.gameDir ).map { it.path } ) )
		config.put( "bgm_path", File( launch.gameDir, "BGM" ).path )
		// kRO's tables beside its archive (System/, SystemEN/: map titles, pop-ups, titles, damage skins), which the
		// client folder WARPGATE downloads has; scripts/run-nostalre.sh gives a desktop run the same
		config.put( "install_dir", launch.gameDir.path )
		config.put( "table_dirs", JSONArray( launch.tableDirs.map { it.path } ) )
		config.put( "data_dir", launch.dataDir?.path ?: JSONObject.NULL )
		config.put( "login_servers", JSONArray().put( JSONObject().apply {
			put( "name", "nostalRE" )
			put( "host", "127.0.0.1" )
			put( "port", 6900 )
		} ) )
		config.put( "solo", JSONObject().apply {
			put( "username", launch.username )
			put( "password", Account.PASSWORD )
			put( "char_id", launch.charId )
		} )
		config.put( "era", launch.world.era )
		config.put( "start_with_pad", launch.pad )
		config.put( "game_master", launch.gameMaster )
		// the servers are this device's own, and come back by themselves (Supervisor): so does the game, unless turned off
		if( !config.has( "auto_reconnect" ) )
			config.put( "auto_reconnect", true )
		config.put( "frame_rate", launch.frameRate )
		launch.look?.apply( config )
		launch.touchControls?.let { config.put( KEY_TOUCH_CONTROLS, it ) }
		teleportPicksLevel( config )
	}

	/**
	 * Teleport picks its level, as Heal does, so Lv 1 can sit on the skill bar beside Lv 2. The client saves it off,
	 * so it is set at every launch. Whether Lv 1 asks first is the server's Quick Teleport Lv 1 (Settings, Character).
	 */
	private fun teleportPicksLevel( config: JSONObject ) {
		config.child( "custom" ).child( "skill" ).child( "al_teleport" ).put( "separate_lvl", true )
	}

	fun frameRate( context: Context ): Int = prefs( context ).getInt( KEY_FRAME_RATE, DEFAULT_FRAME_RATE ).takeIf { it in FRAME_RATES } ?: DEFAULT_FRAME_RATE

	fun setFrameRate( context: Context, rate: Int ) = prefs( context ).edit().putInt( KEY_FRAME_RATE, rate ).apply()

	/** The look of the next game: picked in the hub, or as the last one left its [config]. */
	fun look( context: Context, config: JSONObject = read( context ) ): Look {
		val next = JSONObject( config.toString() ).also { pickedLook( context )?.apply( it ) }
		return Look.of( next, frameRate( context ) )
	}

	/** For the next game: it reads its options as it starts, and writes them as it ends. */
	fun pickLook( context: Context, look: Look ) =
		prefs( context ).edit().putString( KEY_LOOK, look.name ).putInt( KEY_FRAME_RATE, look.frameRate ).apply()

	/** Whether the next game has its on-screen controls: picked in the hub, or as the last one left its [config]. */
	fun touchControls( context: Context, config: JSONObject = read( context ) ): Boolean =
		pickedTouchControls( context ) ?: config.optBoolean( KEY_TOUCH_CONTROLS, true )

	/** For the next game, as [pickLook]. */
	fun pickTouchControls( context: Context, on: Boolean ) = prefs( context ).edit().putBoolean( KEY_TOUCH_CONTROLS, on ).apply()

	/** Off the main thread: it writes the file. [launch] gets the look and the touch controls to apply, where picked. */
	fun save( context: Context, launch: ( look: Look?, touchControls: Boolean? ) -> Launch ) {
		val config = read( context )
		write( config, launch( pickedLook( context ), pickedTouchControls( context ) ) )
		// whole or not at all: from half a file the next game would start without the player's settings
		val whole = File( context.filesDir, "config.json.app" ).apply { writeText( config.toString( 2 ) ) }
		Files.move( whole.toPath(), file( context ).toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE )
		prefs( context ).edit().remove( KEY_LOOK ).remove( KEY_TOUCH_CONTROLS ).apply()
	}

	private fun pickedLook( context: Context ): Look? = prefs( context ).getString( KEY_LOOK, null )?.let { name -> Look.entries.firstOrNull { it.name == name } }

	private fun pickedTouchControls( context: Context ): Boolean? =
		prefs( context ).run { if( contains( KEY_TOUCH_CONTROLS ) ) getBoolean( KEY_TOUCH_CONTROLS, true ) else null }

	private fun prefs( context: Context ) = context.getSharedPreferences( "look", Context.MODE_PRIVATE )
}

/** The panel's refresh rate for the game's frame rate: 120 for nothing costs battery, and 60 frames on it judder less at 60. */
object DisplayRate {
	class Mode( val id: Int, val width: Int, val height: Int, val rate: Float )

	/** The mode to ask for: [frameRate] at 120, else 60 Hz, at the size of the [current] one. Null leaves the choice to Android. */
	fun pick( modes: List<Mode>, current: Mode, frameRate: Int ): Int? {
		val wanted = if( frameRate > 60 ) 120f else 60f
		return modes.filter { it.width == current.width && it.height == current.height && abs( it.rate - wanted ) < 1f }
			.minByOrNull { abs( it.rate - wanted ) }?.id
	}

	fun pick( display: Display, frameRate: Int ): Int? {
		fun mode( mode: Display.Mode ) = Mode( mode.modeId, mode.physicalWidth, mode.physicalHeight, mode.refreshRate )
		return pick( display.supportedModes.map { mode( it ) }, mode( display.mode ), frameRate )
	}
}
