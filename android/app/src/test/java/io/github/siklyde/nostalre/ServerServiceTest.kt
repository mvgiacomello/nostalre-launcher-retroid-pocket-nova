package io.github.siklyde.nostalre

import android.app.Application
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowEnvironment
import org.robolectric.shadows.ShadowLooper
import java.io.File

/** The service's own part: how starts and stops that come at the same time go together. The servers are programs that wait. */
@RunWith( RobolectricTestRunner::class )
@Config( shadows = [AllFilesEnvironment::class] )
class ServerServiceTest {
	@get:Rule val folder = TemporaryFolder()

	private val app: Application = RuntimeEnvironment.getApplication()
	private val service = Robolectric.buildService( ServerService::class.java )
	private val started get() = File( folder.root, "started" ).takeIf { it.isFile }?.readLines().orEmpty().size

	@Before fun programsThatWait() {
		assumeTrue( "the login port is in use", !ServerService.portOpen( 6900 ) )
		val lib = folder.newFolder( "lib" )
		File( lib, "libloginserver.so" ).apply {
			writeText( "#!/bin/sh\necho x >> '${folder.root}/started'\ntrap 'sleep 0.3; exit 0' TERM\nwhile :; do sleep 0.05; done\n" )
			setExecutable( true )
		}
		app.applicationInfo.nativeLibraryDir = lib.path
		Paths( app ).server.mkdirs()
		File( folder.newFolder( "game" ), "data.grf" ).writeText( "" )
		service.create()
	}

	@After fun close() {
		send( Intent( ServerService.ACTION_STOP ) )
		until( "stopped" ) { !ServerService.status.alive }
	}

	private fun send( intent: Intent ) = service.get().onStartCommand( intent, 0, 1 )

	private fun start() = send( Intent().putExtra( ServerService.EXTRA_GAME_DIR, File( folder.root, "game" ).path ) )

	private fun until( what: String, condition: () -> Boolean ) {
		val deadline = System.nanoTime() + 20_000_000_000
		while( !condition() ) {
			assertTrue( "$what; ${ServerService.status}", System.nanoTime() < deadline )
			ShadowLooper.idleMainLooper()
			Thread.sleep( 5 )
		}
	}

	/** Play looks at the status right after it asked for a start: "stopped" there reads as a start that failed. */
	@Test fun theyAreStartingFromTheMomentTheStartIsTaken() {
		start()
		assertTrue( "${ServerService.status}", ServerService.status.alive )
	}

	@Test fun aStartWhileTheyStopFollowsTheStop() {
		start()
		until( "the login server runs" ) { started == 1 }
		send( Intent( ServerService.ACTION_STOP ) )
		start()
		until( "it runs again" ) { started == 2 }
		assertTrue( ServerService.status.alive )
	}

	/** The Nova's launcher ends the app when it is swiped away: that session had no backup, and the next one none of it. */
	@Test fun whatAKilledRunLeftIsBackedUpBeforeTheServersStart() {
		assumeTrue( "the APK's assets are not staged", runCatching { app.assets.open( "ragnarok.db" ).close() }.isSuccess )
		ShadowEnvironment.setExternalStorageDirectory( folder.newFolder( "shared" ).toPath() )
		val save = File( World.RENEWAL.saveDir( app ), "ragnarok.db" ).apply { parentFile!!.mkdirs() }
		save.outputStream().use { out -> app.assets.open( "ragnarok.db" ).use { it.copyTo( out ) } }
		SQLiteDatabase.openDatabase( save.path, null, SQLiteDatabase.OPEN_READWRITE ).use { it.execSQL( "INSERT INTO `char` (name, class) VALUES ('Leaf', 3)" ) }
		start()
		until( "the login server runs" ) { started == 1 }
		assertNull( Saves.lastBackup( app ).second )
		val backup = Backups.list( Saves.backups( app, World.RENEWAL ) ).single()
		assertEquals( listOf( "Leaf" ), BackupFile.info( backup ).characters.map { it.name } )
	}
}
