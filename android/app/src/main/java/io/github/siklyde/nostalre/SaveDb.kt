package io.github.siklyde.nostalre

import android.content.Context
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import java.io.File

/** A world's SQLite database, the servers' (WAL, so readable while they run). */
object SaveDb {
	/** Android's own handler deletes a database it finds damaged: here that is the player's characters. */
	private val KEEP = DatabaseErrorHandler { }

	fun file( context: Context, world: World = World.current( context ) ) = File( world.saveDir( context ), "ragnarok.db" )

	fun open( context: Context, world: World = World.current( context ) ): SQLiteDatabase = open( file( context, world ) )

	/** [wal] like the servers: otherwise Android switches the journal mode of their database */
	fun open( file: File, wal: Boolean = true ): SQLiteDatabase =
		SQLiteDatabase.openDatabase( file.path, null, SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.NO_LOCALIZED_COLLATORS or
			if( wal ) SQLiteDatabase.ENABLE_WRITE_AHEAD_LOGGING else 0, KEEP ).apply {
			// the servers may hold the write lock for a moment
			rawQuery( "PRAGMA busy_timeout = 5000", null ).close()
		}
}
