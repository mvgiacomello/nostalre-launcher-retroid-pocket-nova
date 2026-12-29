package io.github.siklyde.nostalre

import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteDiskIOException
import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteFullException
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/** Why a save could not be read, kept or put back, in words for the player. */
class SaveException( message: String, cause: Throwable? = null ) : IOException( message, cause )

/** The save's schema version, and bringing an older save up to the servers' schema. */
object SaveSchema {
	/**
	 * Stamped into the save (user_version; 0: from before the stamp). Raise it when server/sql-files changes: an older
	 * app then refuses the save instead of running servers that don't know it (SaveSchemaTest tells when).
	 */
	const val VERSION = 1

	fun version( db: SQLiteDatabase ): Int = db.rawQuery( "PRAGMA user_version", null ).use { it.moveToFirst(); it.getInt( 0 ) }

	private fun objects( db: SQLiteDatabase, type: String ): Map<String, String> =
		db.rawQuery( "SELECT name, sql FROM sqlite_master WHERE type = ? AND sql IS NOT NULL AND name NOT LIKE 'sqlite_%'", arrayOf( type ) ).use { c ->
			buildMap { while( c.moveToNext() ) put( c.getString( 0 ), c.getString( 1 ) ) }
		}

	/** The columns of a CREATE TABLE as tools/mysql2sqlite.py writes them (one a line, the name in backquotes): name to definition. */
	fun columns( sql: String ): Map<String, String> = sql.lines().map { it.trim().removeSuffix( "," ) }.filter { it.startsWith( "`" ) }
		.associateBy { it.substring( 1 ).substringBefore( '`' ) }

	/**
	 * Adds the tables, columns and indexes that [fresh], the app's own empty database, has and [db] lacks, and stamps
	 * it: all or nothing. Nothing is ever removed or changed; what can't be added so throws.
	 */
	fun upgrade( db: SQLiteDatabase, fresh: SQLiteDatabase ) {
		val tables = objects( db, "table" ).keys
		val indexes = objects( db, "index" )
		db.beginTransaction()
		try {
			for( ( name, sql ) in objects( fresh, "table" ) ) {
				if( name !in tables ) {
					db.execSQL( sql )
					continue
				}
				// asked, not read from its SQL: a column added before stands there on the last one's line
				val has = db.rawQuery( "SELECT name FROM pragma_table_info(?)", arrayOf( name ) ).use { c -> buildSet { while( c.moveToNext() ) add( c.getString( 0 ) ) } }
				for( ( column, definition ) in columns( sql ) )
					if( column !in has )
						db.execSQL( "ALTER TABLE `$name` ADD COLUMN $definition" )
			}
			for( ( name, sql ) in objects( fresh, "index" ) )
				if( name !in indexes )
					db.execSQL( sql )
			db.version = VERSION
			db.setTransactionSuccessful()
		} finally {
			db.endTransaction()
		}
	}
}

/**
 * One world's save: the servers' database [db]. Copies are SQLite's own (VACUUM INTO): the file alone lacks what is
 * still in its write-ahead log, and may be caught half written. [work] is a private folder for files in the making.
 * Nothing here runs twice at a time.
 */
class SaveStore(
	private val db: File,
	private val work: File,
	private val era: String = World.RENEWAL.era,
	private val freeSpace: ( File ) -> Long = { it.usableSpace },
) {
	sealed interface Health {
		object Ok : Health
		/** No save yet, or it was deleted */
		object Missing : Health
		class Damaged( val why: String ) : Health
		class Newer( val version: Int ) : Health
	}

	/** A backup or file ready to become the save ([replace]): a checked database, and what came with it. */
	class Candidate( val database: File, val info: BackupInfo?, val heroes: List<BackupInfo.Hero> )

	companion object {
		private val LOCK = Any()
		/** Without these the servers can't let anyone in */
		private val TABLES = listOf( "login", "char", "inventory" )
		/** Left free beyond a copy's own size */
		const val SPARE = 16L * 1024 * 1024

		private fun wal( db: File ) = listOf( File( db.path + "-wal" ), File( db.path + "-shm" ) )
	}

	private val incoming = File( db.path + ".new" )
	/** The save the last [replace] put away, until the next one */
	val replaced = File( db.parentFile, "replaced" )

	/** Whether the save can be played. Not while the servers run: it also finishes a [replace] that was cut short. */
	fun check(): Health = synchronized( LOCK ) {
		finishReplace()
		if( db.isFile ) check( db, wal = true ) else Health.Missing
	}

	private fun check( file: File, wal: Boolean ): Health = try {
		SaveDb.open( file, wal ).use { db ->
			val version = SaveSchema.version( db )
			val problems = db.rawQuery( "PRAGMA integrity_check(5)", null ).use { c -> generateSequence { if( c.moveToNext() ) c.getString( 0 ) else null }.toList() }
			val missing = TABLES.filter { table ->
				db.rawQuery( "SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = ?", arrayOf( table ) ).use { !it.moveToFirst() }
			}
			when {
				problems != listOf( "ok" ) -> Health.Damaged( problems.joinToString( "; " ) )
				version > SaveSchema.VERSION -> Health.Newer( version )
				missing.isNotEmpty() -> Health.Damaged( "no ${missing.joinToString()} in it" )
				else -> Health.Ok
			}
		}
	} catch( e: SQLiteException ) {
		Health.Damaged( e.message ?: e.toString() )
	}

	/** Brings the save up to the servers' schema ([SaveSchema.upgrade]), [fresh] being the app's empty database. */
	fun upgrade( fresh: File ) = synchronized( LOCK ) {
		SaveDb.open( fresh, wal = false ).use { from -> SaveDb.open( db ).use { SaveSchema.upgrade( it, from ) } }
	}

	/** Brings [candidate] up to the servers' schema: before it is the save, as one that can't be must not take its place. */
	fun upgrade( candidate: Candidate, fresh: File ) = synchronized( LOCK ) {
		try {
			SaveDb.open( fresh, wal = false ).use { from -> SaveDb.open( candidate.database, wal = false ).use { SaveSchema.upgrade( it, from ) } }
		} catch( e: SQLiteFullException ) {
			throw full( e )
		} catch( e: SQLiteDiskIOException ) {
			throw full( e )
		} catch( e: SQLiteException ) {
			throw SaveException( "This save can't be brought up to date (${e.message}).", e )
		}
	}

	/** The world's characters, the last played first. */
	fun heroes(): List<BackupInfo.Hero> = SaveDb.open( db ).use { heroes( it ) }

	private fun heroes( db: SQLiteDatabase ): List<BackupInfo.Hero> =
		db.rawQuery( "SELECT name, class, base_level FROM `char` WHERE delete_date = 0 ORDER BY last_login DESC, char_num", null ).use { c ->
			generateSequence { if( c.moveToNext() ) BackupInfo.Hero( c.getString( 0 ), Characters.jobName( c.getInt( 1 ) ), c.getInt( 2 ) ) else null }.toList()
		}

	/** Writes the save as it is now, also while the servers write to it, into the backup [dest]. */
	fun export( dest: File, info: ( heroes: List<BackupInfo.Hero> ) -> BackupInfo ): File {
		withCopy( info ) { copy, about -> BackupFile.write( dest, copy, about ) }
		return dest
	}

	/** Runs [use] on a copy of the save as [export] writes it: for a file with more than this one in it. */
	fun withCopy( info: ( heroes: List<BackupInfo.Hero> ) -> BackupInfo, use: ( copy: File, about: BackupInfo ) -> Unit ) = synchronized( LOCK ) {
		copied { copy -> use( copy, info( heroes() ) ) }
	}

	/**
	 * A rolling backup into [dir], letting the ones no longer needed go ([Backups.expired]) once it is there. Null when
	 * there is nothing to keep: no character yet, or for a [Backups.Reason.SESSION] nothing new since the last one.
	 */
	fun snapshot( dir: File, reason: Backups.Reason, info: ( heroes: List<BackupInfo.Hero> ) -> BackupInfo ): File? = synchronized( LOCK ) {
		val heroes = heroes()
		if( heroes.isEmpty() )
			return null
		val about = info( heroes )
		val dest = File( dir, Backups.name( about.created, reason ) )
		copied { copy ->
			val last = Backups.list( dir ).firstOrNull()
			if( reason == Backups.Reason.SESSION && last != null && runCatching { BackupFile.checksum( last ) }.getOrNull() == BackupFile.sha256( copy ) )
				return null
			if( !dir.isDirectory && !dir.mkdirs() )
				throw SaveException( "The backup folder ${dir.path} can't be made." )
			room( dir, copy.length() )
			BackupFile.write( dest, copy, about )
		}
		// the clock may have been set back since the others: then this one looks like the oldest
		( Backups.expired( Backups.list( dir ).map { it.name } ) - dest.name ).forEach { File( dir, it ).delete() }
		dest
	}

	/** Runs [use] on a whole and checked copy of the save. */
	private inline fun copied( use: ( File ) -> Unit ) {
		work.mkdirs()
		val copy = File( work, "copy.db" )
		copy.delete()
		try {
			room( work, db.length() + wal( db ).sumOf { it.length() } )
			SaveDb.open( db ).use { it.execSQL( "VACUUM INTO '${copy.path.replace( "'", "''" )}'" ) }
			// a backup of a damaged save would push out the good ones
			( check( copy, wal = false ) as? Health.Damaged )?.let { throw SaveException( "The save is damaged (${it.why})." ) }
			use( copy )
		} catch( e: SQLiteFullException ) {
			throw full( e )
		} catch( e: SQLiteDiskIOException ) {
			throw full( e )
		} catch( e: SQLiteException ) {
			throw SaveException( "The save couldn't be read: ${e.message}", e )
		} finally {
			copy.delete()
			wal( copy ).forEach { it.delete() }
		}
	}

	private fun full( cause: Throwable ) = SaveException( "The storage is full or can't be written. Free some space.", cause )

	/** Before writing: running out half way is noticed too, but this says so without touching anything. */
	private fun room( dir: File, bytes: Long ) {
		val free = freeSpace( generateSequence( dir ) { it.parentFile }.first { it.exists() } )
		if( free < bytes + SPARE )
			throw SaveException( "Not enough free storage: ${free / ( 1024 * 1024 )} MB left. Free some space." )
	}

	/** Unpacks and checks [file], a backup ([folder]: the world in it) or another install's bare database, without touching the save. */
	fun inspect( file: File, folder: String = "" ): Candidate = synchronized( LOCK ) {
		work.mkdirs()
		val unpacked = File( work, "import.db" )
		wal( unpacked ).forEach { it.delete() }
		room( work, file.length() )
		val info = try {
			BackupFile.unpack( file, unpacked, folder )
		} catch( e: IOException ) {
			unpacked.delete()
			throw SaveException( "This file can't be used: ${e.message}.", e )
		}
		if( info != null && info.era != era )
			throw SaveException( "This save is from the ${info.era} world, and this is the $era one. Characters can't move between them." )
		when( val health = check( unpacked, wal = false ) ) {
			is Health.Newer -> throw SaveException( "This save was made by a newer version of the app. Update the app first." )
			is Health.Damaged -> throw SaveException( "This save is damaged (${health.why})." )
			else -> Candidate( unpacked, info, SaveDb.open( unpacked, wal = false ).use { heroes( it ) } )
		}
	}

	/**
	 * Makes [candidate] the save, the servers being stopped. The one it replaces goes to [replaced]. Cut short at any
	 * point, the next [check] finds either the old save untouched or finishes the job.
	 */
	fun replace( candidate: Candidate ) = synchronized( LOCK ) {
		db.parentFile?.mkdirs()
		room( db.parentFile!!, candidate.database.length() )
		val part = File( db.path + ".part" )
		try {
			FileOutputStream( part ).use { out ->
				candidate.database.inputStream().use { it.copyTo( out ) }
				out.fd.sync()
			}
			if( !part.renameTo( incoming ) )
				throw SaveException( "The save couldn't be put in place." )
		} finally {
			part.delete()
		}
		finishReplace()
		candidate.database.delete()
	}

	/** Takes the save away for a new one to be made; it stays in [replaced]. The servers must be stopped. */
	fun putAway() = synchronized( LOCK ) { moveToReplaced() }

	/** The save's files as they are, whatever state they are in, into [dir]. */
	fun copyRaw( dir: File ) = synchronized( LOCK ) {
		val files = ( listOf( db ) + wal( db ) ).filter { it.isFile }
		dir.mkdirs()
		room( dir, files.sumOf { it.length() } )
		files.forEach { it.copyTo( File( dir, it.name ), overwrite = true ) }
	}

	private fun finishReplace() {
		if( !incoming.isFile )
			return
		moveToReplaced()
		if( !incoming.renameTo( db ) )
			throw SaveException( "The save couldn't be put in place." )
	}

	private fun moveToReplaced() {
		// still there: nothing was moved yet, and what is in the folder is from the time before
		if( db.exists() )
			replaced.deleteRecursively()
		replaced.mkdirs()
		// the log with its database: left behind, it would be played into the new one
		for( file in listOf( db ) + wal( db ) )
			if( file.exists() && !file.renameTo( File( replaced, file.name ) ) )
				throw SaveException( "The old save couldn't be put away." )
	}
}
