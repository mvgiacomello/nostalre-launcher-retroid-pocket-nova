package io.github.siklyde.nostalre

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** config.json as the client reads it (client/docs/configuration.md). */
class GameConfigTest {
	@get:Rule val folder = TemporaryFolder()

	private fun launch( look: Look? = null, frameRate: Int = 60, tables: List<File> = emptyList(), data: File? = null ) =
		GameConfig.Launch( folder.root, data, tables, "player", 150000, frameRate, look )

	private fun written( saved: String = "{}", launch: GameConfig.Launch = launch() ) = JSONObject( saved ).also { GameConfig.write( it, launch ) }

	private fun JSONObject.at( path: String ): Any? = path.split( '.' ).fold( this as Any? ) { json, key -> ( json as? JSONObject )?.opt( key ) }

	private fun JSONObject.list( key: String ) = getJSONArray( key ).let { array -> List( array.length() ) { array.getString( it ) } }

	@Test fun aFirstRunGetsEverythingTheGameNeeds() {
		val config = written( launch = launch( tables = listOf( File( "/app/english" ) ), data = File( "/app/data" ) ) )
		assertEquals( listOf( File( folder.root, "data.grf" ).path ), config.list( "grf_paths" ) )
		assertEquals( folder.root.path, config["install_dir"] )
		assertEquals( listOf( "/app/english" ), config.list( "table_dirs" ) )
		assertEquals( "/app/data", config["data_dir"] )
		assertEquals( "renewal", config["era"] )
		assertEquals( true, config["auto_reconnect"] )
		assertEquals( 60, config["frame_rate"] )
		assertEquals( "player", config.at( "solo.username" ) )
		assertEquals( 150000, config.at( "solo.char_id" ) )
		assertEquals( true, config.at( "custom.skill.al_teleport.separate_lvl" ) )
		assertNull( "no look picked: the client's own defaults", config.at( "custom.hd" ) )
	}

	@Test fun theGameIsToldWhichWorldItIsIn() {
		val launch = GameConfig.Launch( folder.root, null, emptyList(), "player", 150000, 60, null, World.CLASSIC )
		assertEquals( "classic", written( """{ "era": "renewal" }""", launch )["era"] )
	}

	/** Whatever the game saved the last time. */
	@Test fun theGameIsToldWhatPlayWasPressedWith() {
		fun launch( pad: Boolean ) = GameConfig.Launch( folder.root, null, emptyList(), "player", 150000, 60, null, pad = pad )
		assertEquals( false, written( """{ "start_with_pad": true }""", launch( false ) )["start_with_pad"] )
		assertEquals( true, written( """{ "start_with_pad": false }""", launch( true ) )["start_with_pad"] )
	}

	/** Written at every launch: an account that is no GM any more loses the page. */
	@Test fun theGameIsToldWhetherTheAccountIsAGms() {
		fun launch( gm: Boolean ) = GameConfig.Launch( folder.root, null, emptyList(), "player", 150000, 60, null, gameMaster = gm )
		assertEquals( true, written( launch = launch( true ) )["game_master"] )
		assertEquals( false, written( """{ "game_master": true }""", launch( false ) )["game_master"] )
	}

	/** Only a choice made in the hub is written: the game has the same setting. */
	@Test fun theTouchControlsAreLeftToTheGameUnlessPicked() {
		fun launch( picked: Boolean? ) = GameConfig.Launch( folder.root, null, emptyList(), "player", 150000, 60, null, touchControls = picked )
		assertNull( "the client's own default", written( launch = launch( null ) ).opt( "touch_controls" ) )
		assertEquals( false, written( """{ "touch_controls": false }""", launch( null ) )["touch_controls"] )
		assertEquals( true, written( """{ "touch_controls": false }""", launch( true ) )["touch_controls"] )
		assertEquals( false, written( """{ "touch_controls": true }""", launch( false ) )["touch_controls"] )
	}

	@Test fun withoutLooseFilesThereAreNone() {
		val config = written()
		assertEquals( JSONObject.NULL, config["data_dir"] )
		assertEquals( 0, ( config["table_dirs"] as JSONArray ).length() )
	}

	@Test fun whatTheClientSavedStays() {
		val config = written( """{"volume": 3, "auto_reconnect": false, "custom": {"hd": {"enabled": true, "bloom": 0.1}, "loot": {"x": 1}}}""" )
		assertEquals( 3, config["volume"] )
		assertEquals( false, config["auto_reconnect"] )
		assertEquals( true, config.at( "custom.hd.enabled" ) )
		assertEquals( 1, config.at( "custom.loot.x" ) )
	}

	@Test fun eachLookSetsItsOwnOptions() {
		val saved = """{"custom": {"hd": {"enabled": true, "bloom": 0.1}, "filtering": {"world": false}}}"""
		val enhanced = written( saved, launch( Look.ENHANCED ) )
		assertEquals( true, enhanced.at( "custom.hd.enabled" ) )
		assertEquals( "medium", enhanced.at( "custom.hd.preset" ) )
		assertEquals( true, enhanced.at( "custom.filtering.sprite_upscale" ) )
		assertEquals( "the player's own", "0.1", enhanced.at( "custom.hd.bloom" ).toString() )
		assertEquals( false, enhanced.at( "custom.filtering.world" ) )
		for( look in listOf( Look.ORIGINAL, Look.BATTERY ) ) {
			val config = written( saved, launch( look, look.frameRate ) )
			assertEquals( false, config.at( "custom.hd.enabled" ) )
			assertEquals( false, config.at( "custom.filtering.sprite_upscale" ) )
			assertEquals( if( look == Look.BATTERY ) 30 else 60, config["frame_rate"] )
		}
	}

	/** What a look writes shows as that look, and so does what the player turns on in the game. */
	@Test fun aLookIsReadBackFromTheConfig() {
		for( look in Look.entries )
			assertEquals( look, Look.of( written( launch = launch( look ) ), look.frameRate ) )
		assertEquals( Look.ORIGINAL, Look.of( JSONObject(), 60 ) )
		assertEquals( Look.ORIGINAL, Look.of( JSONObject(), 120 ) )
		assertEquals( Look.ENHANCED, Look.of( JSONObject( """{"custom": {"hd": {"enabled": true}}}""" ), 30 ) )
	}

	/** Every key written is one the client documents (it drops the others, silently). */
	@Test fun theClientKnowsTheKeys() {
		val known = File( "../../client/docs/configuration.md" ).readText()
		for( key in listOf( "custom.hd.enabled", "custom.hd.preset", "custom.hd.grass", "custom.hd.night_darkness", "custom.filtering.sprite_upscale", "frame_rate", "table_dirs", "start_with_pad", "touch_controls" ) )
			assertTrue( key, "`$key`" in known )
	}

	private fun mode( id: Int, rate: Float, width: Int = 1280 ) = DisplayRate.Mode( id, width, 960, rate )

	@Test fun thePanelRunsAtTheRateTheGameNeeds() {
		val modes = listOf( mode( 1, 120.0f ), mode( 2, 60.000004f ), mode( 3, 90f ), mode( 4, 60f, width = 640 ) )
		assertEquals( 2, DisplayRate.pick( modes, modes[0], 60 ) )
		assertEquals( 2, DisplayRate.pick( modes, modes[0], 30 ) )
		assertEquals( 1, DisplayRate.pick( modes, modes[1], 120 ) )
	}

	@Test fun aPanelWithoutThatRateIsLeftAlone() {
		val modes = listOf( mode( 1, 60f ), mode( 4, 120f, width = 640 ) )
		assertNull( "never another size", DisplayRate.pick( modes, modes[0], 120 ) )
		assertNull( DisplayRate.pick( listOf( mode( 1, 90f ) ), mode( 1, 90f ), 60 ) )
	}

	@Test fun sizesCountFilesOnceAndNotWhatLinksPointTo() {
		val dir = folder.newFolder( "a" )
		File( dir, "x" ).writeBytes( ByteArray( 1000 ) )
		File( dir, "sub" ).mkdir()
		File( dir, "sub/y" ).writeBytes( ByteArray( 500 ) )
		val big = File( folder.newFolder( "game" ), "big" ).apply { writeBytes( ByteArray( 9000 ) ) }
		java.nio.file.Files.createSymbolicLink( File( dir, "link" ).toPath(), big.toPath() )
		java.nio.file.Files.createSymbolicLink( File( dir, "links" ).toPath(), big.parentFile!!.toPath() )
		assertEquals( 1500, Storage.size( dir ) )
		assertEquals( 0, Storage.size( File( dir, "missing" ) ) )
		assertEquals( "4.2 GB", Storage.show( 4_509_715_661 ) )
		assertEquals( "12 MB", Storage.show( 12_582_912 ) )
	}

	@Test fun aFolderOnACardThatIsOutIsKnown() {
		val storage = folder.newFolder( "storage" )
		File( storage, "1234-ABCD/Games" ).mkdirs()
		File( storage, "emulated/0" ).mkdirs()
		fun card( path: String ) = GameDir.missingCard( File( storage, path ), storage )
		assertNull( "in, whatever happened to the folder", card( "1234-ABCD/Games/ro" ) )
		assertEquals( "9999-0000", card( "9999-0000/Games/ro" ) )
		assertNull( "the device's own storage", card( "emulated/0/ro" ) )
		assertNull( GameDir.missingCard( File( "/elsewhere/ro" ), storage ) )
		assertFalse( File( storage, "9999-0000" ).exists() )
	}
}
