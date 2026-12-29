package io.github.siklyde.nostalre

import android.app.Application
import android.content.Intent
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowEnvironment
import org.robolectric.shadows.ShadowLooper
import java.io.File

/** Renewal and Classic side by side: nothing of one may reach the other. Needs the staged assets (scripts/build-apk.sh). */
@RunWith( RobolectricTestRunner::class )
@Config( shadows = [AllFilesEnvironment::class] )
class WorldTest {
	@get:Rule val folder = TemporaryFolder()

	private val app: Application = RuntimeEnvironment.getApplication()
	private var activity: ActivityController<MainActivity>? = null
	private val servers = listOf( "login-server", "char-server", "map-server" )

	@Before fun anApkWithBothWorlds() {
		assumeTrue( "the APK's assets are not staged", runCatching { app.assets.open( "ragnarok.db" ).close() }.isSuccess )
		app.applicationInfo.nativeLibraryDir = folder.newFolder( "lib" ).path
		ShadowEnvironment.setExternalStorageDirectory( folder.newFolder( "shared" ).toPath() )
		packClassic( true )
		val game = folder.newFolder( "game" )
		File( game, "data.grf" ).writeBytes( ByteArray( 46 ).also { header ->
			"Event Horizon".toByteArray().copyInto( header )
			header[43] = 3
		} )
		GameDir.set( app, game )
	}

	@After fun close() {
		activity?.pause()?.stop()?.destroy()
		serversStop()
	}

	/** Robolectric runs no service of its own: this is what the app's own stop request does */
	private fun serversStop() {
		Robolectric.buildService( ServerService::class.java, Intent( ServerService.ACTION_STOP ) ).create().startCommand( 0, 1 )
		assertTrue( ServerService.status === ServerStatus.Stopped )
	}

	private fun packClassic( on: Boolean ) = servers.map { File( app.applicationInfo.nativeLibraryDir, World.CLASSIC.program( it ) ) }
		.forEach { if( on ) it.writeText( "" ) else it.delete() }

	private fun save( world: World, name: String ) {
		File( world.saveDir( app ), "ragnarok.db" ).delete()
		val before = World.current( app )
		World.switch( app, world )
		Installer.createSave( app )
		Installer.upgradeSave( app )
		Account.setName( app, "player" )
		SaveDb.open( app ).use { it.execSQL( "INSERT INTO `char` (account_id, name, class, base_level) VALUES ((SELECT account_id FROM login WHERE userid = 'player'), ?, 3, 34)", arrayOf( name ) ) }
		World.switch( app, before )
	}

	private fun heroes( world: World ) = Saves.store( app, world ).heroes().map { it.name }

	@Test fun theServersAreNamedAsTheApkPacksThem() {
		assertEquals( listOf( "libloginserver.so", "libcharserver.so", "libmapserver.so", "libgrfserver.so" ), ServerService.specs( emptyList() ).map { it.program } )
		assertEquals( listOf( "libloginserverclassic.so", "libcharserverclassic.so", "libmapserverclassic.so", "libgrfserver.so" ),
			ServerService.specs( emptyList(), World.CLASSIC ).map { it.program } )
	}

	@Test fun anApkWithoutClassicServersIsRenewalAlone() {
		World.switch( app, World.CLASSIC )
		assertEquals( World.CLASSIC, World.current( app ) )
		packClassic( false )
		assertEquals( listOf( World.RENEWAL ), World.choices( app ) )
		assertEquals( "the one it was left in can't run", World.RENEWAL, World.current( app ) )
		packClassic( true )
		assertEquals( "and is back with its servers", World.CLASSIC, World.current( app ) )
	}

	/** Players have a save already: Renewal's stays where it was before there were worlds. */
	@Test fun renewalKeepsItsPlacesAndClassicHasItsOwn() {
		assertEquals( File( app.filesDir, "save/ragnarok.db" ), SaveDb.file( app, World.RENEWAL ) )
		assertEquals( File( app.filesDir, "save/classic/ragnarok.db" ), SaveDb.file( app, World.CLASSIC ) )
		assertEquals( "saves", Saves.backups( app, World.RENEWAL ).name )
		assertEquals( "saves-classic", Saves.backups( app, World.CLASSIC ).name )
	}

	@Test fun settingsAccountAndLastCharacterAreEachWorldsOwn() {
		save( World.RENEWAL, "Leaf" )
		save( World.CLASSIC, "Moss" )
		ServerSettings.save( app, ServerSettings.defaults.with( ServerSettings.BASE_EXP, 25 ) )
		Account.setName( app, "renewal" )
		GameSession.played( app, 150001 )
		World.switch( app, World.CLASSIC )
		assertEquals( ServerSettings.defaults, ServerSettings.load( app ) )
		assertEquals( "player", Account.name( app ) )
		assertEquals( 0, GameSession.character( app ) )
		assertEquals( listOf( "Moss" ), heroes( World.current( app ) ) )
		World.switch( app, World.RENEWAL )
		assertEquals( 25, ServerSettings.load( app )[ServerSettings.BASE_EXP] )
		assertEquals( "renewal", Account.name( app ) )
		assertEquals( 150001, GameSession.character( app ) )
		assertEquals( listOf( "Leaf" ), heroes( World.current( app ) ) )
	}

	private fun picture() = File( Paths( app ).snapshots, "150000.png" ).takeIf { it.isFile }?.readText()

	private fun draw( value: String ) = File( Paths( app ).snapshots, "150000.png" ).apply { parentFile!!.mkdirs() }.writeText( value )

	/** Both worlds number their characters from 150000, and the game knows one folder. */
	@Test fun aCharacterNeverWearsTheOtherWorldsPicture() {
		draw( "Leaf" )
		World.switch( app, World.CLASSIC )
		assertNull( picture() )
		draw( "Moss" )
		World.switch( app, World.RENEWAL )
		assertEquals( "Leaf", picture() )
		World.switch( app, World.CLASSIC )
		assertEquals( "Moss", picture() )
	}

	/** The app can be killed between any two steps of a switch: the next start finishes it. */
	@Test fun aSwitchCutShortIsFinished() {
		val parked = { era: String -> File( app.filesDir, "snapshots-$era" ) }
		val state = app.getSharedPreferences( "world", 0 )
		for( step in 0..2 ) {
			draw( "Leaf" )
			parked( "classic" ).mkdirs()
			File( parked( "classic" ), "150000.png" ).writeText( "Moss" )
			state.edit().putString( "world", "CLASSIC" ).putString( "snapshots", "RENEWAL" ).commit()
			if( step > 0 ) Paths( app ).snapshots.renameTo( parked( "renewal" ) )
			if( step > 1 ) parked( "classic" ).renameTo( Paths( app ).snapshots )
			World.settle( app )
			assertEquals( "cut after $step", "Moss", picture() )
			World.switch( app, World.RENEWAL )
			assertEquals( "cut after $step", "Leaf", picture() )
			listOf( Paths( app ).snapshots, parked( "classic" ), parked( "renewal" ) ).forEach { it.deleteRecursively() }
		}
	}

	private fun exported() = File( folder.root, "export.zip" ).also { it.delete() }

	@Test fun anExportHoldsBothWorldsAndBringsBothBack() {
		save( World.RENEWAL, "Leaf" )
		save( World.CLASSIC, "Moss" )
		World.switch( app, World.CLASSIC )
		ServerSettings.save( app, ServerSettings.defaults.with( ServerSettings.BASE_EXP, 3 ) )
		draw( "Moss" )
		val file = exported()
		assertEquals( emptyMap<World, String>(), Saves.export( app, file ) )
		assertEquals( "an app that knows no worlds reads Renewal's", "renewal", BackupFile.info( file ).era )

		save( World.RENEWAL, "Fern" )
		save( World.CLASSIC, "Reed" )
		ServerSettings.save( app, ServerSettings.defaults )
		val candidates = Saves.inspect( app, file )
		assertEquals( setOf( World.RENEWAL, World.CLASSIC ), candidates.keys )
		for( ( world, candidate ) in candidates )
			Saves.replace( app, candidate, world )
		assertEquals( listOf( "Leaf" ), heroes( World.RENEWAL ) )
		assertEquals( listOf( "Moss" ), heroes( World.CLASSIC ) )
		assertEquals( 3, ServerSettings.load( app, World.CLASSIC )[ServerSettings.BASE_EXP] )
		assertEquals( 1, ServerSettings.load( app, World.RENEWAL )[ServerSettings.BASE_EXP] )
		assertNull( "someone else has that number now", picture() )
		for( ( world, name ) in listOf( World.RENEWAL to "Fern", World.CLASSIC to "Reed" ) )
			assertTrue( name, BackupFile.info( Backups.list( Saves.backups( app, world ) ).first() ).heroes().startsWith( name ) )
	}

	@Test fun anEmptyWorldIsLeftOutOfAnExport() {
		save( World.CLASSIC, "Moss" )
		Installer.createSave( app )
		val file = exported()
		Saves.export( app, file )
		assertEquals( listOf( World.CLASSIC ), Saves.inspect( app, file ).keys.toList() )
	}

	/** The world being played must stay exportable, whatever happened to the other one: and the player is told. */
	@Test fun aDamagedOtherWorldDoesNotStopAnExport() {
		save( World.RENEWAL, "Leaf" )
		save( World.CLASSIC, "Moss" )
		SaveDb.file( app, World.CLASSIC ).writeBytes( ByteArray( 8192 ) { 0x5a } )
		val file = exported()
		assertEquals( setOf( World.CLASSIC ), Saves.export( app, file ).keys )
		assertEquals( listOf( World.RENEWAL ), Saves.inspect( app, file ).keys.toList() )
	}

	@Test fun anAppWithoutTheWorldTakesTheRestOfAnExport() {
		save( World.RENEWAL, "Leaf" )
		save( World.CLASSIC, "Moss" )
		val both = exported().also { Saves.export( app, it ) }
		World.switch( app, World.CLASSIC )
		val backup = Saves.snapshot( app, Backups.Reason.SESSION )!!
		packClassic( false )
		assertEquals( listOf( World.RENEWAL ), Saves.inspect( app, both ).keys.toList() )
		val refused = assertThrows( SaveException::class.java ) { Saves.inspect( app, backup ) }
		assertTrue( refused.message, "Classic" in refused.message!! )
	}

	@Test fun eachWorldOffersItsOwnBackups() {
		save( World.RENEWAL, "Leaf" )
		save( World.CLASSIC, "Moss" )
		Saves.snapshot( app, Backups.Reason.SESSION )
		World.switch( app, World.CLASSIC )
		Saves.snapshot( app, Backups.Reason.SESSION )
		assertEquals( listOf( "Moss (Archer 34)" ), Saves.restorable( app ).map { it.second.heroes() } )
		World.switch( app, World.RENEWAL )
		assertEquals( listOf( "Leaf (Archer 34)" ), Saves.restorable( app ).map { it.second.heroes() } )
	}

	@Test fun aClassicCharacterStartsWhereThePreRenewalServersSay() {
		Installer.run( app )
		val renewal = ServerConf.startMap( app, false )
		World.switch( app, World.CLASSIC )
		assertEquals( "iz_int", renewal )
		assertEquals( "new_1-1", ServerConf.startMap( app, false ) )
		ServerSettings.save( app, ServerSettings.defaults.with( ServerSettings.STARTER_WINGS, true ) )
		ServerConf.writeWings( app )
		val conf = ServerConf.char( app )
		assertTrue( "$conf", conf.getValue( "start_items_pre" ).endsWith( ":602,1,0" ) )
		assertFalse( "it has no Infinite Fly Wing", conf.getValue( "start_items_pre" ).contains( "12887" ) )
	}

	@Test fun whatClassicLacksIsNotOffered() {
		val all = ServerSettings.all.fold( ServerSettings.defaults ) { values, setting ->
			if( setting is ServerSettings.Npc ) values.with( setting, true ) else values
		}.with( ServerSettings.SEASON, Season.CHRISTMAS.ordinal )
		assertTrue( "booster" in ServerConf.npcFile( all ) && "christmas" in ServerConf.npcFile( all ) )
		val classic = ServerConf.npcFile( all, world = World.CLASSIC )
		assertFalse( classic, "booster" in classic || "christmas" in classic )
		assertEquals( listOf( Season.OFF, Season.BY_DATE, Season.VALENTINE ), ServerSettings.SEASON.stepsIn( World.CLASSIC ).map { Season.entries[it] } )
	}

	// --- on screen

	private fun texts( view: View ): List<TextView> = when( view ) {
		is TextView -> listOf( view )
		is ViewGroup -> ( 0 until view.childCount ).flatMap { texts( view.getChildAt( it ) ) }
		else -> emptyList()
	}

	private fun shown() = texts( activity!!.get().window.decorView )

	private fun waitFor( text: String ): TextView {
		val deadline = System.nanoTime() + 30_000_000_000
		while( shown().none { text in it.text } ) {
			assertTrue( "$text; on screen: ${shown().map { it.text }}", System.nanoTime() < deadline )
			ShadowLooper.idleMainLooper()
			Thread.sleep( 10 )
		}
		return shown().first { text in it.text }
	}

	private fun start() {
		activity = Robolectric.buildActivity( MainActivity::class.java, Intent( Intent.ACTION_MAIN ) ).setup()
	}

	@Test fun l2GoesToANewClassicWorldAndBack() {
		save( World.RENEWAL, "Leaf" )
		Installer.run( app )
		start()
		waitFor( "Renewal" )
		activity!!.get().dispatchKeyEvent( KeyEvent( KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_L2 ) )
		waitFor( "Go to the Classic world?" )
		assertEquals( "asked first", World.RENEWAL, World.current( app ) )
		waitFor( "Go to Classic" ).performClick()
		waitFor( "Saving" )
		Thread.sleep( 300 )
		assertEquals( "not while the servers run", World.RENEWAL, World.current( app ) )
		serversStop()
		waitFor( "How do you want to play?" ) // a new world
		assertEquals( World.CLASSIC, World.current( app ) )
		assertEquals( "the username is known", "player", Account.name( app ) )
		assertEquals( emptyList<String>(), heroes( World.CLASSIC ) )
		assertEquals( listOf( "Leaf" ), heroes( World.RENEWAL ) )
		PlayStyle.markAsked( app )

		serversStop()
		activity!!.pause().stop().destroy()
		start()
		waitFor( "Classic" ).let { ( it.parent as View ).performClick() }
		waitFor( "Go to Renewal" ).performClick()
		serversStop()
		waitFor( "Renewal" )
		waitFor( "Leaf" )
	}

	/** Settings changed on the way to the World tab are saved: staying after all, the servers have to take them. */
	@Test fun stayingAfterChangedSettingsRestartsTheServers() {
		save( World.RENEWAL, "Leaf" )
		Installer.run( app )
		start()
		waitFor( "Leaf" )
		MainActivity::class.java.getDeclaredMethod( "offerWorld", World::class.java, Boolean::class.java ).apply { isAccessible = true }.invoke( activity!!.get(), World.CLASSIC, true )
		waitFor( "Stay in Renewal" ).performClick()
		waitFor( "Restarting server" )
		serversStop()
		waitFor( "Leaf" )
	}

	/** After an update, the world not being played meets the new servers later: its backup and upgrade wait for then. */
	@Test fun theOtherWorldsSaveIsUpgradedWhenItIsNextPlayed() {
		save( World.RENEWAL, "Leaf" )
		save( World.CLASSIC, "Moss" )
		Installer.run( app )
		shadowOf( app.packageManager ).getInternalMutablePackageInfo( app.packageName ).lastUpdateTime = 1
		for( world in World.entries )
			SaveDb.open( app, world ).use { it.version = 0 }
		start()
		waitFor( "Renewal" )
		assertEquals( 0, SaveDb.open( app, World.CLASSIC ).use { SaveSchema.version( it ) } )
		assertFalse( Installer.needed( app ) )
		serversStop()
		activity!!.pause().stop().destroy()
		World.switch( app, World.CLASSIC )
		start()
		waitFor( "Classic" )
		assertEquals( SaveSchema.VERSION, SaveDb.open( app, World.CLASSIC ).use { SaveSchema.version( it ) } )
		assertTrue( Backups.list( Saves.backups( app, World.CLASSIC ) ).single().name.endsWith( "-update.zip" ) )
	}
}
