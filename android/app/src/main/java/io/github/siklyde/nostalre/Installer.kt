package io.github.siklyde.nostalre

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.zip.ZipInputStream

/** Unpacks the bundled server data after each install or update; creates and upgrades a world's save. */
object Installer {
	private const val KEY = "installed_update_time"
	/** The app version (as [KEY]) that last brought a world's save up to its servers */
	private const val KEY_SAVE = "save_update_time"

	fun needed( context: Context ): Boolean =
		prefs( context ).getLong( KEY, 0 ) != updateTime( context )

	/** Whether the save was last opened by another version of the app: a world not played since the update waits for its turn. */
	fun saveOutdated( context: Context ): Boolean =
		World.current( context ).prefs( context, "install" ).getLong( KEY_SAVE, 0 ) != updateTime( context )

	fun run( context: Context ) {
		val paths = Paths( context )
		unzip( context, "server.zip", paths.server )
		paths.logs.mkdirs()
		prefs( context ).edit().putLong( KEY, updateTime( context ) ).apply()
	}

	/** An empty save where there is none. In one step: cut short, half a file would pass for the player's save. */
	fun createSave( context: Context ) {
		val db = SaveDb.file( context )
		if( db.exists() )
			return
		val part = File( db.path + ".part" )
		freshSave( context, part )
		if( !part.renameTo( db ) )
			throw IOException( "couldn't create ${db.path}" )
	}

	/** Brings the save up to the servers' database of this app version, before they start. */
	fun upgradeSave( context: Context, world: World = World.current( context ) ) {
		withFresh( context ) { Saves.store( context, world ).upgrade( it ) }
		upgraded( context, world )
	}

	/** The same for a save about to take its place. */
	fun upgrade( context: Context, candidate: SaveStore.Candidate, world: World ) =
		withFresh( context ) { Saves.store( context, world ).upgrade( candidate, it ) }

	fun upgraded( context: Context, world: World ) =
		world.prefs( context, "install" ).edit().putLong( KEY_SAVE, updateTime( context ) ).apply()

	private fun withFresh( context: Context, use: ( File ) -> Unit ) {
		val fresh = File( context.cacheDir, "fresh.db" )
		try {
			freshSave( context, fresh )
			use( fresh )
		} finally {
			fresh.delete()
		}
	}

	private fun freshSave( context: Context, dest: File ) {
		dest.parentFile?.mkdirs()
		context.assets.open( "ragnarok.db" ).use { input ->
			FileOutputStream( dest ).use { out ->
				input.copyTo( out )
				out.fd.sync()
			}
		}
	}

	private fun unzip( context: Context, asset: String, dest: File ) {
		dest.deleteRecursively()
		ZipInputStream( context.assets.open( asset ).buffered() ).use { zip ->
			while( true ) {
				val entry = zip.nextEntry ?: break
				val file = File( dest, entry.name )
				if( entry.isDirectory ) {
					file.mkdirs()
				} else {
					file.parentFile?.mkdirs()
					file.outputStream().use { zip.copyTo( it ) }
				}
			}
		}
	}

	private fun updateTime( context: Context ): Long =
		context.packageManager.getPackageInfo( context.packageName, 0 ).lastUpdateTime

	private fun prefs( context: Context ) = context.getSharedPreferences( "install", Context.MODE_PRIVATE )
}
