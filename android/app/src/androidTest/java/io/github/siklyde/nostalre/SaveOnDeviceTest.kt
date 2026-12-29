package io.github.siklyde.nostalre

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.Date

/**
 * [SaveStore] on the device's own SQLite and file system, with the servers' real database, in a folder of its own: the
 * app's save is not touched. Its cases in detail are in the unit tests (SaveStoreTest).
 */
@RunWith( AndroidJUnit4::class )
class SaveOnDeviceTest {
	private val context = InstrumentationRegistry.getInstrumentation().targetContext
	private val folder = File( context.cacheDir, "save-test" )
	private val db = File( folder, "save/ragnarok.db" )
	private val store = SaveStore( db, File( folder, "work" ) )
	private val info = { heroes: List<BackupInfo.Hero> -> BackupInfo( Date(), "test", SaveSchema.VERSION, "renewal", heroes, emptyMap() ) }

	@Before fun aWorldWithOneCharacter() {
		folder.deleteRecursively()
		db.parentFile!!.mkdirs()
		context.assets.open( "ragnarok.db" ).use { input -> db.outputStream().use { input.copyTo( it ) } }
		add( "Leaf" )
	}

	@After fun clean() {
		folder.deleteRecursively()
	}

	private fun add( name: String ) = SaveDb.open( db ).use { it.execSQL( "INSERT INTO `char` (name) VALUES (?)", arrayOf( name ) ) }

	@Test fun aSnapshotHasWhatIsOnlyInTheWriteAheadLog() {
		SaveDb.open( db ).use { server ->
			server.execSQL( "INSERT INTO `char` (name) VALUES ('Moss')" )
			assertTrue( File( db.path + "-wal" ).length() > 0 )
			val backup = store.snapshot( File( folder, "backups" ), Backups.Reason.SESSION, info )!!
			assertEquals( setOf( "Leaf", "Moss" ), store.inspect( backup ).heroes.map { it.name }.toSet() )
		}
	}

	@Test fun anExportComesBack() {
		val file = store.export( File( folder, "mine.zip" ), info )
		add( "Moss" )
		store.replace( store.inspect( file ) )
		assertTrue( store.check() === SaveStore.Health.Ok )
		assertEquals( listOf( "Leaf" ), store.heroes().map { it.name } )
	}

	@Test fun aDamagedSaveIsNotDeleted() {
		db.writeBytes( db.readBytes().also { it.fill( 0x5a, 4096 ) } )
		val damaged = db.readBytes()
		assertTrue( store.check() is SaveStore.Health.Damaged )
		assertArrayEquals( damaged, db.readBytes() )
	}
}
