package io.github.siklyde.nostalre

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files

/** The player's own server files go in at a start and come out whole at the next; the map server's side is RealServersTest's. */
class ServerOverridesTest {
	@get:Rule val folder = TemporaryFolder()

	private val server get() = File( folder.root, "server" )
	private val own get() = File( folder.root, "game/server_override" )
	private val overrides get() = ServerOverrides( server )

	private fun file( dir: File, path: String, text: String ) = File( dir, path ).apply { parentFile!!.mkdirs(); writeText( text ) }

	@Before fun theAppsServerFiles() {
		file( server, "npc/custom/warper.txt", "the app's warper" )
		file( server, "npc/custom/healer.txt", "the app's healer" )
		file( server, "npc/scripts_custom.conf", "npc: npc/custom/warper.txt\nimport: npc/nostalre_off.conf\n" )
		file( server, "db/import/mob_db.yml", "bundled" )
		own.mkdirs()
	}

	/** What the app writes before every start */
	private fun appWrites() {
		file( server, "conf/import/battle_conf.txt", "base_exp_rate: 100\n" )
		file( server, "conf/import/groups.yml", ServerConf.groupsFile() )
		file( server, "db/import/item_db.yml", ServerConf.wingsItemFile( false ) )
		file( server, "npc/nostalre_off.conf", "delnpc: npc/custom/healer.txt\n" )
	}

	private fun run( folder: File? = own ): ServerOverrides.Applied {
		overrides.restore()
		if( folder != null ) overrides.apply( folder )
		appWrites()
		overrides.mergeAppFiles( own )
		return overrides.applied()
	}

	private fun everything() = server.walkTopDown().filter { it.isFile }.associate { it.relativeTo( server ).path to it.readText() }.toSortedMap()

	@Test fun filesGoInAndComeOutAgain() {
		run( null )
		val before = everything()
		file( own, "npc/custom/warper.txt", "mine" )
		file( own, "npc/mine/quest.txt", "new" )
		file( own, "npc/scripts_custom.conf", "npc: npc/custom/warper.txt\n" )
		file( own, "db/import/mob_db.yml", "my monsters" )
		file( own, "db/import/item_db.yml", "Header:\n" )
		file( own, "conf/import/groups.yml", "Header:\n" )
		file( own, "conf/import/battle_conf.txt", "max_lv: 99\n" )
		val applied = run()
		assertEquals( emptyList<String>(), applied.problems )
		assertEquals( 7, applied.files.size )
		assertEquals( "mine", File( server, "npc/custom/warper.txt" ).readText() )
		assertEquals( "my monsters", File( server, "db/import/mob_db.yml" ).readText() )

		// again with the same, as every start does: the originals must not become the player's
		run()
		own.deleteRecursively()
		assertTrue( run().isEmpty )
		assertEquals( before, everything() )
	}

	@Test fun turnedOffTheServersHaveTheAppsFilesAlone() {
		run( null )
		val before = everything()
		file( own, "npc/custom/warper.txt", "mine" )
		file( own, "npc/bad.txt", "stops the server" )
		run()
		run( null )
		assertEquals( before, everything() )
	}

	/** rAthena goes by the later of two lines, and by the later of two imported files. */
	@Test fun theAppsSettingsComeAfterThePlayers() {
		file( own, "conf/import/battle_conf.txt", "base_exp_rate: 5000\nmax_lv: 99" )
		file( own, "conf/import/groups.yml", "Header:\n  Type: PLAYER_GROUP_DB\n  Version: 1\n" )
		run()
		assertEquals( listOf( "base_exp_rate: 5000", "max_lv: 99", "base_exp_rate: 100" ), File( server, "conf/import/battle_conf.txt" ).readLines() )
		val groups = File( server, "conf/import/groups.yml" ).readText()
		assertTrue( groups, "  Type: PLAYER_GROUP_DB\n  Version: 1\n" in groups )
		assertTrue( groups, groups.indexOf( "groups_user.yml" ) in 0 until groups.indexOf( "groups_app.yml" ) )
		assertEquals( ServerConf.groupsFile(), File( server, "conf/import/groups_app.yml" ).readText() )
	}

	/** rAthena's texts are in the game's encoding, not UTF-8. */
	@Test fun thePlayersBytesStayAsTheyAre() {
		val korean = "server_name: ".toByteArray() + byteArrayOf( 0xb0.toByte(), 0xa1.toByte() )
		file( own, "conf/import/battle_conf.txt", "" ).writeBytes( korean )
		run()
		assertArrayEquals( korean, File( server, "conf/import/battle_conf.txt" ).readBytes().copyOf( korean.size ) )
	}

	@Test fun newScriptsAreLoadedAndReplacedOnesAreNotLoadedTwice() {
		file( own, "npc/custom/warper.txt", "mine" )
		file( own, "npc/custom/healer.txt", "mine" )
		file( own, "npc/mine/quest.txt", "new" )
		file( own, "npc/mine/shop.yml", "a barter list a script loads" )
		file( own, "npc/scripts_custom.conf", "npc: npc/custom/warper.txt\n" )
		run()
		val lines = File( server, "npc/nostalre_off.conf" ).readLines()
		assertEquals( "the healer stays off", "delnpc: npc/custom/healer.txt", lines.first() )
		assertEquals( listOf( "npc: npc/mine/quest.txt" ), lines.filter { it.startsWith( "npc:" ) } )
		assertTrue( "the app's switches still count", "import: npc/nostalre_off.conf" in File( server, "npc/scripts_custom.conf" ).readText() )
	}

	@Test fun onlyFilesWhereTheServersLookForThemAreUsed() {
		file( own, "conf/char_athena.conf", "server_name: mine" )
		file( own, "ragnarok.db", "" )
		file( own, "npc/nostalre_off.conf", "" )
		file( own, "npc/a\"b.txt", "" )
		file( own, "npc/.DS_Store", "" )
		file( own, "npc/ok.txt", "" )
		file( folder.root, "secret", "s" )
		Files.createSymbolicLink( File( own, "npc/link.txt" ).toPath(), File( folder.root, "secret" ).toPath() )
		val applied = run()
		assertEquals( listOf( "npc/ok.txt" ), applied.files )
		assertEquals( setOf( "conf/char_athena.conf", "ragnarok.db", "npc/nostalre_off.conf", "npc/a\"b.txt", "npc/link.txt" ),
			applied.problems.map { it.substringBefore( ": " ) }.toSet() )
		assertFalse( File( server, "conf/char_athena.conf" ).exists() )
	}

	/** The app can be killed at any point: the app's own files are never lost. */
	@Test fun aStartCutShortIsTakenBack() {
		run( null )
		val before = everything()
		file( own, "npc/custom/warper.txt", "mine" )
		file( own, "npc/new.txt", "new" )
		// after the originals were kept, before the list was written: nothing was touched yet
		overrides.apply( own )
		overrides.restore()
		file( server, ".overridden/files/npc/custom/warper.txt", "the app's warper" )
		run( null )
		assertEquals( before, everything() )
		// after the list, half way through the copies; and half way through taking them back
		for( missing in listOf( "npc/new.txt", "npc/custom/warper.txt" ) ) {
			overrides.apply( own )
			File( server, missing ).delete()
			run( null )
			assertEquals( before, everything() )
		}
	}

	@Test fun whatCanNotBeCopiedIsSaidAndNothingIsHalfThere() {
		run( null )
		val before = everything()
		file( own, "npc/custom/warper.txt", "mine" )
		file( own, "npc/scripts_custom.conf/x.txt", "a folder where the server has a file" )
		overrides.restore()
		overrides.apply( own )
		val applied = overrides.applied()
		assertEquals( emptyList<String>(), applied.files )
		assertTrue( "${applied.problems}", applied.problems.single().startsWith( "Your server files were not used" ) )
		assertEquals( before, everything() - ".overridden/problems" )
	}

	@Test fun anAppUpdateTakesTheRecordWithTheFiles() {
		file( own, "npc/custom/warper.txt", "mine" )
		run()
		server.deleteRecursively()
		file( server, "npc/custom/warper.txt", "the new version's warper" )
		overrides.restore()
		assertEquals( "the new version's warper", File( server, "npc/custom/warper.txt" ).readText() )
	}

	@Test fun otherFilesErrorsAreNotThePlayers() {
		val log = "[29/Dec 20:00:11][Error]: npc_parse_mob: Unknown mob ID 2380 (file 'npc/events/xmas.txt', line '1104').\n" +
			"[29/Dec 20:00:11][Error]: npc_parse_mob: Unknown mob ID 9 (file 'npc/mine/a.txt', line '7').\n" +
			"[29/Dec 20:00:11][Status]: Loading npc/mine/a.txt\n"
		assertEquals( listOf( "npc/mine/a.txt, line 7: npc_parse_mob: Unknown mob ID 9 (file 'npc/mine/a.txt', line '7')." ), ServerOverrides.errors( log, listOf( "npc/mine/a.txt" ) ) )
	}
}
