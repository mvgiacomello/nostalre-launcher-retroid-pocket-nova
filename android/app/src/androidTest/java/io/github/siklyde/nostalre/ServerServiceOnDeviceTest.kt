package io.github.siklyde.nostalre

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.DeflaterOutputStream

/**
 * The service with the APK's own servers, from start to stop. For an emulator or a device where the app has not been
 * used: it needs the app's ports and save, so with a save there already it is skipped rather than risk that.
 */
@RunWith( AndroidJUnit4::class )
class ServerServiceOnDeviceTest {
	private val context = InstrumentationRegistry.getInstrumentation().targetContext
	private val paths = Paths( context )
	private val game = File( context.cacheDir, "service-test" )
	private var mine = false

	@Before fun aNewInstall() {
		assumeFalse( "the app has a save here", SaveDb.file( context ).exists() )
		assumeTrue( "no servers in this APK", File( paths.bin, "libmapserver.so" ).isFile )
		mine = true
		Installer.createSave( context )
		Installer.run( context )
		Account.setName( context, "tester" )
		emptyArchive( File( game.apply { mkdirs() }, "data.grf" ) )
	}

	@After fun clean() {
		if( !mine )
			return
		ServerService.stop( context )
		ServerService.awaitStopped()
		SaveDb.file( context ).parentFile!!.deleteRecursively()
		paths.logs.deleteRecursively()
		Account.forget( context )
		game.deleteRecursively()
	}

	/** A GRF (0x200) with no files in it: enough for grf-server to serve. */
	private fun emptyArchive( file: File ) {
		val table = ByteArrayOutputStream().also { DeflaterOutputStream( it ).close() }.toByteArray()
		file.writeBytes( ByteBuffer.allocate( 46 + 8 + table.size ).order( ByteOrder.LITTLE_ENDIAN )
			.put( "Master of Magic".toByteArray() ).position( 30 ).let { it as ByteBuffer }
			.putInt( 0 ).putInt( 0 ).putInt( 7 ).putInt( 0x200 ).putInt( table.size ).putInt( 0 ).put( table ).array() )
	}

	private fun awaitRunning() {
		val deadline = System.currentTimeMillis() + 180_000
		while( ServerService.status !== ServerStatus.Running ) {
			assertTrue( "not running: ${ServerService.status}", System.currentTimeMillis() < deadline )
			Thread.sleep( 100 )
		}
	}

	private fun log( name: String ) = File( paths.logs, "$name.log" ).readText()

	@Test fun theMapServerSavesBeforeTheCharServerStops() {
		ServerService.start( context, game )
		awaitRunning()
		ServerService.stop( context )
		assertTrue( ServerService.awaitStopped() )
		assertTrue( ServerService.STOP_ORDER.none { ServerService.portOpen( ServerService.specs( emptyList() ).first { spec -> spec.name == it }.port ) } )
		assertTrue( "the map server ended by itself", "Finished." in log( "map-server" ) )
		val char = log( "char-server" )
		assertTrue( char, char.lastIndexOf( "has disconnected" ) in 0 until char.lastIndexOf( "Shutting down" ) )
		assertTrue( Saves.store( context ).check() === SaveStore.Health.Ok )
	}

	@Test fun aStartWhileStoppingWaitsForTheStop() {
		ServerService.start( context, game )
		awaitRunning()
		ServerService.stop( context )
		while( ServerService.status === ServerStatus.Running )
			Thread.sleep( 5 )
		ServerService.start( context, game )
		awaitRunning()
		assertEquals( 0, AppExits.records( context ).sections().drop( 1 ).size )
	}
}
