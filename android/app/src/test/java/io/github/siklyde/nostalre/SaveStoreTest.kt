package io.github.siklyde.nostalre

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import android.database.sqlite.SQLiteDatabase
import java.io.File
import java.io.RandomAccessFile
import java.util.Date

/** On Android's real SQLite (Robolectric's native one). */
@RunWith( RobolectricTestRunner::class )
class SaveStoreTest {
	@get:Rule val folder = TemporaryFolder()

	private lateinit var db: File
	private lateinit var backups: File
	private lateinit var store: SaveStore
	private var free = Long.MAX_VALUE
	private var clock = 1_800_000_000_000

	private val schema = listOf(
		"CREATE TABLE `login` (\n  `account_id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,\n  `userid` TEXT NOT NULL default ''\n)",
		"CREATE TABLE `char` (\n  `char_id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,\n  `char_num` INTEGER NOT NULL default '0',\n" +
			"  `name` TEXT COLLATE NOCASE NOT NULL DEFAULT '' CHECK (length(`name`) <= 30),\n  `class` INTEGER NOT NULL default '0',\n" +
			"  `base_level` INTEGER NOT NULL default '1',\n  `last_login` TEXT DEFAULT NULL,\n  `delete_date` INTEGER NOT NULL DEFAULT '0',\n  UNIQUE (`name`)\n)",
		"CREATE TABLE `inventory` (\n  `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,\n  `char_id` INTEGER NOT NULL default '0'\n)",
	)

	private fun create( file: File, sql: List<String> = schema ) {
		file.parentFile!!.mkdirs()
		SQLiteDatabase.openOrCreateDatabase( file, null ).use { db -> sql.forEach { db.execSQL( it ) } }
	}

	private fun add( name: String, file: File = db ) = SaveDb.open( file ).use { it.execSQL( "INSERT INTO `char` (name, class) VALUES (?, 3)", arrayOf( name ) ) }

	private fun names( store: SaveStore = this.store ) = store.heroes().map { it.name }

	private val info = { heroes: List<BackupInfo.Hero> -> BackupInfo( Date( clock ).also { clock += 1000 }, "0.4.0", SaveSchema.VERSION, "renewal", heroes, emptyMap() ) }

	private fun snapshot( reason: Backups.Reason = Backups.Reason.SESSION ) = store.snapshot( backups, reason, info )

	@Before fun aWorldWithOneCharacter() {
		db = File( folder.root, "save/ragnarok.db" )
		backups = File( folder.root, "shared/saves" )
		create( db )
		store = SaveStore( db, File( folder.root, "work" ), freeSpace = { free } )
		add( "Leaf" )
	}

	/** Bytes in the middle of the file overwritten, as a dying card does. */
	private fun damage( file: File ) = RandomAccessFile( file, "rw" ).use {
		it.seek( 4096 )
		it.write( ByteArray( ( file.length() - 4096 ).toInt() ) { 0x5a } )
	}

	@Test fun aHealthySaveIsOk() {
		assertTrue( store.check() === SaveStore.Health.Ok )
		db.delete()
		assertTrue( store.check() === SaveStore.Health.Missing )
	}

	/** Android's default handling of a damaged database is to delete it: the characters with it. */
	@Test fun aDamagedSaveIsReportedAndLeftAsItIs() {
		damage( db )
		val before = db.readBytes()
		assertTrue( store.check() is SaveStore.Health.Damaged )
		assertArrayEquals( before, db.readBytes() )
		db.writeText( "not a database at all, just some text that is long enough to have a header's worth of bytes in it" )
		assertTrue( store.check() is SaveStore.Health.Damaged )
		assertTrue( db.exists() )
	}

	@Test fun aDatabaseWithoutTheServersTablesIsNoSave() {
		db.delete()
		create( db, schema.take( 1 ) )
		assertTrue( ( store.check() as SaveStore.Health.Damaged ).why.contains( "char, inventory" ) )
	}

	@Test fun aSaveOfANewerAppIsRefused() {
		SaveDb.open( db ).use { it.version = SaveSchema.VERSION + 1 }
		assertEquals( SaveSchema.VERSION + 1, ( store.check() as SaveStore.Health.Newer ).version )
		val copy = File( folder.root, "copy.db" ).also { db.copyTo( it ) }
		val error = assertThrows( SaveException::class.java ) { store.inspect( copy ) }
		assertTrue( error.message!!, error.message!!.contains( "newer version" ) )
	}

	/** The server's connection stays open and its last commits are only in the write-ahead log: a file copy lacks them. */
	@Test fun aBackupWhileTheServersWriteHasWhatTheyCommitted() {
		SaveDb.open( db ).use { server ->
			server.rawQuery( "PRAGMA wal_autocheckpoint = 0", null ).use { it.moveToFirst() }
			server.execSQL( "INSERT INTO `char` (name) VALUES ('Moss')" )
			assertTrue( File( db.path + "-wal" ).length() > 0 )
			val backup = snapshot()!!
			assertEquals( setOf( "Leaf", "Moss" ), store.inspect( backup ).heroes.map { it.name }.toSet() )
		}
	}

	@Test fun anUnchangedSaveIsNotBackedUpTwiceButBeforeAnUpdateItIs() {
		assertTrue( snapshot()!!.isFile )
		assertNull( snapshot() )
		assertTrue( snapshot( Backups.Reason.UPDATE )!!.isFile )
		add( "Moss" )
		assertTrue( snapshot()!!.isFile )
	}

	@Test fun anEmptyWorldDoesNotPushOutBackups() {
		SaveDb.open( db ).use { it.execSQL( "DELETE FROM `char`" ) }
		assertNull( snapshot() )
		assertFalse( backups.exists() )
	}

	/** A device whose battery ran empty may start in 1970: what it backs up then is not the oldest there is. */
	@Test fun aBackupIsKeptAlsoWithTheClockSetBack() {
		backups.mkdirs()
		for( day in 1..20 )
			File( backups, "nostalre-202701%02d-120000-session.zip".format( day ) ).writeText( "" )
		clock = 0
		assertTrue( snapshot()!!.isFile )
	}

	@Test fun aDamagedSaveIsNeverBackedUpOverTheGoodOnes() {
		val good = snapshot()!!
		// damage that leaves the characters readable: an index that no longer matches its table
		SaveDb.open( db ).use {
			it.execSQL( "CREATE INDEX char_class ON `char` (class)" )
			it.execSQL( "PRAGMA writable_schema = ON" )
			it.execSQL( "UPDATE sqlite_master SET sql = 'CREATE INDEX char_class ON `char` (base_level)' WHERE name = 'char_class'" )
		}
		runCatching { snapshot() }
		assertEquals( listOf( "Leaf" ), store.inspect( good ).heroes.map { it.name } )
		damage( db )
		assertThrows( Exception::class.java ) { snapshot() }
		assertTrue( good.exists() )
		assertTrue( Backups.list( backups ).all { runCatching { store.inspect( it ) }.isSuccess } )
	}

	@Test fun withoutRoomNothingIsWrittenAndItSaysSo() {
		free = SaveStore.SPARE
		val error = assertThrows( SaveException::class.java ) { snapshot() }
		assertTrue( error.message!!, error.message!!.contains( "free storage" ) )
		assertFalse( backups.exists() )
		assertEquals( 0, File( folder.root, "work" ).list()!!.size )
	}

	@Test fun exportAndImportBringBackTheOldState() {
		val file = store.export( File( folder.root, "mine.zip" ), info )
		add( "Moss" )
		store.replace( store.inspect( file ) )
		assertEquals( listOf( "Leaf" ), names() )
		assertTrue( store.check() === SaveStore.Health.Ok )
		// the replaced one is still there
		assertEquals( setOf( "Leaf", "Moss" ), names( SaveStore( File( store.replaced, "ragnarok.db" ), folder.newFolder() ) ).toSet() )
	}

	/** The old write-ahead log played into the new database would mix the two saves. */
	@Test fun theOldWriteAheadLogGoesWithTheOldSave() {
		val file = store.export( File( folder.root, "mine.zip" ), info )
		File( db.path + "-wal" ).writeText( "old" )
		File( db.path + "-shm" ).writeText( "old" )
		// not through check(), which would clean them up itself
		store.replace( store.inspect( file ) )
		assertFalse( File( db.path + "-wal" ).exists() )
		assertEquals( "old", File( store.replaced, "ragnarok.db-wal" ).readText() )
	}

	@Test fun aReplaceCutShortIsFinishedAtTheNextStart() {
		val other = File( folder.root, "other/ragnarok.db" )
		create( other )
		add( "Fern", other )
		for( moved in listOf( false, true ) ) {
			db.parentFile!!.deleteRecursively()
			create( db )
			add( "Leaf" )
			other.copyTo( File( db.path + ".new" ) )
			// the device died after the old database was moved, its log still in place
			if( moved ) {
				store.replaced.mkdirs()
				db.renameTo( File( store.replaced, db.name ) )
				File( db.path + "-wal" ).writeText( "old" )
			}
			assertTrue( store.check() === SaveStore.Health.Ok )
			assertEquals( listOf( "Fern" ), names() )
			assertEquals( listOf( "Leaf" ), names( SaveStore( File( store.replaced, db.name ).also { File( it.path + "-wal" ).delete() }, folder.newFolder() ) ) )
		}
	}

	@Test fun aReplaceWithoutRoomLeavesTheSave() {
		val candidate = store.inspect( store.export( File( folder.root, "mine.zip" ), info ) )
		add( "Moss" )
		free = 0
		assertThrows( SaveException::class.java ) { store.replace( candidate ) }
		assertEquals( setOf( "Leaf", "Moss" ), names().toSet() )
	}

	@Test fun aBareDatabaseOfAnotherInstallCanBeImported() {
		val old = File( folder.root, "old.db" )
		create( old )
		add( "Fern", old )
		assertEquals( listOf( "Fern" ), store.inspect( old ).heroes.map { it.name } )
	}

	@Test fun aClassicSaveDoesNotGoIntoTheRenewalWorld() {
		val file = File( folder.root, "classic.zip" )
		store.export( file ) { heroes -> BackupInfo( Date(), "0.4.0", 1, "classic", heroes, emptyMap() ) }
		val error = assertThrows( SaveException::class.java ) { store.inspect( file ) }
		assertTrue( error.message!!, error.message!!.contains( "classic" ) )
	}

	@Test fun anUpdateAddsWhatTheServersNeedAndKeepsTheRest() {
		val fresh = File( folder.root, "fresh.db" )
		create( fresh, schema.map { it.replace( "  `class` INTEGER", "  `companion` INTEGER NOT NULL default '7' CHECK (`companion` >= 0),\n  `class` INTEGER" ) } +
			"CREATE TABLE `companions` (\n  `id` INTEGER PRIMARY KEY\n)" + "CREATE INDEX `char_companion` ON `char` (`companion`)" )
		repeat( 2 ) { store.upgrade( fresh ) } // the second time there is nothing to do
		SaveDb.open( db ).use { db ->
			db.rawQuery( "SELECT name, companion FROM `char`", null ).use {
				assertTrue( it.moveToFirst() )
				assertEquals( "Leaf", it.getString( 0 ) )
				assertEquals( 7, it.getInt( 1 ) )
			}
			db.rawQuery( "SELECT count(*) FROM sqlite_master WHERE name IN ('companions', 'char_companion')", null ).use { it.moveToFirst(); assertEquals( 2, it.getInt( 0 ) ) }
			assertEquals( SaveSchema.VERSION, SaveSchema.version( db ) )
		}
		assertTrue( store.check() === SaveStore.Health.Ok )
	}

	@Test fun anUpdateThatCannotBeDoneChangesNothing() {
		val fresh = File( folder.root, "fresh.db" )
		// SQLite can't add a column that must have a value and has no default
		create( fresh, schema.map { it.replace( "  `class` INTEGER", "  `must` INTEGER NOT NULL,\n  `class` INTEGER" ) } + "CREATE TABLE `aaa` (\n  `id` INTEGER\n)" )
		assertThrows( Exception::class.java ) { store.upgrade( fresh ) }
		SaveDb.open( db ).use { db ->
			assertEquals( 0, SaveSchema.version( db ) )
			db.rawQuery( "SELECT count(*) FROM sqlite_master WHERE name = 'aaa'", null ).use { it.moveToFirst(); assertEquals( 0, it.getInt( 0 ) ) }
		}
		assertEquals( listOf( "Leaf" ), names() )
	}
}
