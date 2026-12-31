package io.github.siklyde.nostalre

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.database.sqlite.SQLiteDiskIOException
import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteFullException
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.text.InputType
import android.text.SpannableStringBuilder
import android.text.style.RelativeSizeSpan
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import java.io.File
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * Setup (storage permission, game folder, unpacking, username), then the hub; Play starts nostalRE (NativeGame), logged
 * in and entering the hub's character, until the game is left.
 */
class MainActivity : Activity() {

	companion object {
		/** Letters of a message, four lines of them, that the crest over it leaves room for */
		private const val CREST_ROOM = 160
		const val ACTION_CHOOSE_DIR = "io.github.siklyde.nostalre.CHOOSE_DIR"
		private const val REQUEST_DIR = 1
		private const val REQUEST_EXPORT = 2
		private const val REQUEST_IMPORT = 3
		private const val START_TIMEOUT_MS = 180_000L
		/** Servers that are stopped for longer are not about to start */
		private const val STOPPED_MS = 3_000L
		private const val MB = 1024L * 1024
	}

	private var hub: Hub? = null
	private var busy = false
	private var chooseDir = false
	private var dirError: String? = null
	/** What the chosen folder lacks but can be played without: shown once, before the game starts */
	private var dirWarning: String? = null
	/** A folder was just picked: offer the English text (once ever, [EnglishText.offerOnce]) before the hub */
	private var offerEnglish = false
	/** Decided on this start: no backup to restore, none before the update, storage low */
	private var startFresh = false
	private var skipBackup = false
	private var lowSpaceSeen = false
	/** The app was started, not come back to: into the game at once if the player wants that ([GameSession.continues]) */
	private var continues = false
	/** Set while that is under way: true once the player asked for the hub instead */
	private var stayed: AtomicBoolean? = null
	/** The last press was a button, not a finger on the screen; so is none at all, on a handheld */
	internal var withPad = true
		private set

	override fun onCreate( savedInstanceState: Bundle? ) {
		super.onCreate( savedInstanceState )
		window.addFlags( WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON )
		window.attributes.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
		when( GameSession.entry( intent?.action, isTaskRoot ) ) {
			GameSession.Entry.CHOOSE_FOLDER -> closeGame() // the servers may still run from before this activity
			GameSession.Entry.STEP_ASIDE -> finish()
			GameSession.Entry.HUB -> continues = savedInstanceState == null && GameSession.continues( this )
		}
	}

	override fun onStart() {
		super.onStart()
		ServerService.onStatus = { status -> if( status is ServerStatus.Failed && !busy && hub != null ) showFailure( status ) }
	}

	override fun onStop() {
		super.onStop()
		ServerService.onStatus = null
	}

	override fun onNewIntent( intent: Intent ) {
		super.onNewIntent( intent )
		if( intent.action == ACTION_CHOOSE_DIR && !busy )
			closeGame()
	}

	override fun onResume() {
		super.onResume()
		val hub = hub
		val status = ServerService.status
		if( hub != null && !busy && status is ServerStatus.Failed )
			showFailure( status ) // back from a game the servers left
		else if( hub != null && !busy && !GameSession.open( this ) && GameDir.get( this ) == null )
			proceed() // the card with the game files was taken out: said now, not after Play
		else if( hub != null && !busy && hub.atLineUp && lookChanged( hub ) )
			showHub( hub.selectedId() ) // back from a game with another look
		else if( hub != null )
			hub.refresh() // back from another app: stats may have changed, creation in progress stays
		else if( !busy )
			proceed()
	}

	override fun onWindowFocusChanged( hasFocus: Boolean ) {
		super.onWindowFocusChanged( hasFocus )
		if( hasFocus )
			Ui.hideSystemBars( window )
	}

	private fun lookChanged( hub: Hub ): Boolean {
		Ui.followGame( this )
		return hub.forge != Ui.forge
	}

	/** Next missing setup step, or start the servers and the game. */
	private fun proceed() {
		Ui.followGame( this )
		if( !Environment.isExternalStorageManager() ) {
			screen( "The game files are read from your storage. Allow access to all files for ${getString( R.string.app_name )}.",
				"Allow access" ) {
				startActivity( Intent( Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse( "package:$packageName" ) ) )
			}
			return
		}
		val gameDir = GameDir.get( this )
		if( gameDir == null || chooseDir ) {
			val choose = { startActivityForResult( Intent( Intent.ACTION_OPEN_DOCUMENT_TREE ), REQUEST_DIR ) }
			val picked = GameDir.picked( this )
			if( gameDir == null && !chooseDir && picked != null && GameDir.missingCard( picked ) != null ) {
				screen( "The memory card with your game files is not in the device. Put it back and try again. " +
					"Your characters are safe: they are on the device itself.", "Try again", "Choose another folder" to choose ) { proceed() }
				return
			}
			val message = dirError
				?: picked?.takeIf { gameDir == null }?.let { "Your game folder can't be used any more. ${GameDir.problem( it )}" }
				?: "Choose your game folder: the kRO client folder, the one holding data.grf."
			screen( message, "Choose folder", if( gameDir == null ) null else "Keep the current one" to {
				chooseDir = false
				dirError = null
				proceed()
			} ) { choose() }
			return
		}
		dirWarning?.let { warning ->
			screen( warning, "Continue" ) {
				dirWarning = null
				proceed()
			}
			return
		}
		if( checkSelfPermission( Manifest.permission.POST_NOTIFICATIONS ) != PackageManager.PERMISSION_GRANTED )
			requestPermissions( arrayOf( Manifest.permission.POST_NOTIFICATIONS ), 0 )

		( ServerService.status as? ServerStatus.Failed )?.let { return showFailure( it ) }

		busy = true
		loading()
		thread( name = "start" ) {
			// what is in the way, as the screen to show instead of the hub
			val problem = runCatching { prepare( gameDir ) }.getOrElse { error ->
				{ screen( "Couldn't prepare the game: ${error.message}", "Try again" ) { proceed() } }
			}
			// a new world is asked how it should treat its player, once; one with characters is as they know it
			if( problem == null && !PlayStyle.asked( this ) && runCatching { Saves.store( this ).heroes().isNotEmpty() }.getOrDefault( false ) )
				PlayStyle.markAsked( this )
			val last = if( continues && problem == null ) lastCharacter() else 0
			val offer = problem == null && offerEnglish && EnglishText.offerOnce( this )
			if( problem == null ) {
				offerEnglish = false
				// once for each start of the app: leaving the game comes through here too, and ends at the hub
				continues = false
			}
			runOnUiThread {
				busy = false
				when {
					problem != null -> problem()
					offer -> offerEnglish()
					last != 0 -> continueWith( last )
					else -> enter()
				}
			}
		}
	}

	/**
	 * Checks the save, unpacks what an update brought and starts the servers. Off the main thread. The save comes
	 * first: servers on a damaged one would make it worse, and an updated app backs it up before touching it.
	 */
	private fun prepare( gameDir: File ): ( () -> Unit )? {
		if( ServerService.status is ServerStatus.Stopping ) {
			runOnUiThread { loading( "Saving" ) }
			ServerService.awaitStopped()
			runOnUiThread { loading() }
		}
		if( ServerService.status.alive ) {
			ServerService.start( this, gameDir )
			return null
		}
		World.settle( this )
		val world = World.current( this )
		val updated = Installer.needed( this )
		// not the same: the other world's save meets the updated servers when it is next played
		val outdated = Installer.saveOutdated( this )
		val health = Saves.store( this ).check()
		when( health ) {
			SaveStore.Health.Missing -> {
				val backups = if( startFresh ) emptyList() else Saves.restorable( this )
				if( backups.isNotEmpty() )
					return { offerRestore( backups ) }
			}
			is SaveStore.Health.Damaged, is SaveStore.Health.Newer -> {
				val backups = Saves.restorable( this )
				return { recover( health, backups ) }
			}
			SaveStore.Health.Ok -> if( outdated && !skipBackup )
				runCatching { Saves.snapshot( this, Backups.Reason.UPDATE ) }.onFailure { error ->
					return {
						screen( "The app was updated, and your save should be backed up before it is opened. ${error.message}", "Try again",
							"Continue without a backup" to { skipBackup = true; proceed() } ) { proceed() }
					}
				}
		}
		if( Saves.lowSpace( this ) && !lowSpaceSeen )
			return {
				screen( "Your device's storage is almost full. Your progress can't be saved without room for it: free some space first.",
					"Try again", "Continue anyway" to { lowSpaceSeen = true; proceed() } ) { proceed() }
			}
		if( health == SaveStore.Health.Missing )
			Installer.createSave( this )
		if( outdated || health == SaveStore.Health.Missing )
			try {
				Installer.upgradeSave( this )
			} catch( e: SQLiteException ) {
				if( e is SQLiteFullException || e is SQLiteDiskIOException )
					throw SaveException( "The storage is full or can't be written. Free some space.", e )
				// trying again won't help: a backup or another save may
				val backups = Saves.restorable( this )
				return { recover( SaveStore.Health.Damaged( e.message ?: e.toString() ), backups ) }
			}
		if( health == SaveStore.Health.Missing )
			Account.carryOver( this, world )
		if( updated )
			Installer.run( this )
		// asked again at the next start if the database is not ready for it
		runCatching { Account.settle( this ) }
		runCatching { Account.migrateGroup( this ) }
		ServerService.start( this, gameDir )
		return null
	}

	/** A new install, and backups of an earlier one. */
	private fun offerRestore( backups: List<Pair<File, BackupInfo>> ) {
		val ( file, info ) = backups.first()
		menu( "There is a backup of your ${if( World.choices( this ).size > 1 ) "${World.current( this ).label} " else ""}characters on this device, from ${date( info.created )}:\n${info.heroes()}", listOf(
			"Restore it" to { restore( file ) },
			"Other backups" to { chooseBackup( backups ) { offerRestore( backups ) } },
			"Start a new world" to { startFresh = true; proceed() },
		) )
	}

	/** The save can't be played: nothing is deleted, and nothing happens to it before the player picks. */
	private fun recover( health: SaveStore.Health, backups: List<Pair<File, BackupInfo>> ) {
		val message = if( health is SaveStore.Health.Newer )
			"Your save was last used by a newer version of the app. Update the app to go on, or go back to a backup from before."
		else
			"Your save is damaged and can't be opened. Go back to a backup, or import a save you exported. " +
				"The damaged one is kept in the backup folder.\n(${( health as? SaveStore.Health.Damaged )?.why?.take( 200 )})"
		menu( message, listOfNotNull(
			backups.firstOrNull()?.let { ( file, info ) ->
				"Restore ${date( info.created )}: ${info.heroes()}" to { restore( file ) }
			},
			if( backups.size > 1 ) "Other backups" to { chooseBackup( backups ) { recover( health, backups ) } } else null,
			"Import a save" to { pickSave() },
			"Start a new world" to { confirmAbandon( health, backups ) },
			"Export logs" to { LogExport.ask( this ) },
		) )
	}

	private fun confirmAbandon( health: SaveStore.Health, backups: List<Pair<File, BackupInfo>> ) =
		menu( "Start with no characters? The save that can't be opened is kept in the backup folder.", listOf(
			"Back" to { recover( health, backups ) },
			"Start a new world" to {
				startFresh = true
				val error = runCatching { Saves.abandon( this ) }.exceptionOrNull()
				if( error == null ) proceed()
				else screen( "The save couldn't be put away. ${error.message}", "Back" ) { recover( health, backups ) }
			},
		) )

	private fun chooseBackup( backups: List<Pair<File, BackupInfo>>, back: () -> Unit ) = menu(
		if( backups.isEmpty() ) "There are no backups yet. One is made after each session with a character." else "Go back to which backup?",
		backups.map { ( file, info ) -> "${date( info.created )}: ${info.heroes()}" to { restore( file ) } } +
			( "Back" to back ),
	)

	private fun date( date: Date ) = DateFormat.getDateTimeInstance( DateFormat.MEDIUM, DateFormat.SHORT ).format( date )

	private fun onSaveAction( action: SettingsScreen.SaveAction ) {
		val name = "nostalre-save-${SimpleDateFormat( "yyyyMMdd-HHmm", Locale.ROOT ).format( Date() )}.zip"
		when( action ) {
			SettingsScreen.SaveAction.EXPORT -> pick( Intent( Intent.ACTION_CREATE_DOCUMENT ).addCategory( Intent.CATEGORY_OPENABLE )
				.setType( "application/zip" ).putExtra( Intent.EXTRA_TITLE, name ), REQUEST_EXPORT )
			SettingsScreen.SaveAction.IMPORT -> pickSave()
			SettingsScreen.SaveAction.RESTORE -> {
				busy = true
				thread( name = "backups" ) {
					val backups = Saves.restorable( this )
					runOnUiThread {
						busy = false
						chooseBackup( backups ) { showHub() }
					}
				}
			}
		}
	}

	// any type: file managers know neither .db nor every .zip
	private fun pickSave() = pick( Intent( Intent.ACTION_OPEN_DOCUMENT ).addCategory( Intent.CATEGORY_OPENABLE ).setType( "*/*" ), REQUEST_IMPORT )

	private fun pick( intent: Intent, request: Int ) {
		try {
			startActivityForResult( intent, request )
		} catch( e: ActivityNotFoundException ) {
			Toast.makeText( this, "This device has no file picker", Toast.LENGTH_LONG ).show()
		}
	}

	private fun export( to: Uri ) {
		thread( name = "export" ) {
			val message = runCatching { Saves.export( this, to ) }.fold(
				{ left -> "Save exported" + left.entries.joinToString( "" ) { ( world, why ) -> ", without the ${world.label} world. $why" } },
				{ error -> "The save was not exported. ${error.message}" },
			)
			runOnUiThread { Toast.makeText( this, message, Toast.LENGTH_LONG ).show() }
		}
	}

	/** Back to one of this world's own backups, already chosen from a list. */
	private fun restore( file: File ) = import( { mapOf( World.current( this ) to Saves.store( this ).inspect( file ) ) }, ask = false )

	/** Reads other saves with [inspect], [ask]s whether to replace the worlds' own, and does it with the servers stopped. */
	private fun import( inspect: () -> Map<World, SaveStore.Candidate>, ask: Boolean = true ) {
		busy = true
		loading( "Reading the save" )
		// whatever happens, setup's next step: it checks the save there is then
		val leave = { busy = false; proceed() }
		thread( name = "import" ) {
			val read = runCatching { inspect() }
			runOnUiThread {
				val candidates = read.getOrElse { error ->
					screen( error.message ?: error.toString(), "Back" ) { leave() }
					return@runOnUiThread
				}
				if( !ask )
					return@runOnUiThread replace( candidates, leave )
				val heroes = candidates.entries.joinToString( "\n" ) { ( world, candidate ) ->
					( if( World.choices( this ).size > 1 ) "${world.label}: " else "" ) +
						candidate.heroes.joinToString { "${it.name} (${it.job} ${it.level})" }.ifEmpty { "no characters" }
				}
				screen( "Replace your characters with the ones in this save?\n$heroes" +
					( candidates.values.firstNotNullOfOrNull { it.info }?.let { "\nFrom ${date( it.created )}, with its settings." } ?: "" ) +
					"\n\nYours are backed up first.", "Replace", "Cancel" to leave ) { replace( candidates, leave ) }
			}
		}
	}

	private fun replace( candidates: Map<World, SaveStore.Candidate>, leave: () -> Unit ) {
		loading( "Stopping servers" )
		ServerService.stop( this )
		thread( name = "replace" ) {
			val error = runCatching {
				if( !ServerService.awaitStopped() )
					throw SaveException( "The servers did not stop." )
				Saves.replace( this, candidates )
				// to where the characters are
				if( World.current( this ) !in candidates )
					World.switch( this, candidates.keys.first() )
			}.exceptionOrNull()
			runOnUiThread {
				if( error == null ) leave()
				else screen( "The save was not replaced. ${error.message}", "Back" ) { leave() }
			}
		}
	}

	/** To the other [world], once the player has read what that means. Staying, the servers [restart] if this one's settings changed. */
	private fun offerWorld( world: World, restart: Boolean ) {
		val back = "Stay in ${World.current( this ).label}" to { if( restart ) restartServers( 0 ) else showHub() }
		if( GameSession.open( this ) )
			return menu( "Your game is still open. Leave it first (its menu, then Exit): only one world runs at a time.", listOf( back ) )
		menu( "Go to the ${world.label} world?\n${world.about}\n\nIt has its own characters, settings and backups. " +
			"Those of the ${World.current( this ).label} world stay as they are until you come back.",
			listOf( "Go to ${world.label}" to { switchWorld( world ) }, back ) )
	}

	private fun switchWorld( world: World ) {
		busy = true
		loading( "Saving" )
		ServerService.stop( this )
		thread( name = "world" ) {
			val error = runCatching {
				if( !ServerService.awaitStopped() )
					throw SaveException( "The servers did not stop." )
				World.switch( this, world )
			}.exceptionOrNull()
			runOnUiThread {
				busy = false
				if( error != null )
					return@runOnUiThread screen( "Couldn't go to the ${world.label} world. ${error.message}", "Back" ) { showHub() }.let { }
				// decided about the other world's save
				startFresh = false
				skipBackup = false
				proceed()
			}
		}
	}

	/** The servers gave up: why, and what may help. */
	private fun showFailure( failure: ServerStatus.Failed ) {
		Ui.followGame( this )
		val gameDir = GameDir.get( this ) ?: return
		val again = {
			ServerService.start( this, gameDir )
			enter()
		}
		if( failure.reason == ServerStatus.Reason.PORT_TAKEN ) {
			menu( "Another app uses the game server's port (${failure.port}): maybe the other nostalRE app. Close it, then try again.",
				listOf( "Try again" to again, "Export logs" to { LogExport.ask( this ) } ) )
			return
		}
		val settings = ServerSettings.load( this )
		val ai = failure.name == "map-server" && settings[ServerSettings.AI]
		// any of the three reads them
		val own = ServerOverrides.of( this ).applied().files.isNotEmpty()
		menu( "The game server keeps stopping (${failure.name}). The last minute of play may be lost, your characters are not." +
			when {
				own -> " Your own server files may be the reason: try without them. They stay in your game folder, and you can turn them on again in the settings."
				ai -> " The AI players may be the reason: try without them. You can turn them on again in the settings."
				else -> ""
			},
			listOfNotNull(
				if( own ) "Start without your server files" to { ServerOverrides.setEnabled( this, false ); again() } else null,
				if( ai ) "Start without AI players" to { ServerSettings.save( this, settings.with( ServerSettings.AI, false ) ); again() } else null,
				"Try again" to again,
				"Export logs" to { LogExport.ask( this ) },
			) )
	}

	/** The character last played, 0 when it is not in the save any more. */
	private fun lastCharacter(): Int {
		val id = GameSession.character( this )
		return if( runCatching { Account.id( this )?.let { Characters.list( this, it ) }.orEmpty().any { it.id == id } }.getOrDefault( false ) ) id else 0
	}

	/** Into the game without the hub, until B says otherwise. */
	private fun continueWith( charId: Int ) =
		if( GameSession.open( this ) ) play( charId ) else play( charId, AtomicBoolean().also { stayed = it } )

	/** The hub, after what a new world still has to ask. */
	private fun enter() = when {
		Account.name( this ) == null -> askName()
		!PlayStyle.asked( this ) -> askStyle()
		else -> showHub()
	}

	private fun askStyle() {
		val styles = listOf( PlayStyle.RECOMMENDED ) + ( PlayStyle.entries - PlayStyle.RECOMMENDED )
		menu( "How do you want to play?\nYou can change all of it later, in the settings.", styles.map { style ->
			val label = SpannableStringBuilder( if( style == PlayStyle.RECOMMENDED ) "${style.label} (recommended)" else style.label )
				.append( "\n${style.about}", RelativeSizeSpan( 0.75f ), 0 )
			label to {
				val before = ServerSettings.load( this )
				val picked = style.apply( before )
				ServerSettings.save( this, picked )
				PlayStyle.markAsked( this )
				// the servers started with the settings from before
				if( picked == before ) showHub() else restartServers( 0 )
			}
		} )
	}

	private fun askName( error: String? = null ) {
		val input = EditText( this ).apply {
			hint = "Username"
			inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
			isSingleLine = true
			// inline, not the full screen landscape editor
			imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_ACTION_DONE
			textSize = 24f
			typeface = Ui.regular( this@MainActivity )
			gravity = Gravity.CENTER
			setTextColor( Ui.PARCHMENT )
			setHintTextColor( Ui.MUTED )
			backgroundTintList = android.content.res.ColorStateList.valueOf( Ui.PARCHMENT )
		}
		val layout = screen( error ?: "Choose a username: 4 to 23 letters, digits or _.", "Continue" ) {
			val name = input.text.toString().trim()
			if( !Account.NAME.matches( name ) )
				return@screen askName( "\"$name\" is not a valid username. Use 4 to 23 letters, digits or _." )
			busy = true
			thread( name = "account" ) {
				val error = runCatching { Account.setName( this, name ) }.exceptionOrNull()
				runOnUiThread {
					busy = false
					if( error == null )
						enter()
					else
						screen( "Couldn't save the username: ${error.message}", "Retry" ) { askName() }
				}
			}
		}
		layout.addView( input, 1, LinearLayout.LayoutParams( Ui.dp( this, 420f ), -2 ).apply { bottomMargin = Ui.dp( this@MainActivity, 24f ) } )
		input.requestFocus()
	}

	private fun showHub( selectId: Int = 0 ) {
		val selected = if( selectId != 0 ) selectId else GameSession.character( this )
		val hub = Hub( this, selected, { play( it ) }, { showHub( it ) }, { restartServers( it ) }, { id, remove ->
			if( remove ) removeEnglish( id ) else installEnglish( id )
		}, { onSaveAction( it ) }, { world, restart -> offerWorld( world, restart ) } )
		this.hub = hub
		setContentView( hub.view() )
	}

	/**
	 * Waits for the servers (still starting after an app start), then enters the game with [charId]; back to it if it
	 * is open. [stay] turning true meanwhile leaves it at the hub.
	 */
	private fun play( charId: Int, stay: AtomicBoolean? = null ) {
		// now: the screen may be touched while the servers start
		val pad = withPad
		if( GameSession.open( this ) )
			return NativeGame.start( this )
		fun waiting() {
			val layout = loading()
			if( stay != null )
				layout.addView( Ui.hint( this, listOf( "B" ), "Characters" ) { stayAtHub() },
					LinearLayout.LayoutParams( -2, -2 ).apply { topMargin = Ui.dp( this@MainActivity, 24f ) } )
		}
		val gameDir = GameDir.get( this ) ?: return proceed()
		busy = true
		// stopped (or stopping) from the notification, or given up on since: Play means start
		if( !ServerService.status.alive || ServerService.status is ServerStatus.Stopping )
			ServerService.start( this, gameDir )
		// with the servers up the game is there at once, and the hub stays for the way back
		if( stay != null || ServerService.status !== ServerStatus.Running )
			waiting()
		thread( name = "play" ) {
			val deadline = SystemClock.elapsedRealtime() + START_TIMEOUT_MS
			var stopped = 0L
			// by their status, not their ports: another app's servers could be the ones that answer
			while( ServerService.status !== ServerStatus.Running ) {
				if( stay?.get() == true )
					return@thread
				val status = ServerService.status
				val failed = status as? ServerStatus.Failed
				// stopped for a moment: between the end of the last run and the start that waited for it
				if( status.alive ) stopped = 0
				else if( stopped == 0L ) stopped = SystemClock.elapsedRealtime()
				if( failed != null || ( stopped > 0 && SystemClock.elapsedRealtime() - stopped > STOPPED_MS ) || SystemClock.elapsedRealtime() > deadline ) {
					runOnUiThread {
						if( stay?.get() == true )
							return@runOnUiThread
						stayed = null
						busy = false
						if( failed != null ) showFailure( failed )
						else screen( "The servers did not start. Logs: ${Paths( this ).logs}", "Retry", "Back" to { showHub( charId ) } ) { play( charId ) }
					}
					return@thread
				}
				Thread.sleep( 100 )
			}
			if( stay?.get() == true )
				return@thread
			// the game's config written here, off the main thread
			val prepared = when {
				!NativeGame.available( this ) -> Result.failure( IllegalStateException( "this APK has no game client" ) )
				else -> runCatching { NativeGame.prepare( this, gameDir, charId, pad ) }
			}
			runOnUiThread {
				if( stay?.get() == true )
					return@runOnUiThread
				stayed = null
				busy = false
				if( prepared.isSuccess )
					NativeGame.start( this )
				else
					screen( "Couldn't prepare the game: ${prepared.exceptionOrNull()?.message}", "Back" ) { showHub( charId ) }
			}
		}
	}

	/** B while the app goes straight into the game. */
	private fun stayAtHub() {
		stayed?.set( true )
		stayed = null
		busy = false
		showHub()
	}

	@Deprecated( "framework Activity API" )
	override fun onActivityResult( requestCode: Int, resultCode: Int, data: Intent? ) {
		super.onActivityResult( requestCode, resultCode, data )
		val uri = data?.data
		if( resultCode == RESULT_OK && uri != null && requestCode == REQUEST_EXPORT )
			return export( uri )
		if( resultCode == RESULT_OK && uri != null && requestCode == REQUEST_IMPORT )
			return import( { Saves.inspect( this, uri ) } )
		if( requestCode != REQUEST_DIR || resultCode != RESULT_OK || uri == null )
			return
		val dir = GameDir.fromTree( uri )
		// onResume follows and shows the next step
		val problem = if( dir == null ) "That folder cannot be read. Choose one on the device's storage." else GameDir.problem( dir )
		if( dir != null && problem == null ) {
			GameDir.set( this, dir )
			chooseDir = false
			dirError = null
			dirWarning = GameDir.warning( dir )
			offerEnglish = true
		} else {
			dirError = problem
		}
	}

	/** After a folder pick, English not installed: install it now, or later from the hub */
	private fun offerEnglish() {
		// busy: back from the credit link's browser, onResume must not run setup again (the offer is already used)
		busy = true
		val next = {
			busy = false
			enter()
		}
		screen( "Install English text? Items, skills and game text in English. It downloads ROenglishRE from GitHub " +
			"(about 100 MB) and converts it on this device.", "Install", "Not now" to next ) { installEnglish( 0 ) }
			.addView( SettingsScreen.credit( this ) )
	}

	/** Downloads and converts the English text, then restarts the servers so grf-server reads it */
	private fun installEnglish( selectId: Int ) {
		busy = true
		val text = Ui.text( this, 13f, Ui.DIM )
		loading( "Installing English text" ).addView( text, LinearLayout.LayoutParams( -2, -2 ).apply { topMargin = Ui.dp( this@MainActivity, 16f ) } )
		thread( name = "english" ) {
			EnglishText.install( this ).run { status ->
				runOnUiThread {
					when( status ) {
						is EnglishText.Status.Downloading -> status.progress.let { p ->
							text.text = if( p.totalFiles == 0 ) "Getting the file list…"
							else "Downloading English text: ${p.files}/${p.totalFiles} files · ${p.bytes / MB}/${p.totalBytes / MB} MB"
						}
						EnglishText.Status.Converting -> text.text = "Converting English text…"
						is EnglishText.Status.Installed -> restartServers( selectId )
						is EnglishText.Status.Failed -> {
							busy = false
							// back through a restart: it asks the username when there is none yet and applies settings saved
							// before the install
							screen( "English text was not installed: ${status.message}", "Retry", "Back" to { restartServers( selectId ) } ) {
								installEnglish( selectId )
							}
						}
						EnglishText.Status.NotInstalled -> Unit
					}
				}
			}
		}
	}

	private fun removeEnglish( selectId: Int ) {
		busy = true
		loading( "Removing English text" )
		thread( name = "english" ) {
			EnglishText.remove( EnglishText.Dirs( this ) )
			runOnUiThread { restartServers( selectId ) }
		}
	}

	/** Starts the servers again (with new rates) once the old ones have exited, then the hub; a retry screen if they hang. */
	private fun restartServers( selectId: Int ) {
		val gameDir = GameDir.get( this ) ?: return
		busy = true
		loading()
		ServerService.stop( this )
		thread( name = "restart" ) {
			val stopped = ServerService.awaitStopped()
			// Android refuses it to an app that went to the background meanwhile
			val refused = stopped && runCatching { ServerService.start( this, gameDir ) }.isFailure
			runOnUiThread {
				busy = false
				if( refused )
					screen( "The server starts again once you are back.", "Continue" ) { proceed() } // as onResume does
				else if( stopped && ( Account.name( this ) == null || !PlayStyle.asked( this ) ) )
					enter() // English installed from the first folder pick, before any username
				else if( stopped )
					showHub( selectId )
				else
					screen( "The server did not stop. Logs: ${Paths( this ).logs}", "Retry" ) { restartServers( selectId ) }
			}
		}
	}

	/** Stops the servers (grf-server must reopen with the new folder) and shows setup again. */
	private fun closeGame() {
		Ui.followGame( this )
		chooseDir = true
		busy = true
		loading( "Stopping servers" )
		ServerService.stop( this )
		thread( name = "stop" ) {
			// as long as it takes: proceed() starts them again
			while( !ServerService.awaitStopped() )
				continue
			runOnUiThread {
				busy = false
				proceed()
			}
		}
	}

	override fun dispatchTouchEvent( event: MotionEvent ): Boolean {
		withPad = false
		return super.dispatchTouchEvent( event )
	}

	// the hub's keys: a controller, Back
	override fun dispatchKeyEvent( event: KeyEvent ): Boolean {
		withPad = true
		if( hub?.onKey( event ) == true )
			return true
		if( stayed != null && event.keyCode in listOf( KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_BUTTON_START ) ) {
			// on the release, like the hub's own Back: it must not reach the hub as another press
			if( event.action == KeyEvent.ACTION_UP )
				stayAtHub()
			return true
		}
		return super.dispatchKeyEvent( event )
	}

	/** [page] on the ground of a screen, in the middle of it or, when it is longer, scrolling within its frame */
	private fun scrolling( page: LinearLayout ) = ScrollView( this ).apply {
		background = if( Ui.forge ) Forge.page( context ) else ColorDrawable( Ui.NIGHT )
		if( Ui.forge ) {
			val rail = Ui.dp( context, 14f )
			setPadding( 0, rail, 0, rail )
			// it also brings what the controller is on clear of that edge
			isVerticalFadingEdgeEnabled = true
			setFadingEdgeLength( rail )
		}
		isFillViewport = true
		addView( page )
	}

	/** A message over a list of choices, the first one in front; it scrolls when they are many */
	private fun menu( message: String, options: List<Pair<CharSequence, () -> Unit>> ) {
		hub = null
		val list = LinearLayout( this ).apply {
			orientation = LinearLayout.VERTICAL
			gravity = Gravity.CENTER
			setPadding( 48, 48, 48, 48 )
		}
		list.addView( Ui.text( this, 18f ).apply {
			text = message
			gravity = Gravity.CENTER
		}, LinearLayout.LayoutParams( Ui.dp( this, 560f ), -2 ).apply { bottomMargin = Ui.dp( this@MainActivity, 20f ) } )
		for( ( i, option ) in options.withIndex() )
			list.addView( Ui.text( this, 17f, if( i == 0 ) Ui.ON_GOLD else Ui.PARCHMENT ).apply {
				text = option.first
				gravity = Gravity.CENTER
				isFocusable = true
				isClickable = true
				background = Ui.focusable( this@MainActivity, if( i == 0 ) Ui.GOLD else Ui.SLATE )
				setPadding( Ui.dp( this@MainActivity, 24f ), Ui.dp( this@MainActivity, 12f ), Ui.dp( this@MainActivity, 24f ), Ui.dp( this@MainActivity, 12f ) )
				setOnClickListener { option.second() }
			}, LinearLayout.LayoutParams( Ui.dp( this, 480f ), -2 ).apply { bottomMargin = Ui.dp( this@MainActivity, 8f ) } )
		setContentView( scrolling( list ) )
		list.getChildAt( 1 )?.requestFocus()
	}

	/** Something is under way and there is nothing to choose: [Ui.loading] */
	private fun loading( title: String = "Loading" ): LinearLayout {
		hub = null
		return Ui.loading( this, title ).also { setContentView( it ) }
	}

	/** A message, a button doing [action], and [other]'s button under it */
	private fun screen( message: String, button: String? = null, other: Pair<String, () -> Unit>? = null, action: ( () -> Unit )? = null ): LinearLayout {
		hub = null
		val layout = LinearLayout( this ).apply {
			orientation = LinearLayout.VERTICAL
			gravity = Gravity.CENTER
			setPadding( 48, 48, 48, 48 )
		}
		layout.addView( Ui.text( this, 20f ).apply {
			text = message
			gravity = Gravity.CENTER
			// a long question needs the room for itself
			if( Ui.forge && message.length < CREST_ROOM ) {
				setCompoundDrawablesWithIntrinsicBounds( null, Forge.piece( this@MainActivity, Forge.Piece.CREST ), null, null )
				compoundDrawablePadding = Ui.dp( this@MainActivity, 16f )
			}
		}, LinearLayout.LayoutParams( Ui.dp( this, 560f ), -2 ).apply { bottomMargin = Ui.dp( this@MainActivity, 24f ) } )
		if( button != null && action != null )
			layout.addView( Ui.text( this, 20f, Ui.ON_GOLD ).apply {
				text = button
				gravity = Gravity.CENTER
				isFocusable = true
				isClickable = true
				background = Ui.focusable( this@MainActivity, Ui.GOLD )
				setPadding( Ui.dp( this@MainActivity, 32f ), Ui.dp( this@MainActivity, 14f ), Ui.dp( this@MainActivity, 32f ), Ui.dp( this@MainActivity, 14f ) )
				setOnClickListener { action() }
				requestFocus()
			} )
		if( other != null )
			layout.addView( Ui.text( this, 18f ).apply {
				text = other.first
				gravity = Gravity.CENTER
				isFocusable = true
				isClickable = true
				background = Ui.focusable( this@MainActivity, 0 )
				setPadding( Ui.dp( this@MainActivity, 32f ), Ui.dp( this@MainActivity, 12f ), Ui.dp( this@MainActivity, 32f ), Ui.dp( this@MainActivity, 12f ) )
				setOnClickListener { other.second() }
			}, LinearLayout.LayoutParams( -2, -2 ).apply { topMargin = Ui.dp( this@MainActivity, 8f ) } )
		// it scrolls when there is much to say: the buttons under it are the way on, and out
		setContentView( scrolling( layout ) )
		return layout
	}
}
