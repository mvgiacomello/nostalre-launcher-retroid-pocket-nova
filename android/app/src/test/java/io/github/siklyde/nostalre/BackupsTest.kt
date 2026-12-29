package io.github.siklyde.nostalre

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.util.Date
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class BackupsTest {
	@get:Rule val folder = TemporaryFolder()

	private fun session( day: Int, hour: Int ) = "nostalre-202612%02d-%02d0000-session.zip".format( day, hour )

	private val picked = ServerSettings.defaults.with( ServerSettings.BASE_EXP, 5 ).with( ServerSettings.AI, false ).with( ServerSettings.MAX_AI, 50 )

	private val info = BackupInfo( Date( 1_800_000_000_000 ), "0.4.0", 1, "renewal", listOf( BackupInfo.Hero( "Leaf", "Archer", 34 ) ),
		ServerSettings.toMap( picked ) )

	private fun database( text: String = "not really a database" ) = folder.newFile().apply { writeText( text ) }

	@Test fun namesSortByTimeAndAreRecognised() {
		val name = Backups.name( Date( 1_800_000_000_000 ), Backups.Reason.UPDATE )
		assertTrue( name, Regex( """nostalre-\d{8}-\d{6}-update\.zip""" ).matches( name ) )
		File( folder.root, name ).writeText( "" )
		File( folder.root, "my own copy.zip" ).writeText( "" )
		File( folder.root, "$name.part" ).writeText( "" )
		assertEquals( listOf( name ), Backups.list( folder.root ).map { it.name } )
	}

	@Test fun aLongDayDoesNotPushOutTheDaysBefore() {
		val names = ( 0..23 ).map { session( 9, it ) } + ( 1..8 ).map { session( it, 12 ) }
		val kept = names - Backups.expired( names ).toSet()
		assertEquals( ( 18..23 ).map { session( 9, it ) } + ( 3..8 ).map { session( it, 12 ) }, kept )
	}

	@Test fun backupsBeforeUpdatesAndImportsStayLonger() {
		val update = "nostalre-20260101-000000-update.zip"
		val import = "nostalre-20260102-000000-import.zip"
		val names = ( 1..20 ).map { session( it, 12 ) } + update + import
		val expired = Backups.expired( names )
		assertFalse( update in expired )
		assertFalse( import in expired )
		assertTrue( session( 1, 12 ) in expired )
	}

	@Test fun neverTouchesFilesItDidNotName() {
		assertEquals( emptyList<String>(), Backups.expired( List( 40 ) { "mine-$it.zip" } ) )
	}

	@Test fun eachAppHasItsOwnFolder() {
		assertEquals( "nostalRE Nova", Saves.folder( "com.nostalre.nova" ) )
		assertEquals( "nostalRE Nova test", Saves.folder( "com.nostalre.nova.test" ) )
		val ids = listOf( "com.nostalre.nova", "com.nostalre.nova.test", "com.nostalre.nova.a.b", "a.b", "com.nostalre.novatest", "io.github.siklyde.nostalre" )
		assertEquals( ids.size, ids.map { Saves.folder( it ).lowercase() }.toSet().size )
		// a folder in the shared storage, not a path to somewhere else
		assertTrue( ids.none { '/' in Saves.folder( it ) } )
	}

	@Test fun whatIsWrittenReadsBack() {
		val file = File( folder.root, "a.zip" )
		val database = database()
		BackupFile.write( file, database, info )
		val dest = File( folder.root, "out.db" )
		val read = BackupFile.unpack( file, dest )!!
		assertEquals( database.readText(), dest.readText() )
		assertEquals( info.created, read.created )
		assertEquals( "Leaf (Archer 34)", read.heroes() )
		assertEquals( picked, ServerSettings.read( read.picks ) )
		assertEquals( BackupFile.sha256( database ), BackupFile.checksum( file ) )
	}

	@Test fun aFailedWriteLeavesTheOldFileAndNoHalfOne() {
		val file = File( folder.root, "a.zip" )
		BackupFile.write( file, database( "old" ), info )
		assertThrows( IOException::class.java ) { BackupFile.write( file, File( folder.root, "missing" ), info ) }
		assertFalse( File( file.path + ".part" ).exists() )
		val dest = File( folder.root, "out.db" )
		BackupFile.unpack( file, dest )
		assertEquals( "old", dest.readText() )
	}

	@Test fun aBareDatabaseIsTakenAsItIs() {
		val file = database( "SQLite format 3\u0000 and so on" )
		val dest = File( folder.root, "out.db" )
		assertNull( BackupFile.unpack( file, dest ) )
		assertEquals( file.readText(), dest.readText() )
	}

	private fun zip( json: String, database: String ) = folder.newFile().apply {
		ZipOutputStream( outputStream() ).use { zip ->
			zip.putNextEntry( ZipEntry( "save.json" ) )
			zip.write( json.toByteArray() )
			zip.putNextEntry( ZipEntry( "ragnarok.db" ) )
			zip.write( database.toByteArray() )
		}
	}

	private fun refusal( file: File ) = assertThrows( IOException::class.java ) { BackupFile.unpack( file, File( folder.root, "out.db" ) ) }.message!!

	@Test fun otherFilesAreRefusedWithAReason() {
		assertTrue( refusal( database( "a picture" ) ).contains( "not a nostalRE save" ) )
		assertTrue( refusal( database( "" ) ).contains( "not a nostalRE save" ) )
		assertTrue( refusal( zip( info.toJson( "0000" ).toString(), "changed" ) ).contains( "damaged" ) )
		assertTrue( refusal( zip( info.toJson( "0000" ).put( "format", 2 ).toString(), "x" ) ).contains( "newer version" ) )
	}
}
