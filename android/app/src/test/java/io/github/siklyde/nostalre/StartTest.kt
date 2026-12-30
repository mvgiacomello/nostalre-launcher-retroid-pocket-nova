package io.github.siklyde.nostalre

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.os.Environment
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowContextImpl
import org.robolectric.shadows.ShadowEnvironment
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.util.Date
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

/** Access to all files, which Robolectric has no switch for. */
@Implements( Environment::class )
class AllFilesEnvironment : ShadowEnvironment() {
	companion object {
		@JvmStatic @Implementation fun isExternalStorageManager() = true
	}
}

/** An app Android sees in the background, while [refuses]. */
@Implements( className = "android.app.ContextImpl" )
class BackgroundContext : ShadowContextImpl() {
	companion object {
		@Volatile var refuses = false
	}

	@Implementation override fun startForegroundService( service: Intent ): ComponentName? {
		if( refuses )
			throw IllegalStateException( "startForegroundService() not allowed" )
		return super.startForegroundService( service )
	}
}

/** What the app does with the save before the servers get to it. Needs the staged assets (scripts/build-apk.sh). */
@RunWith( RobolectricTestRunner::class )
@Config( shadows = [AllFilesEnvironment::class, BackgroundContext::class] )
class StartTest {
	@get:Rule val folder = TemporaryFolder()

	private val app: Application = RuntimeEnvironment.getApplication()
	private var activity: ActivityController<MainActivity>? = null
	private val backups get() = Backups.list( Saves.backups( app ) )

	@Before fun aGameFolderAndAnAccount() {
		assumeTrue( "the APK's assets are not staged", runCatching { app.assets.open( "ragnarok.db" ).close() }.isSuccess )
		app.applicationInfo.nativeLibraryDir = folder.newFolder( "lib" ).path
		ShadowEnvironment.setExternalStorageDirectory( folder.newFolder( "shared" ).toPath() )
		val game = folder.newFolder( "game" )
		File( game, "data.grf" ).writeBytes( ByteArray( 46 ).also { header ->
			"Event Horizon".toByteArray().copyInto( header )
			header[43] = 3
		} )
		GameDir.set( app, game )
	}

	@After fun close() {
		activity?.pause()?.stop()?.destroy()
		// Robolectric runs no service of its own: this takes back the start the hub asked for
		Robolectric.buildService( ServerService::class.java, Intent( ServerService.ACTION_STOP ) ).create().startCommand( 0, 1 )
		assertTrue( ServerService.status === ServerStatus.Stopped )
	}

	private fun save( name: String ) {
		SaveDb.file( app ).parentFile!!.deleteRecursively()
		Installer.createSave( app )
		Account.setName( app, "player" )
		SaveDb.open( app ).use { it.execSQL( "INSERT INTO `char` (account_id, name, class, base_level) VALUES ((SELECT account_id FROM login WHERE userid = 'player'), ?, 3, 34)", arrayOf( name ) ) }
	}

	/** Marks this version's files as unpacked: no update */
	private fun installed() = Installer.run( app )

	private fun start() {
		activity = Robolectric.buildActivity( MainActivity::class.java, Intent( Intent.ACTION_MAIN ) ).setup()
	}

	private fun texts( view: View ): List<TextView> = when( view ) {
		is TextView -> listOf( view )
		is ViewGroup -> ( 0 until view.childCount ).flatMap { texts( view.getChildAt( it ) ) }
		else -> emptyList()
	}

	private fun shown() = texts( activity!!.get().window.decorView )

	private fun until( what: String, condition: () -> Boolean ) {
		val deadline = System.nanoTime() + 30_000_000_000
		while( !condition() ) {
			assertTrue( "$what; on screen: ${shown().map { it.text }}", System.nanoTime() < deadline )
			ShadowLooper.idleMainLooper()
			Thread.sleep( 10 )
		}
	}

	private fun waitFor( text: String ): TextView {
		until( text ) { shown().any { text in it.text } }
		return shown().first { text in it.text }
	}

	private fun startedServers(): Boolean = shadowOf( app ).peekNextStartedService()?.component?.className == ServerService::class.java.name

	private fun characters() = Saves.store( app ).heroes().map { it.name }

	@Test fun aDamagedSaveIsNotGivenToTheServersAndABackupBringsItBack() {
		save( "Leaf" )
		installed()
		Saves.snapshot( app, Backups.Reason.SESSION )
		val db = SaveDb.file( app )
		db.writeBytes( db.readBytes().also { it.fill( 0x5a, 4096 ) } )
		val damaged = db.readBytes()

		start()
		waitFor( "Your save is damaged" )
		assertFalse( startedServers() )
		assertArrayEquals( damaged, db.readBytes() )

		waitFor( "Leaf (Archer 34)" ).performClick()
		until( "servers started" ) { startedServers() }
		assertEquals( listOf( "Leaf" ), characters() )
		assertEquals( "player", Account.name( app ) )
		val kept = Saves.backups( app ).listFiles()!!.single { it.name.startsWith( "unopened-" ) }
		assertArrayEquals( "the damaged one is kept", damaged, File( kept, "ragnarok.db" ).readBytes() )
	}

	@Test fun anUpdatedAppBacksTheSaveUpBeforeItOpensIt() {
		save( "Leaf" )
		installed()
		shadowOf( app.packageManager ).getInternalMutablePackageInfo( app.packageName ).lastUpdateTime = 1
		start()
		until( "servers started" ) { startedServers() }
		val backup = backups.single()
		assertTrue( backup.name, backup.name.endsWith( "-update.zip" ) )
		// as it was: from before the schema was brought up
		SaveDb.open( Saves.store( app ).inspect( backup ).database, wal = false ).use { assertEquals( 0, SaveSchema.version( it ) ) }
		SaveDb.open( app ).use { assertEquals( SaveSchema.VERSION, SaveSchema.version( it ) ) }
	}

	@Test fun aNewInstallOffersTheBackupOfTheOneBefore() {
		save( "Leaf" )
		ServerSettings.save( app, ServerSettings.defaults.with( ServerSettings.BASE_EXP, 5 ) )
		Saves.snapshot( app, Backups.Reason.SESSION )
		SaveDb.file( app ).parentFile!!.deleteRecursively()
		Account.forget( app )
		ServerSettings.save( app, ServerSettings.defaults )

		start()
		waitFor( "There is a backup of your characters" )
		assertNull( shadowOf( app ).peekNextStartedService() )
		waitFor( "Restore it" ).performClick()
		until( "servers started" ) { startedServers() }
		assertEquals( listOf( "Leaf" ), characters() )
		assertEquals( "player", Account.name( app ) )
		assertEquals( "the settings come back too", 5, ServerSettings.load( app )[ServerSettings.BASE_EXP] )
	}

	/** The test build beside the player's app: its many sessions must not push the player's backups out. */
	@Test fun rotationLeavesAnotherAppsBackupsAlone() {
		save( "Leaf" )
		val mine = Saves.backups( app ).apply { mkdirs() }
		val others = listOf( "com.nostalre.nova", "com.nostalre.nova.test" ).filter { it != app.packageName }
			.map { File( mine.parentFile!!.parentFile, "${Saves.folder( it )}/saves" ).apply { mkdirs() } }
		assertTrue( others.isNotEmpty() && mine !in others )
		val names = ( 1..28 ).map { "nostalre-202601%02d-120000-session.zip".format( it ) }
		for( dir in others + mine )
			names.forEach { File( dir, it ).writeText( "old" ) }
		Saves.snapshot( app, Backups.Reason.SESSION )
		assertTrue( "this app's own are rotated", names.any { !File( mine, it ).exists() } )
		for( dir in others )
			assertEquals( names, dir.list()!!.sorted() )
	}

	private fun groupInSave() = SaveDb.open( app ).use { db ->
		db.rawQuery( "SELECT group_id FROM login WHERE account_id = ?", arrayOf( Account.id( app ).toString() ) ).use { it.moveToFirst(); it.getInt( 0 ) }
	}

	private fun asBefore( group: Int ) {
		save( "Leaf" )
		app.getSharedPreferences( "account", 0 ).edit().remove( "group" ).commit()
		SaveDb.open( app ).use { it.execSQL( "UPDATE login SET group_id = $group WHERE userid = 'player'" ) }
	}

	@Test fun anAccountOfBeforeTheChoiceBecomesAnAdventurerAndAGmStaysOne() {
		asBefore( 0 )
		Account.migrateGroup( app )
		assertEquals( 1, groupInSave() )
		// picked since: the next start leaves it
		Account.setGroup( app, Account.Group.PLAYER )
		Account.migrateGroup( app )
		assertEquals( 0, groupInSave() )
		assertEquals( Account.Group.PLAYER, Account.group( app ) )
		asBefore( 99 )
		Account.migrateGroup( app )
		assertEquals( 99, groupInSave() )
	}

	@Test fun aNewAccountIsAnAdventurer() {
		save( "Leaf" )
		assertEquals( 1, groupInSave() )
	}

	@Test fun aBackupBringsItsAccountsGroupBack() {
		save( "Fern" )
		Account.setGroup( app, Account.Group.PLAYER )
		val file = Saves.store( app ).export( File( folder.root, "fern.zip" ) ) { BackupInfo( Date(), "0.4.0", 1, "renewal", it, ServerConf.picks( app ) ) }
		save( "Leaf" )
		installed()
		Account.setGroup( app, Account.Group.GM )
		Saves.replace( app, Saves.store( app ).inspect( file ) )
		assertEquals( Account.Group.PLAYER, Account.group( app ) )
		assertEquals( 0, groupInSave() )
	}

	@Test fun aNewWorldIsAskedForItsStyleOnce() {
		installed()
		app.getSharedPreferences( "play_style", 0 ).edit().clear().commit()
		Installer.createSave( app )
		Account.setName( app, "player" )
		start()
		waitFor( "How do you want to play?" )
		waitFor( "Weekend Hero" ).performClick()
		assertEquals( PlayStyle.WEEKEND, PlayStyle.of( ServerSettings.load( app ) ) )
		assertTrue( PlayStyle.asked( app ) )
	}

	@Test fun someoneWithCharactersIsNotAskedForAStyle() {
		save( "Leaf" )
		installed()
		app.getSharedPreferences( "play_style", 0 ).edit().clear().commit()
		start()
		waitFor( "CHARACTERS" )
		assertTrue( PlayStyle.asked( app ) )
		assertEquals( ServerSettings.defaults, ServerSettings.load( app ) )
	}

	private fun lastPlayed( name: String ): Int = SaveDb.open( app ).use { db ->
		db.rawQuery( "SELECT char_id FROM `char` WHERE name = ?", arrayOf( name ) ).use { it.moveToFirst(); it.getInt( 0 ) }
	}.also { GameSession.played( app, it ) }

	@Test fun continuingGoesPastTheHubUntilBIsPressed() {
		save( "Leaf" )
		installed()
		lastPlayed( "Leaf" )
		GameSession.setContinues( app, true )
		start()
		until( "waiting for the servers" ) { shown().any { "Characters" == it.text.toString() } }
		val b = KeyEvent.KEYCODE_BUTTON_B
		activity!!.get().dispatchKeyEvent( KeyEvent( KeyEvent.ACTION_DOWN, b ) )
		activity!!.get().dispatchKeyEvent( KeyEvent( KeyEvent.ACTION_UP, b ) )
		waitFor( "CHARACTERS" )
		// and it stays there
		Thread.sleep( 300 )
		ShadowLooper.idleMainLooper()
		waitFor( "CHARACTERS" )
	}

	@Test fun theHubKnowsAFingerFromAButton() {
		save( "Leaf" )
		installed()
		start()
		waitFor( "CHARACTERS" )
		val hub = activity!!.get()
		assertTrue( "nothing pressed yet: a handheld has its pad", hub.withPad )
		val finger = MotionEvent.obtain( 0, 0, MotionEvent.ACTION_DOWN, 1f, 1f, 0 )
		hub.dispatchTouchEvent( finger )
		finger.recycle()
		assertFalse( hub.withPad )
		hub.dispatchKeyEvent( KeyEvent( KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT ) )
		assertTrue( hub.withPad )
	}

	/** Coming back from the game (or anywhere) is not starting the app: it ends at the hub. */
	@Test fun onlyStartingTheAppContinues() {
		save( "Leaf" )
		installed()
		GameSession.setContinues( app, true )
		start() // nobody played yet
		waitFor( "CHARACTERS" )
		lastPlayed( "Leaf" )
		activity!!.get().setContentView( View( app ) )
		MainActivity::class.java.getDeclaredField( "hub" ).apply { isAccessible = true }.set( activity!!.get(), null )
		activity!!.pause().resume()
		waitFor( "CHARACTERS" )
	}

	@Test fun aDeletedCharacterIsNotContinuedWith() {
		save( "Leaf" )
		installed()
		lastPlayed( "Leaf" )
		SaveDb.open( app ).use { it.execSQL( "UPDATE `char` SET char_id = char_id + 1" ) }
		GameSession.setContinues( app, true )
		start()
		waitFor( "CHARACTERS" )
	}

	@Test fun aCardThatIsOutIsNamedAndTheFolderKept() {
		save( "Leaf" )
		installed()
		GameDir.set( app, File( "/storage/1234-ABCD/ro" ) )
		start()
		waitFor( "The memory card with your game files is not in the device" )
		assertFalse( startedServers() )
		assertEquals( File( "/storage/1234-ABCD/ro" ), GameDir.picked( app ) )
	}

	@Test fun aNewerSaveIsLeftToTheNewerApp() {
		save( "Leaf" )
		installed()
		SaveDb.open( app ).use { it.version = SaveSchema.VERSION + 1 }
		start()
		waitFor( "newer version of the app" )
		assertFalse( startedServers() )
	}

	/** Found out before the player's own save is put away, not by servers that then can't use the new one. */
	@Test fun aSaveThatCanNotBeBroughtUpToDateIsNotImported() {
		save( "Fern" )
		// a table the servers need can't be added: something else has its name
		SaveDb.open( app ).use { it.execSQL( "DROP TABLE guild" ); it.execSQL( "CREATE VIEW guild AS SELECT 1" ) }
		val file = Saves.store( app ).export( File( folder.root, "fern.zip" ) ) { BackupInfo( Date(), "0.4.0", 1, "renewal", it, emptyMap() ) }
		save( "Leaf" )
		installed()
		assertThrows( Exception::class.java ) { Saves.replace( app, Saves.store( app ).inspect( file ) ) }
		assertEquals( listOf( "Leaf" ), characters() )
	}

	/** An update the save can't follow is not a dead end: backups and imports are offered as for a damaged one. */
	@Test fun aSaveThatCanNotBeBroughtUpToDateIsNoDeadEnd() {
		save( "Leaf" )
		SaveDb.open( app ).use { it.execSQL( "DROP TABLE guild" ); it.execSQL( "CREATE VIEW guild AS SELECT 1" ) }
		installed()
		shadowOf( app.packageManager ).getInternalMutablePackageInfo( app.packageName ).lastUpdateTime = 1
		start()
		waitFor( "Your save is damaged" )
		waitFor( "Import a save" )
		assertFalse( startedServers() )
		assertEquals( listOf( "Leaf" ), characters() )
	}

	/** The app can be killed right after another save took the place of this one: the game must still get in. */
	@Test fun anImportCutShortStillLogsIn() {
		save( "Fern" )
		Account.setName( app, "someone" )
		val file = Saves.store( app ).export( File( folder.root, "fern.zip" ) ) { BackupInfo( Date(), "0.4.0", 1, "renewal", it, emptyMap() ) }
		save( "Leaf" )
		installed()
		Saves.store( app ).let { it.replace( it.inspect( file ) ) }
		assertEquals( "player", Account.name( app ) )
		start()
		until( "servers started" ) { startedServers() }
		assertEquals( listOf( "Fern" ), characters() )
		assertEquals( "someone", Account.name( app ) )
	}

	@Test fun aNewSaveHasTheAccountTheAppLogsInWith() {
		save( "Leaf" )
		installed()
		SaveDb.file( app ).parentFile!!.deleteRecursively()
		start()
		until( "servers started" ) { startedServers() }
		assertNotNull( "an account for ${Account.name( app )}", Account.id( app ) )
	}

	@Test fun playWhileTheServersStopStartsThemAgain() {
		save( "Leaf" )
		installed()
		start()
		waitFor( "CHARACTERS" )
		while( shadowOf( app ).nextStartedService != null ) continue
		val setter = ServerService.Companion::class.java.getDeclaredMethod( "setStatus", ServerStatus::class.java ).apply { isAccessible = true }
		fun set( status: ServerStatus ) = setter.invoke( ServerService.Companion, status )
		try {
			set( ServerStatus.Stopping ) // from the notification
			MainActivity::class.java.getDeclaredMethod( "play", Int::class.java, AtomicBoolean::class.java ).apply { isAccessible = true }.invoke( activity!!.get(), 1, null )
			assertTrue( "asked for the servers", startedServers() )
			set( ServerStatus.Stopped ) // the end of the last run, a moment before the next
			Thread.sleep( 300 )
			set( ServerStatus.Starting( "login-server", 1, 4 ) )
			Thread.sleep( 300 )
			waitFor( "LOADING" ) // still waiting: not "did not start"
		} finally {
			set( ServerStatus.Failed( "char-server", ServerStatus.Reason.KEEPS_STOPPING, 6121 ) ) // ends its thread
			waitFor( "keeps stopping" )
			set( ServerStatus.Stopped )
		}
	}

	/** Android refuses a service to an app that went to the background: while the servers were stopping, say. */
	@Test fun leavingWhileTheServersRestartIsNoCrash() {
		save( "Leaf" )
		installed()
		start()
		waitFor( "CHARACTERS" )
		val crashes = CopyOnWriteArrayList<Throwable>()
		val before = Thread.getDefaultUncaughtExceptionHandler()
		Thread.setDefaultUncaughtExceptionHandler { _, error -> crashes += error }
		try {
			BackgroundContext.refuses = true
			MainActivity::class.java.getDeclaredMethod( "restartServers", Int::class.java ).apply { isAccessible = true }.invoke( activity!!.get(), 0 )
			Robolectric.buildService( ServerService::class.java, Intent( ServerService.ACTION_STOP ) ).create().startCommand( 0, 1 )
			waitFor( "Continue" )
			BackgroundContext.refuses = false
			while( shadowOf( app ).nextStartedService != null ) continue
			activity!!.pause().resume()
			until( "servers started" ) { startedServers() }
			waitFor( "CHARACTERS" )
		} finally {
			BackgroundContext.refuses = false
			Thread.setDefaultUncaughtExceptionHandler( before )
		}
		assertEquals( emptyList<Throwable>(), crashes.toList() )
	}

	@Test fun importingReplacesTheSaveAndBacksUpTheOldOne() {
		save( "Fern" )
		val file = Saves.store( app ).export( File( folder.root, "fern.zip" ) ) { BackupInfo( Date(), "0.4.0", 1, "renewal", it, emptyMap() ) }
		save( "Leaf" )
		installed()
		GameSession.played( app, 150000 )
		Saves.replace( app, Saves.store( app ).inspect( file ) )
		assertEquals( listOf( "Fern" ), characters() )
		assertEquals( 0, GameSession.character( app ) )
		val backup = backups.single { it.name.endsWith( "-import.zip" ) }
		assertEquals( "Leaf (Archer 34)", BackupFile.info( backup ).heroes() )
	}
}
