package io.github.siklyde.nostalre

import android.content.Context
import java.io.File
import java.time.LocalDate

/**
 * Settings of the app's own rAthena servers (files/server/conf) as they read them: "key: value" lines of a conf
 * file, then its import file over it. What character creation offers comes from here, so it is what the char server
 * accepts.
 */
object ServerConf {
	/** conf/battle/client.conf, then conf/import/battle_conf.txt (battle_athena.conf reads them in that order). */
	fun battle( context: Context ): Map<String, String> = read( context, "battle/client.conf", "import/battle_conf.txt" )

	/** conf/char_athena.conf, then conf/import/char_conf.txt. */
	fun char( context: Context ): Map<String, String> = read( context, "char_athena.conf", "import/char_conf.txt" )

	private fun read( context: Context, vararg files: String ): Map<String, String> {
		val conf = File( Paths( context ).server, "conf" )
		val values = mutableMapOf<String, String>()
		for( name in files ) {
			val file = File( conf, name ).takeIf { it.isFile } ?: continue
			file.forEachLine { line ->
				val text = line.substringBefore( "//" )
				val colon = text.indexOf( ':' )
				if( colon > 0 )
					values[text.substring( 0, colon ).trim()] = text.substring( colon + 1 ).trim()
			}
		}
		return values
	}

	/** The hair a new character may have, as rAthena caps it (pc_max_hair_style: per sex and race). */
	class Hair( val male: IntRange, val female: IntRange, val doram: IntRange, val colors: IntRange ) {
		fun styles( sex: Int, doram: Boolean ) = when {
			doram -> this.doram
			sex == CharacterSprite.MALE -> male
			else -> female
		}
	}

	fun hair( context: Context ): Hair {
		val conf = battle( context )
		fun int( key: String, default: Int ) = conf[key]?.toIntOrNull() ?: default
		// style 0 draws as style 1 ("whatever suits the job"): not offered twice
		val first = maxOf( 1, int( "min_hair_style", 0 ) )
		val max = int( "max_hair_style", 23 )
		return Hair(
			first..int( "max_hair_style_male", max ),
			first..max,
			first..int( "max_hair_style_doram", 10 ),
			int( "min_hair_color", 0 )..int( "max_hair_color", 8 ),
		)
	}

	/**
	 * conf/import/battle_conf.txt for the picked [values] ([ServerSettings]). battle_athena.conf reads it last, so it
	 * wins over the confs in battle/.
	 */
	fun battleFile( values: ServerSettings.Values, world: World = World.RENEWAL ): String = buildString {
		appendLine( "// Written by the nostalRE app at every server start: the server settings picked in the app" )
		for( setting in ServerSettings.all.filter { it.inWorld( world ) } )
			for( ( key, value ) in setting.battleLines( values ) )
				appendLine( "$key: $value" )
	}

	/** The picks a save backup carries, by store and key as the app saves them, and back ([restore]). */
	fun picks( context: Context, world: World = World.current( context ) ): Map<String, Map<String, Any>> =
		ServerSettings.toMap( ServerSettings.load( context, world ) ) + ( "account" to mapOf( "group" to Account.group( context, world ).id ) )

	fun restore( context: Context, picks: Map<String, Map<String, Any>>, world: World = World.current( context ) ) =
		ServerSettings.restore( context, picks, world )

	/** The saved settings into the servers' import file; the app's updates unpack the servers' files afresh, so before every start. */
	fun writeBattle( context: Context ) {
		val file = File( Paths( context ).server, "conf/import/battle_conf.txt" )
		file.parentFile?.mkdirs()
		file.writeText( battleFile( ServerSettings.load( context ), World.current( context ) ) )
	}

	/** Added to new characters' items by [wingsCharFile]; the Classic world has no Infinite Fly Wing */
	private const val INFINITE_FLY_WING = 12887
	private const val BUTTERFLY_WING = 602

	/**
	 * conf/import/char_conf.txt: with [on], new characters start with the wings after char_athena.conf's own
	 * [startItems] and [startItemsDoram] (`<id>,<amount>,<position>:...`); off, nothing, so char_athena.conf's apply.
	 */
	fun wingsCharFile( on: Boolean, startItems: String?, startItemsDoram: String?, world: World = World.RENEWAL ): String = buildString {
		appendLine( "// Written by the nostalRE app at every server start: the starter wings picked in its settings" )
		if( !on )
			return@buildString
		val wings = listOf( INFINITE_FLY_WING, BUTTERFLY_WING ).filter { world == World.RENEWAL || it != INFINITE_FLY_WING }.map { "$it,1,0" }
		fun line( key: String, base: String? ) = appendLine( "$key: ${( listOfNotNull( base?.ifBlank { null } ) + wings ).joinToString( ":" )}" )
		line( startKey( "start_items", world ), startItems )
		line( "start_items_doram", startItemsDoram )
	}

	/** char_athena.conf has a second line of each for the pre-renewal servers */
	private fun startKey( key: String, world: World ) = if( world == World.CLASSIC ) "${key}_pre" else key

	/**
	 * db/import/item_db.yml: with [on], Butterfly Wings are not used up, and so can't be sold or dropped (an endless
	 * one to sell). rAthena merges an import entry's fields into the item.
	 */
	fun wingsItemFile( on: Boolean ): String = buildString {
		appendLine( "# Written by the nostalRE app at every server start: the starter wings picked in its settings" )
		appendLine( "Header:" )
		appendLine( "  Type: ITEM_DB" )
		appendLine( "  Version: 3" )
		if( !on )
			return@buildString
		appendLine( "Body:" )
		appendLine( "  - Id: $BUTTERFLY_WING" )
		appendLine( "    Flags:" )
		appendLine( "      NoConsume: true" )
		appendLine( "    Trade:" )
		appendLine( "      NoDrop: true" )
		appendLine( "      NoSell: true" )
	}

	/** Every server log line with its time, to put beside the others and the game's; at most 19 characters */
	const val TIMESTAMPS = "timestamp_format: [%d/%b %H:%M:%S]"

	/**
	 * conf/import/packet_conf.txt. A sleeping device stops the game's keepalive but not the clock the server measures
	 * silence by, so the usual minute would end the session of whoever sleeps longer; a day never does. A game that
	 * ends closes its connection, so none of them linger. And no connection limit for this device itself: the game, the
	 * hub and their retries are all 127.0.0.1, and five quick ones would lock the player out for ten minutes.
	 */
	fun packetFile(): String = buildString {
		appendLine( "// Written by the nostalRE app at every server start: one player, on this device" )
		appendLine( "stall_time: ${24 * 60 * 60}" )
		appendLine( "allow: 127.0.0.1" )
	}

	/** conf/import/map_conf.txt: characters saved every minute, not five: what a crash or an empty battery can cost. */
	fun mapFile(): String = buildString {
		appendLine( "// Written by the nostalRE app at every server start" )
		appendLine( "autosave_time: 60" )
		appendLine( TIMESTAMPS )
	}

	/** conf/import/login_conf.txt */
	fun loginFile(): String = "// Written by the nostalRE app at every server start\n$TIMESTAMPS\n"

	/** [packetFile], [mapFile], [loginFile] and [groupsFile], before every start (an app update unpacks the servers' files afresh). */
	fun writeReliability( server: File ) {
		val conf = File( server, "conf/import" ).apply { mkdirs() }
		File( conf, "packet_conf.txt" ).writeText( packetFile() )
		File( conf, "map_conf.txt" ).writeText( mapFile() )
		File( conf, "login_conf.txt" ).writeText( loginFile() )
		File( conf, "groups.yml" ).writeText( groupsFile() )
	}

	/** The saved starter wings into the servers' import files, before every start (an app update unpacks them afresh). */
	fun writeWings( context: Context ) {
		val world = World.current( context )
		val on = ServerSettings.load( context, world )[ServerSettings.STARTER_WINGS]
		val server = Paths( context ).server
		// char_athena.conf alone: the import file holds the last write
		val conf = read( context, "char_athena.conf" )
		File( server, "conf/import/char_conf.txt" ).apply { parentFile?.mkdirs() }
			.writeText( wingsCharFile( on, conf[startKey( "start_items", world )], conf["start_items_doram"], world ) + TIMESTAMPS + "\n" )
		File( server, "db/import/item_db.yml" ).apply { parentFile?.mkdirs() }.writeText( wingsItemFile( on ) )
	}

	/**
	 * npc/nostalre_off.conf for the custom NPCs in [values]: scripts_custom.conf imports it after loading its own, so
	 * it drops (delnpc) the ones turned off and loads (npc) the ones turned on that it leaves out. The seasonal event
	 * by date is [today]'s.
	 */
	fun npcFile( values: ServerSettings.Values, today: LocalDate = LocalDate.now(), world: World = World.RENEWAL ): String = buildString {
		appendLine( "// Written by the nostalRE app at every server start: the custom NPCs turned on or off in its settings" )
		// both warpers stand on the same spot in half the towns: only one of them
		val picked = if( values[ServerSettings.EXPLORER_WARPER] ) values.with( ServerSettings.WARPER, false ) else values
		for( setting in ServerSettings.all.filter { it.inWorld( world ) } )
			for( line in setting.npcLines( picked ) )
				appendLine( line )
		Season.entries[values[ServerSettings.SEASON]].running( today )?.takeIf { it.inWorld( world ) }?.let { appendLine( "npc: npc/events/${it.file}.txt" ) }
	}

	/** rAthena's "Super Player": every player command, no GM one ([Account.Group.ADVENTURER]) */
	private const val ADVENTURER = 1

	/**
	 * conf/import/groups.yml: Adventurers keep the daily attendance rewards, which rAthena gives to plain players only.
	 * An import entry changes just the fields it names.
	 */
	fun groupsFile(): String = buildString {
		appendLine( "# Written by the nostalRE app at every server start" )
		appendLine( "Header:" )
		appendLine( "  Type: PLAYER_GROUP_DB" )
		appendLine( "  Version: 1" )
		appendLine( "Body:" )
		appendLine( "  - Id: $ADVENTURER" )
		appendLine( "    Permissions:" )
		appendLine( "      attendance: true" )
	}

	/** The saved choice into the servers' npc folder, before every start (an app update unpacks it afresh). */
	fun writeNpcs( context: Context ) {
		File( Paths( context ).server, "npc/nostalre_off.conf" ).writeText( npcFile( ServerSettings.load( context ), world = World.current( context ) ) )
	}

	/** The map a new Human (or [doram]) character of this world starts on: the first of start_point (start_point_doram). */
	fun startMap( context: Context, doram: Boolean ): String? =
		char( context )[if( doram ) "start_point_doram" else startKey( "start_point", World.current( context ) )]?.substringBefore( ',' )?.trim()?.takeIf { it.isNotEmpty() }
}
