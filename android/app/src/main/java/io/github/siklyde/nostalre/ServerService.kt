package io.github.siklyde.nostalre

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.system.OsConstants
import android.util.Log
import java.io.File
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/**
 * Runs the game backend (rAthena's servers, grf-server) as child processes while the app is in use, under a
 * [Supervisor]. It stays in the foreground until the last save is written and backed up, also when the app is swiped
 * away: Android may end the process at any time after that.
 */
class ServerService : Service() {

	companion object {
		const val ACTION_STOP = "io.github.siklyde.nostalre.STOP"
		const val EXTRA_GAME_DIR = "game_dir"
		private const val CHANNEL = "server"
		private const val NOTIFICATION = 1
		private const val NOTIFICATION_FAILED = 2
		private const val TAG = "nostalRE"
		/** Backups during a long session: what a lost or broken save can cost */
		private const val BACKUP_MINUTES = 30L

		val STOP_ORDER = listOf( "map-server", "char-server", "login-server", "grf-server" )

		/** From the moment a start is asked for, before the supervisor gets to its first server */
		private val FIRST = ServerStatus.Starting( "login-server", 1, STOP_ORDER.size )

		/** The servers in start order: char-server needs login-server, map-server needs char-server. */
		fun specs( grfArgs: List<String>, world: World = World.RENEWAL ) = listOf(
			ServerSpec( "login-server", world.program( "login-server" ), emptyList(), 6900, needed = true,
				client = "char-server", linked = "Connection of the char-server" ),
			// a restarted char-server gets its map-server back, with the character in game and what it had to save
			ServerSpec( "char-server", world.program( "char-server" ), emptyList(), 6121, needed = true,
				client = "map-server", linked = "loading complete", unlinked = "has disconnected" ),
			// it writes the characters in game as it stops: a slow device must not have it killed over that
			ServerSpec( "map-server", world.program( "map-server" ), emptyList(), 5121, stopMs = 30_000 ),
			// only the hub's pictures and map names: no reason to end a game
			ServerSpec( "grf-server", "libgrfserver.so", grfArgs, 8001, stopMs = 5_000, optional = true ),
		)

		/** What the servers are doing. Written on the main thread, or by the supervisor between start and stop */
		@Volatile var status: ServerStatus = ServerStatus.Stopped
			private set( value ) {
				field = value
				Handler( Looper.getMainLooper() ).post { onStatus?.invoke( value ) }
			}

		/** Told each new [status], on the main thread: the hub, while it is on screen */
		var onStatus: ( ( ServerStatus ) -> Unit )? = null

		fun portOpen( port: Int ): Boolean = try {
			Socket().use { it.connect( InetSocketAddress( "127.0.0.1", port ), 200 ) }
			true
		} catch( e: IOException ) {
			false
		}

		/** Blocks until [ports] accept connections, or throws after a while. */
		fun waitPorts( vararg ports: Int ) {
			val deadline = System.currentTimeMillis() + 120_000
			for( port in ports )
				while( !portOpen( port ) ) {
					if( System.currentTimeMillis() > deadline )
						throw IOException( "The game server did not start (port $port)." )
					Thread.sleep( 200 )
				}
		}

		/** Blocks until the servers have exited and the save is complete; false when [timeoutMs] passed first. */
		fun awaitStopped( timeoutMs: Long = 90_000 ): Boolean {
			val deadline = SystemClock.elapsedRealtime() + timeoutMs
			while( status.alive ) {
				if( SystemClock.elapsedRealtime() > deadline )
					return false
				Thread.sleep( 100 )
			}
			return true
		}

		/** Starts the servers, once they have stopped if they are stopping; nothing when they run. */
		fun start( context: Context, gameDir: File ) {
			val before = status
			if( !before.alive )
				status = FIRST
			try {
				context.startForegroundService( Intent( context, ServerService::class.java ).putExtra( EXTRA_GAME_DIR, gameDir.path ) )
			} catch( e: RuntimeException ) {
				status = before
				throw e
			}
		}

		/** Asks them to save and stop; [awaitStopped] tells when they have. */
		fun stop( context: Context ) {
			if( status.alive )
				context.startService( Intent( context, ServerService::class.java ).setAction( ACTION_STOP ) )
		}
	}

	private val main = Handler( Looper.getMainLooper() )
	private var supervisor: Supervisor? = null
	private var stopping = false
	/** To start once the current run is over */
	private var next: File? = null
	private var lastStart = 0
	private var backups: ScheduledExecutorService? = null

	override fun onBind( intent: Intent? ): IBinder? = null

	override fun onStartCommand( intent: Intent?, flags: Int, startId: Int ): Int {
		lastStart = startId
		if( intent?.action == ACTION_STOP ) {
			next = null
			shutdown()
			return START_NOT_STICKY
		}
		startForeground( NOTIFICATION, notification( describe( status ) ), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE )
		val gameDir = intent?.getStringExtra( EXTRA_GAME_DIR )?.let { File( it ) }
		when {
			gameDir == null -> if( supervisor == null ) finished( ServerStatus.Stopped )
			supervisor == null -> launch( gameDir )
			stopping -> next = gameDir
		}
		return START_NOT_STICKY
	}

	// app swiped away from recents: the servers save and stop, the service stays until they have
	override fun onTaskRemoved( rootIntent: Intent? ) {
		next = null
		shutdown()
	}

	// only from outside while they run (Android ending the service): what can still be done
	override fun onDestroy() {
		backups?.shutdownNow()
		supervisor?.stop()
	}

	private fun launch( gameDir: File ) {
		stopping = false
		// the last run may have ended after this start was asked for
		if( !status.alive )
			status = FIRST
		getSystemService( NotificationManager::class.java ).cancel( NOTIFICATION_FAILED )
		// the world of this whole run, until its last backup is written
		val world = World.current( this )
		val ai = ServerSettings.load( this, world )[ServerSettings.AI]
		supervisor = Supervisor(
			// the same archives as the game, in its order (GameDir.archives)
			// the game folder's loose files, then the installed English text under them
			specs( LooseFiles.grfServerArgs( gameDir,
				EnglishText.folders( this, world ), GameDir.archives( gameDir ) ), world ),
			STOP_ORDER,
			Host( world, gameDir ),
			// the AI players or the player's own scripts are the likely cause then, and can be turned off: ask sooner
			RestartPolicy( limit = { name -> if( name == "map-server" && ( ai || ServerOverrides.of( this ).applied().files.isNotEmpty() ) ) 3 else 5 } ),
		).also { it.start() }
		backups = Executors.newSingleThreadScheduledExecutor().also {
			it.scheduleWithFixedDelay( { backUp( world ); warnOfSpace() }, BACKUP_MINUTES, BACKUP_MINUTES, TimeUnit.MINUTES )
		}
	}

	private fun shutdown() {
		val running = supervisor
		if( running == null ) {
			finished( ServerStatus.Stopped )
			return
		}
		stopping = true
		running.stop()
	}

	/** Every server has exited, the save is backed up. */
	private fun finished( last: ServerStatus ) {
		supervisor = null
		backups?.shutdownNow()
		backups = null
		val again = next
		next = null
		if( again != null ) {
			launch( again )
			return
		}
		status = last
		if( last is ServerStatus.Failed )
			getSystemService( NotificationManager::class.java ).notify( NOTIFICATION_FAILED, notification( describe( last ), running = false ) )
		stopForeground( STOP_FOREGROUND_REMOVE )
		// not when a start came in since: that one is for this service too
		stopSelf( lastStart )
	}

	private fun backUp( world: World ) {
		runCatching { Saves.snapshot( this, Backups.Reason.SESSION, world ) }.onFailure { Log.w( TAG, "no backup: ${it.message}" ) }
	}

	/** Without room the servers can't write the save either: said while something can still be done. */
	private fun warnOfSpace() {
		if( Saves.lowSpace( this ) && status === ServerStatus.Running )
			getSystemService( NotificationManager::class.java ).notify( NOTIFICATION, notification( "Storage almost full: your progress may not be saved" ) )
	}

	private inner class Host( private val world: World, private val gameDir: File ) : Supervisor.Host {
		private val paths = Paths( this@ServerService )

		override fun prepare() {
			paths.logs.mkdirs()
			runCatching { endLeftovers() }
			// a run that was killed (some launchers end the app when it is swiped away) had no last backup
			backUp( world )
			val overrides = ServerOverrides( paths.server )
			val own = File( gameDir, ServerOverrides.FOLDER )
			runCatching {
				overrides.restore()
				if( ServerOverrides.enabled( this@ServerService ) )
					overrides.apply( own )
			}.onFailure { Log.w( TAG, "server files of the player: ${it.message}" ) }
			// unwritten (storage full...): the servers start with the rates and NPCs the files already have
			runCatching { ServerConf.writeReliability( paths.server ) }
			runCatching { ServerConf.writeBattle( this@ServerService ) }
			runCatching { ServerConf.writeNpcs( this@ServerService ) }
			runCatching { ServerConf.writeWings( this@ServerService ) }
			// last: what the app writes wins over the player's own
			runCatching { overrides.mergeAppFiles( own ) }.onFailure { Log.w( TAG, "server files of the player: ${it.message}" ) }
		}

		/**
		 * Servers of a run whose app was killed: they would hold the ports, and write the same save. An app sees only
		 * its own processes in /proc.
		 */
		private fun endLeftovers() {
			// of either world: they use the same ports
			val programs = World.entries.flatMap { specs( emptyList(), it ) }.map { it.program }
			fun leftovers() = File( "/proc" ).listFiles().orEmpty().mapNotNull { it.name.toIntOrNull() }.filter { pid ->
				runCatching { File( "/proc/$pid/cmdline" ).readText().substringBefore( '\u0000' ).substringAfterLast( '/' ) }.getOrNull() in programs
			}
			val found = leftovers().ifEmpty { return }
			found.forEach { Process.sendSignal( it, OsConstants.SIGTERM ) }
			val deadline = now() + 10_000
			while( leftovers().isNotEmpty() && now() < deadline )
				Thread.sleep( 200 )
			leftovers().forEach { Process.sendSignal( it, OsConstants.SIGKILL ) }
		}

		override fun launch( spec: ServerSpec ): Supervisor.Child {
			val log = File( paths.logs, "${spec.name}.log" ).also { Logs.keepPrevious( it ) }
			return ServerProcess.start( File( paths.bin, spec.program ), spec.args, paths.server, world.saveDir( this@ServerService ), log )
		}

		override fun portOpen( port: Int ) = ServerService.portOpen( port )

		override fun died( spec: ServerSpec, exitCode: Int, uptimeMs: Long ) {
			Log.w( TAG, "${spec.name} ended by itself: ${ServerProcess.describe( exitCode )}" )
			AppExits.server( this@ServerService, spec.name, exitCode, uptimeMs )
		}

		override fun status( status: ServerStatus ) {
			if( !status.alive ) {
				// on the main thread, where starts come in too: the next one finds either this run or none
				main.post { finished( status ) }
				return
			}
			if( status === ServerService.status )
				return
			ServerService.status = status
			getSystemService( NotificationManager::class.java ).notify( NOTIFICATION, notification( describe( status ) ) )
		}

		override fun stopped() = backUp( world )

		override fun now() = SystemClock.elapsedRealtime()
	}

	private fun describe( status: ServerStatus ) = when( status ) {
		is ServerStatus.Starting -> "Starting (${status.step}/${status.steps})"
		is ServerStatus.Restarting -> "${status.name} stopped, starting it again"
		is ServerStatus.Stopping -> "Saving"
		is ServerStatus.Failed -> "The game server stopped. Tap to see what to do."
		else -> "Running"
	}

	private fun notification( text: String, running: Boolean = true ): Notification {
		val manager = getSystemService( NotificationManager::class.java )
		manager.createNotificationChannel( NotificationChannel( CHANNEL, "Game server", NotificationManager.IMPORTANCE_LOW ) )
		val open = PendingIntent.getActivity( this, 0, GameSession.resumeIntent( this ), PendingIntent.FLAG_IMMUTABLE )
		val stop = PendingIntent.getService( this, 1, Intent( this, ServerService::class.java ).setAction( ACTION_STOP ), PendingIntent.FLAG_IMMUTABLE )
		val folder = PendingIntent.getActivity( this, 2, GameSession.chooseFolderIntent( this ), PendingIntent.FLAG_IMMUTABLE )
		return Notification.Builder( this, CHANNEL )
			.setSmallIcon( android.R.drawable.ic_media_play )
			.setContentTitle( getString( R.string.app_name ) )
			.setContentText( text )
			.setContentIntent( open )
			.setOngoing( running )
			.setAutoCancel( !running )
			.apply {
				if( running ) {
					addAction( Notification.Action.Builder( null, "Stop", stop ).build() )
					addAction( Notification.Action.Builder( null, "Game folder", folder ).build() )
				}
			}
			.build()
	}
}
