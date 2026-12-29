package io.github.siklyde.nostalre

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.security.MessageDigest

class SaveSchemaTest {
	/**
	 * The tables and columns of the servers' schema the current [SaveSchema.VERSION] stands for. When this fails the
	 * schema changed: raise VERSION, so that older apps refuse the newer saves, then put the new checksum here. New
	 * tables, columns and indexes reach existing saves by themselves (SaveSchema.upgrade); anything else needs code there.
	 */
	@Test fun theVersionStandsForThisSchema() {
		val sql = File( "../../server/sql-files" )
		val tables = listOf( "main.sql", "logs.sql", "web.sql" ).flatMap { name ->
			Regex( """CREATE TABLE (?:IF NOT EXISTS )?`(\w+)` \((.*?)\n\)""", RegexOption.DOT_MATCHES_ALL ).findAll( File( sql, name ).readText().replace( "\r", "" ) )
				.map { table -> "${table.groupValues[1]}(${SaveSchema.columns( table.groupValues[2] ).keys.sorted().joinToString( "," )})" }
		}.sorted()
		assertEquals( "parsed tables", 70, tables.size )
		val checksum = MessageDigest.getInstance( "SHA-256" ).digest( tables.joinToString( "\n" ).toByteArray() ).joinToString( "" ) { "%02x".format( it ) }
		assertEquals( 1, SaveSchema.VERSION )
		assertEquals( "a4fcb346598426c6", checksum.take( 16 ) )
	}

	@Test fun columnsAreReadWithTheirWholeDefinition() {
		val columns = SaveSchema.columns( "CREATE TABLE `char` (\n  `name` TEXT NOT NULL DEFAULT '' CHECK (length(`name`) <= 30),\n  `sex` TEXT CHECK (`sex` IN ('M','F')),\n  UNIQUE (`name`)\n)" )
		assertEquals( setOf( "name", "sex" ), columns.keys )
		assertEquals( "`sex` TEXT CHECK (`sex` IN ('M','F'))", columns["sex"] )
	}
}
