package io.github.siklyde.nostalre

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

/**
 * The supervisor over rAthena's own login, char and map servers, built for this machine (scripts/build-server.sh host)
 * and on ports of their own: what they log and how they stop is what [ServerService.specs] relies on. For each [world]'s
 * (scripts/build-server.sh host classic); skipped without them.
 */
@RunWith( Parameterized::class )
class RealServersTest( private val world: World ) {
	companion object {
		@JvmStatic @Parameterized.Parameters( name = "{0}" ) fun worlds() = World.entries
	}

	@get:Rule val folder = TemporaryFolder()

	private val binaries = File( "../../out/host/${world.named( "bin" )}" )
	private val database = File( "../../out/build/apk/assets/ragnarok.db" )
	private val offset = 20_000
	private val statuses = CopyOnWriteArrayList<ServerStatus>()
	private val processes = CopyOnWriteArrayList<Pair<String, Process>>()
	private var supervisor: Supervisor? = null

	private val specs = ServerService.specs( emptyList() ).filter { it.name != "grf-server" }
		.map { ServerSpec( it.name, it.name, it.args, it.port + offset, it.needed, it.client, it.linked, it.unlinked, it.stopMs ) }
	private fun log( name: String ) = File( folder.root, "$name.log" )

	private inner class Host : Supervisor.Host {
		override fun prepare() { }
		override fun launch( spec: ServerSpec ): Supervisor.Child {
			Logs.keepPrevious( log( spec.name ) )
			return ServerProcess.start( File( folder.root, spec.program ), spec.args, File( folder.root, "server" ), File( folder.root, "save" ), log( spec.name ) ) {
				processes += spec.name to it
			}
		}
		override fun portOpen( port: Int ) = ServerService.portOpen( port )
		override fun died( spec: ServerSpec, exitCode: Int, uptimeMs: Long ) { }
		override fun status( status: ServerStatus ) { statuses += status }
		override fun stopped() { }
		override fun now() = System.nanoTime() / 1_000_000
	}

	@Before fun aServerFolderAsTheAppUnpacksIt() {
		assumeTrue( "no host servers or database built", database.isFile && specs.all { File( binaries, it.program ).canExecute() } )
		assumeTrue( "ports in use", specs.none { ServerService.portOpen( it.port ) } )
		// copies: a build may replace them meanwhile
		for( spec in specs )
			File( binaries, spec.program ).copyTo( File( folder.root, spec.program ) ).setExecutable( true )
		database.copyTo( File( folder.newFolder( "save" ), "ragnarok.db" ) )
		val server = File( folder.root, "server" )
		for( part in listOf( "conf", "db", "npc" ) )
			File( "../../server/$part" ).copyRecursively( File( server, part ) )
		for( import in listOf( "conf/import", "conf/msg_conf/import", "db/import" ) ) {
			File( server, import ).deleteRecursively()
			File( server, "$import-tmpl" ).copyRecursively( File( server, import ) )
		}
		ServerConf.writeReliability( server )
		val ( login, char, map ) = specs.map { it.port }
		File( server, "conf/import/login_conf.txt" ).appendText( "login_port: $login\n" )
		File( server, "conf/import/char_conf.txt" ).writeText( "login_port: $login\nchar_port: $char\n${ServerConf.TIMESTAMPS}\n" )
		File( server, "conf/import/map_conf.txt" ).appendText( "char_port: $char\nmap_port: $map\n" )
	}

	@After fun leaveNothingRunning() {
		supervisor?.stop()
		supervisor?.join( 60_000 )
		processes.forEach { it.second.destroyForcibly() }
	}

	private fun running() {
		val deadline = System.nanoTime() + 120_000_000_000
		while( statuses.lastOrNull() !== ServerStatus.Running ) {
			assertTrue( "not running; ${specs.joinToString { "${it.name}: ${log( it.name ).takeIf { it.isFile }?.readText()?.takeLast( 500 )}" }}", System.nanoTime() < deadline )
			Thread.sleep( 50 )
		}
	}

	/** The map server's log once it has read its files and every script: well after [running] */
	private fun mapLoaded(): String {
		val deadline = System.nanoTime() + 180_000_000_000
		while( true ) {
			val log = log( "map-server" ).readText()
			if( "Server is 'ready'" in log )
				return log
			assertTrue( "the map server is not up; ${log.takeLast( 1000 )}", System.nanoTime() < deadline && processes.last { it.first == "map-server" }.second.isAlive )
			Thread.sleep( 100 )
		}
	}

	@Test fun aKilledCharServerGetsItsMapServerBackAndAllStopInOrder() {
		supervisor = Supervisor( specs, ServerService.STOP_ORDER, Host(), RestartPolicy( listOf( 500 ) ) ).also { it.start() }
		running()
		val settings = log( "map-server" ).readText()
		assertFalse( "a setting the server does not know", "Unknown setting" in settings )

		statuses.clear()
		processes.last { it.first == "char-server" }.second.destroyForcibly()
		running()
		assertEquals( "the map server stayed", 1, processes.count { it.first == "map-server" } )
		assertEquals( 2, processes.count { it.first == "char-server" } )

		supervisor!!.stop()
		assertTrue( supervisor!!.join( 60_000 ) )
		assertTrue( processes.none { it.second.isAlive } )
		val char = log( "char-server" ).readText()
		val gone = char.lastIndexOf( "has disconnected" )
		assertTrue( "the char server read the map server's end before its own; $char", gone >= 0 && gone < char.lastIndexOf( "Shutting down" ) )
		assertTrue( "the map server ended by itself", "Finished." in log( "map-server" ).readText() )
		assertTrue( "times in the log", Regex( """\[\d\d/\w{3} \d\d:\d\d:\d\d]""" ).containsMatchIn( char ) )
	}

	/** [query] on the servers' database, its rows' columns with | between them. */
	private fun sql( query: String ): String {
		val python = ProcessBuilder( "python3", "-I", "-c", "import sqlite3, sys\ndb = sqlite3.connect(sys.argv[1], timeout=10)\n" +
			"print('\\n'.join('|'.join(map(str, row)) for row in db.execute(sys.argv[2])))\ndb.commit()", File( folder.root, "save/ragnarok.db" ).path, query )
			.redirectErrorStream( true ).start()
		val out = python.inputStream.bufferedReader().readText().trim()
		assertEquals( out, 0, python.waitFor() )
		return out
	}

	/**
	 * What the stop order is for: a character in game as the app is swiped away. Where it walked to is only in the map
	 * server's memory until then (the client's own network code plays: cargo build -p nostalre-network --example session_probe).
	 */
	@Test fun whoIsInGameAsTheServersStopIsSaved() {
		val probe = File( "../../client/target/debug/examples/session_probe" )
		assumeTrue( "no session_probe built", probe.canExecute() )
		sql( "INSERT INTO login (userid, user_pass, sex, email, group_id) VALUES ('tester', 'tester', 'M', 'a@a.com', 0)" )
		supervisor = Supervisor( specs, ServerService.STOP_ORDER, Host(), RestartPolicy( listOf( 500 ) ) ).also { it.start() }
		running()
		mapLoaded()
		val log = log( "probe" )
		val player = ProcessBuilder( probe.path, "--login", "127.0.0.1:${specs.first().port}", "--user", "tester", "--pass", "tester", "--create", "Tester", "--seconds", "120" )
			.redirectErrorStream( true ).redirectOutput( log ).start().also { processes += "probe" to it }
		val deadline = System.nanoTime() + 60_000_000_000
		while( "walk: moved" !in log.readText() ) {
			assertTrue( log.readText(), player.isAlive && System.nanoTime() < deadline )
			Thread.sleep( 50 )
		}
		Thread.sleep( 1500 ) // the server's answer comes at the first of its steps
		val before = sql( "SELECT last_x, last_y, online FROM `char`" )
		assertTrue( "in game: $before", before.endsWith( "|1" ) )
		supervisor!!.stop()
		assertTrue( supervisor!!.join( 60_000 ) )
		val after = sql( "SELECT last_x, last_y, online FROM `char`" )
		assertTrue( "out of it: $after", after.endsWith( "|0" ) )
		assertTrue( "where it walked to: $before, then $after", before.dropLast( 2 ) != after.dropLast( 2 ) )
	}

	/**
	 * The player's own files ([ServerOverrides]) in the real map server: a script and an item it takes, one with a
	 * mistake it names, and the app's settings over the player's.
	 */
	@Test fun theServersTakeThePlayersOwnFiles() {
		val server = File( folder.root, "server" )
		val own = folder.newFolder( "server_override" )
		fun own( path: String, text: String ) = File( own, path ).apply { parentFile!!.mkdirs() }.writeText( text )
		own( "npc/mine/good.txt", "prontera,150,150,4\tscript\tMy Helper\t100,{\n\tend;\n\tOnInit:\n\tdebugmes \"my helper is here: \" + getitemname(602) + \", \" + getbattleflag(\"base_exp_rate\") + \", \" + getbattleflag(\"max_heal_lv\");\n\tend;\n}\n" )
		own( "npc/mine/bad.txt", "prontera,151,151,4\tscript\tMy Mistake\t100,{\n\tmes \"hello\"\n\tclose;\n}\n" )
		own( "npc/mine/worse.txt", "prontera,152,152,4\tscript\tNo End\t100,{\n\tmes \"hello\";\n" )
		own( "db/import/item_db.yml", "Header:\n  Type: ITEM_DB\n  Version: 3\nBody:\n  - Id: 602\n    Name: My Wing\n" )
		own( "db/import/mob_db.yml", "Header:\n  Type: MOB_DB\n  Version: 5\nBody:\n  - Id: 1002\n    Drops:\n      - Item: No_Such_Item\n        Rate: 1\n" )
		own( "conf/import/battle_conf.txt", "base_exp_rate: 7700\nmax_heal_lv: 13\n" )
		val overrides = ServerOverrides( server )
		overrides.apply( own )
		val values = ServerSettings.defaults.with( ServerSettings.BASE_EXP, 5 )
		File( server, "conf/import/battle_conf.txt" ).writeText( ServerConf.battleFile( values, world ) )
		File( server, "npc/nostalre_off.conf" ).writeText( ServerConf.npcFile( values, world = world ) )
		File( server, "db/import/item_db.yml" ).writeText( ServerConf.wingsItemFile( true ) )
		overrides.mergeAppFiles( own )
		supervisor = Supervisor( specs, ServerService.STOP_ORDER, Host(), RestartPolicy( listOf( 500 ) ) ).also { it.start() }
		running()
		val log = mapLoaded()
		val said = log.lines().firstOrNull { "my helper is here" in it }.orEmpty()
		assertTrue( "the player's item, the app's rate, the player's other setting: $said", "my helper is here: My Wing, 500, 13" in said )
		val errors = ServerOverrides.errors( log, overrides.applied().files )
		assertEquals( "$errors", setOf( "npc/mine/bad.txt", "npc/mine/worse.txt", "db/import/mob_db.yml" ), errors.map { it.substringBefore( ", line" ) }.toSet() )
	}

	/** What the app writes for a world with everything changed is all something the server knows, and every script loads. */
	@Test fun theServersTakeEverySettingAndExtra() {
		val changed = ServerSettings.all.fold( PlayStyle.WEEKEND.apply( ServerSettings.defaults ) ) { values, setting ->
			when( setting ) {
				is ServerSettings.Toggle -> values.with( setting, !setting.default )
				is ServerSettings.Step -> if( values[setting] == setting.default ) values.with( setting, setting.steps.first { it != setting.default } ) else values
			}
		}.with( ServerSettings.WARPER, true ) // Explorer Warper is on: it must win
		val server = File( folder.root, "server" )
		File( server, "conf/import/battle_conf.txt" ).writeText( ServerConf.battleFile( changed, world ) )
		File( server, "npc/nostalre_off.conf" ).writeText( ServerConf.npcFile( changed, world = world ) +
			Season.entries.filter { it.file != null && it.inWorld( world ) }.joinToString( "" ) { "npc: npc/events/${it.file}.txt\n" } )
		File( server, "db/import/item_db.yml" ).writeText( ServerConf.wingsItemFile( true ) )
		File( server, "conf/import/char_conf.txt" ).appendText( ServerConf.wingsCharFile( true, null, null, world ) )
		supervisor = Supervisor( specs, ServerService.STOP_ORDER, Host(), RestartPolicy( listOf( 500 ) ) ).also { it.start() }
		running()
		val log = mapLoaded()
		// the Booster's shops are read whether or not its NPC is loaded, and Classic has none of their items: no setting's doing
		val bundled = if( world == World.CLASSIC ) listOf( "barter_parseBodyNode: Unknown item", "npc/custom/booster_barters.yml" ) else emptyList()
		val wrong = log.lines().filter { line -> bundled.none { it in line } }.filter { line -> listOf( "[Error]", "Unknown setting", "is invalid", "script error", "not found", "duplicate" ).any { it.lowercase() in line.lowercase() } }
		assertEquals( "what the map server says about them", emptyList<String>(), wrong )
	}
}
