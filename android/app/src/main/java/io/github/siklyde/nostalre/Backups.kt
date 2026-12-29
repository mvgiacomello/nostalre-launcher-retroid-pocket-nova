package io.github.siklyde.nostalre

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/** What a save backup says about itself: enough to pick the right one, and to put back what the database lacks. */
class BackupInfo(
	val created: Date,
	val appVersion: String,
	/** [SaveSchema.VERSION] of the app that wrote it */
	val schema: Int,
	/** The [World] it belongs to ([World.era]). Characters cannot move between them. */
	val era: String,
	val characters: List<Hero>,
	/** The hub's picks, [ServerConf.picks] */
	val picks: Map<String, Map<String, Any>>,
) {
	class Hero( val name: String, val job: String, val level: Int )

	/** "Leaf (Archer 34), Moss (Novice 3)" */
	fun heroes(): String = characters.joinToString { "${it.name} (${it.job} ${it.level})" }.ifEmpty { "no characters" }

	fun toJson( sha256: String ): JSONObject = JSONObject()
		.put( "format", FORMAT )
		.put( "created", created.time )
		.put( "app_version", appVersion )
		.put( "schema", schema )
		.put( "era", era )
		.put( "sha256", sha256 )
		.put( "characters", JSONArray( characters.map { JSONObject().put( "name", it.name ).put( "job", it.job ).put( "level", it.level ) } ) )
		.put( "picks", JSONObject( picks.mapValues { JSONObject( it.value ) } ) )

	companion object {
		const val FORMAT = 1

		fun from( json: JSONObject ): BackupInfo {
			val heroes = json.optJSONArray( "characters" ) ?: JSONArray()
			val picks = json.optJSONObject( "picks" ) ?: JSONObject()
			return BackupInfo(
				Date( json.getLong( "created" ) ), json.optString( "app_version", "?" ), json.getInt( "schema" ), json.getString( "era" ),
				( 0 until heroes.length() ).map { heroes.getJSONObject( it ) }.map { Hero( it.optString( "name" ), it.optString( "job" ), it.optInt( "level" ) ) },
				picks.keys().asSequence().associateWith { key -> picks.getJSONObject( key ).let { group -> group.keys().asSequence().associateWith { group.get( it ) } } },
			)
		}
	}
}

/**
 * One backup file: a zip of the database and what it says about itself, or the bare database of another install. An
 * exported one may hold the other world too, in a folder named by its era: an app that knows no worlds reads the first.
 */
object BackupFile {
	private const val DATABASE = "ragnarok.db"
	private const val INFO = "save.json"
	/** No real save comes near; a file unpacking to more is not one */
	private const val MAX_DATABASE = 512L * 1024 * 1024

	fun write( dest: File, database: File, info: BackupInfo ) = write( dest, listOf( database to info ) )

	/** Writes [dest] in one step: it is whole or not there at all, also when the disk fills up or the device dies. */
	fun write( dest: File, worlds: List<Pair<File, BackupInfo>> ) {
		val part = File( dest.path + ".part" )
		try {
			dest.parentFile?.mkdirs()
			FileOutputStream( part ).use { out ->
				val zip = ZipOutputStream( out )
				for( ( i, world ) in worlds.withIndex() ) {
					val ( database, info ) = world
					val folder = if( i == 0 ) "" else "${info.era}/"
					zip.putNextEntry( ZipEntry( folder + INFO ) )
					zip.write( info.toJson( sha256( database ) ).toString( 1 ).toByteArray() )
					zip.putNextEntry( ZipEntry( folder + DATABASE ) )
					database.inputStream().use { it.copyTo( zip ) }
				}
				zip.finish()
				out.fd.sync()
			}
			if( !part.renameTo( dest ) )
				throw IOException( "couldn't write ${dest.path}" )
		} finally {
			part.delete()
		}
	}

	/** The folders in [file] that hold a world's save, for [unpack]: the first is "", the file's own. */
	fun folders( file: File ): List<String> = listOf( "" ) + if( isDatabase( file ) ) emptyList() else runCatching {
		ZipFile( file ).use { zip -> World.entries.map { "${it.era}/" }.filter { zip.getEntry( it + INFO ) != null } }
	}.getOrDefault( emptyList() )

	private fun isDatabase( file: File ): Boolean {
		val magic = ByteArray( 16 ).also { bytes -> file.inputStream().use { it.read( bytes ) } }
		return String( magic, Charsets.ISO_8859_1 ) == "SQLite format 3\u0000"
	}

	private fun json( file: File, folder: String = "" ): JSONObject = ZipFile( file ).use { zip ->
		val entry = zip.getEntry( folder + INFO ) ?: throw IOException( "this is not a nostalRE save" )
		JSONObject( zip.getInputStream( entry ).use { String( readAtMost( it, 1024 * 1024 ) ) } )
	}

	fun info( file: File, folder: String = "" ): BackupInfo = BackupInfo.from( json( file, folder ) )

	/** The checksum of the database in it: the same for the same save. */
	fun checksum( file: File ): String = json( file ).optString( "sha256" )

	/** The database in [file] (in its [folder], [folders]) into [dest], checked against the backup's checksum; its info, or null for a bare database. */
	fun unpack( file: File, dest: File, folder: String = "" ): BackupInfo? {
		dest.delete()
		if( isDatabase( file ) ) {
			file.copyTo( dest )
			return null
		}
		val json = try {
			json( file, folder )
		} catch( e: Exception ) {
			throw IOException( "this is not a nostalRE save", e )
		}
		if( json.optInt( "format" ) > BackupInfo.FORMAT )
			throw IOException( "this save was made by a newer version of the app: update the app first" )
		ZipFile( file ).use { zip ->
			val entry = zip.getEntry( folder + DATABASE ) ?: throw IOException( "this backup has no database in it" )
			dest.outputStream().use { out -> zip.getInputStream( entry ).use { copy( it, out ) } }
		}
		if( sha256( dest ) != json.optString( "sha256" ) )
			throw IOException( "this backup is damaged" )
		return BackupInfo.from( json )
	}

	private fun copy( from: InputStream, to: OutputStream ) {
		val buffer = ByteArray( 64 * 1024 )
		var total = 0L
		while( true ) {
			val read = from.read( buffer )
			if( read < 0 )
				return
			total += read
			if( total > MAX_DATABASE )
				throw IOException( "this backup is too large to be a save" )
			to.write( buffer, 0, read )
		}
	}

	private fun readAtMost( from: InputStream, limit: Int ): ByteArray {
		val bytes = from.readNBytesCompat( limit + 1 )
		if( bytes.size > limit )
			throw IOException( "this is not a nostalRE save" )
		return bytes
	}

	// InputStream.readNBytes is Android 13's
	private fun InputStream.readNBytesCompat( limit: Int ): ByteArray {
		val out = java.io.ByteArrayOutputStream()
		val buffer = ByteArray( 8192 )
		while( out.size() < limit ) {
			val read = read( buffer, 0, minOf( buffer.size, limit - out.size() ) )
			if( read < 0 )
				break
			out.write( buffer, 0, read )
		}
		return out.toByteArray()
	}

	fun sha256( file: File ): String {
		val digest = MessageDigest.getInstance( "SHA-256" )
		file.inputStream().use { input ->
			val buffer = ByteArray( 64 * 1024 )
			while( true ) {
				val read = input.read( buffer )
				if( read < 0 )
					break
				digest.update( buffer, 0, read )
			}
		}
		return digest.digest().joinToString( "" ) { "%02x".format( it ) }
	}
}

/** The rolling backups' names and which to let go: `nostalre-20261229-185143-session.zip`. */
object Backups {
	enum class Reason {
		/** The game or the servers stopped, or a while of play */
		SESSION,
		/** Before an updated app first opened the save */
		UPDATE,
		/** Before another save took its place */
		IMPORT;

		val word get() = name.lowercase( Locale.ROOT )
	}

	private val NAME = Regex( """nostalre-(\d{8})-(\d{6})-(session|update|import)\.zip""" )
	private const val RECENT = 6
	private const val DAYS = 7
	private const val SAFEGUARDS = 4

	fun name( at: Date, reason: Reason ) = "nostalre-${SimpleDateFormat( "yyyyMMdd-HHmmss", Locale.ROOT ).format( at )}-${reason.word}.zip"

	/** The backups in [dir], newest first; anything else in there is the player's own. */
	fun list( dir: File ): List<File> =
		dir.listFiles { file -> file.isFile && NAME.matches( file.name ) }.orEmpty().sortedByDescending { it.name }

	/**
	 * Which of [names] are no longer needed: kept are the newest [RECENT], the last of each of the latest [DAYS] days
	 * played (a mistake noticed days later), and the newest [SAFEGUARDS] taken before an update or import.
	 */
	fun expired( names: List<String> ): List<String> {
		val parsed = names.mapNotNull { NAME.matchEntire( it ) }.sortedByDescending { it.value }
		val keep = parsed.take( RECENT ) +
			parsed.distinctBy { it.groupValues[1] }.take( DAYS ) +
			parsed.filter { it.groupValues[3] != Reason.SESSION.word }.take( SAFEGUARDS )
		return parsed.map { it.value } - keep.map { it.value }.toSet()
	}
}
