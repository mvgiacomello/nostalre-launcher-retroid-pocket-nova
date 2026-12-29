package io.github.siklyde.nostalre

import android.app.ApplicationExitInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Date

class ExitRecordsTest {
	@get:Rule val folder = TemporaryFolder()

	private fun log( text: String ) = File( folder.root, "map-server.log" ).apply { writeText( text ) }

	@Test fun aCrashOutlivesTheLogsOfLaterRuns() {
		val records = ExitRecords( File( folder.root, "exits" ) )
		records.add( "map-server", Date( 1000 ), listOf( "Ended with" to "signal 11 (SIGSEGV)" ), listOf( log( "the crash" ) ) )
		repeat( 3 ) { log( "run $it" ) }
		val sections = records.sections()
		assertTrue( sections[0].second!!.contains( "Ended with: signal 11 (SIGSEGV)" ) )
		assertEquals( "the crash", sections[1].second )
	}

	@Test fun onlyTheNewestAreKeptAndOnlyTheEndOfALog() {
		val dir = File( folder.root, "exits" )
		val records = ExitRecords( dir )
		log( "x".repeat( ExitRecords.LOG_BYTES * 2 ) + "end" )
		for( i in 1..ExitRecords.KEEP + 4 )
			records.add( "server-$i", Date( i * 1000L ), emptyList(), listOf( File( folder.root, "map-server.log" ) ) )
		assertEquals( ExitRecords.KEEP, dir.list()!!.size )
		val sections = records.sections()
		assertTrue( "newest first", sections[1].first.endsWith( "server-${ExitRecords.KEEP + 4}" ) )
		assertEquals( ExitRecords.LOG_BYTES, sections[1].second!!.length )
		assertTrue( sections[1].second!!.endsWith( "end" ) )
	}

	@Test fun leavingTheGameIsNoCrash() {
		assertFalse( AppExits.abnormal( ApplicationExitInfo.REASON_EXIT_SELF, 0 ) )
		assertFalse( AppExits.abnormal( ApplicationExitInfo.REASON_USER_REQUESTED, 0 ) )
		assertTrue( AppExits.abnormal( ApplicationExitInfo.REASON_EXIT_SELF, 101 ) )
		assertTrue( AppExits.abnormal( ApplicationExitInfo.REASON_CRASH_NATIVE, 6 ) )
		assertTrue( AppExits.abnormal( ApplicationExitInfo.REASON_LOW_MEMORY, 0 ) )
	}
}
