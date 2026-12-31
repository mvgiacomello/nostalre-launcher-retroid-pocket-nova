package io.github.siklyde.nostalre

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.SpannableStringBuilder
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import io.github.siklyde.nostalre.ServerSettings.Setting
import io.github.siklyde.nostalre.Ui.fit
import io.github.siklyde.nostalre.Ui.pad
import java.text.DateFormat
import kotlin.concurrent.thread

/**
 * The hub's settings, a screen like character creation's, in tabs: the server's ([ServerSettings.categories]), then
 * the app's own (what the account may do, [Account.Group]; the English text, [EnglishText]; the save, [Saves]). Server settings save
 * when the screen closes, [onClose] told whether they changed (the servers restart with them); the account's group saves at once.
 *
 * Controller: L1/R1 change tab, the D-pad goes up and down the rows and left and right changes the one it is on, A sets
 * it, Y puts the tab's settings back to the official ones, X leaves without saving, B or Start saves and goes back
 * ([Hub]). Touch: tap.
 */
class SettingsScreen(
	private val context: Context,
	private var group: Account.Group,
	/** Install / update (false) or remove (true) the English text: the settings are saved first, the servers restart */
	private val onEnglish: ( remove: Boolean ) -> Unit,
	private val onSave: ( SaveAction ) -> Unit,
	/** To another world: the settings are saved first, for this one, and restart tells whether they changed */
	private val onWorld: ( World, restart: Boolean ) -> Unit = { _, _ -> },
	/** What the servers say is wrong in the player's own files ([ServerOverrides]) */
	private val fileProblems: List<String> = emptyList(),
	private val onClose: ( changed: Boolean ) -> Unit,
) {
	/** What can be done with the save ([Saves]): a copy to keep, another one in its place, or an earlier one of this one (%s: the folder) */
	enum class SaveAction( val label: String, val button: String, val about: String ) {
		EXPORT( "Export the save", "Export", "Your characters and these settings, of every world, in one file: to keep or to take to another device." ),
		IMPORT( "Import a save", "Import", "Replaces your characters and settings with an exported save, or with a ragnarok.db. Yours are backed up first." ),
		RESTORE( "Automatic backups", "Backups", "Goes back to an automatic backup. They are in the \"%s\" folder, and stay there if you uninstall the app." ),
	}

	private val world = World.current( context )
	private val saved = ServerSettings.load( context )
	private val gameConfig = GameConfig.read( context )
	private var draft = saved
	private val ownFilesSaved = ServerOverrides.enabled( context )
	private var ownFiles = ownFilesSaved

	private val changed: Boolean get() = draft != saved || ownFiles != ownFilesSaved

	/** A tab: a server category (saved on leaving, the server restarting with it) or, without [settings], one of the app's. */
	private class Tab( val title: String, val about: String, val settings: List<Setting<*>>?, val rows: () -> List<Row> ) {
		lateinit var label: TextView
		lateinit var bar: View
		lateinit var header: View
		lateinit var page: View
		var built: List<Row> = emptyList()
	}

	private val tabs = listOf(
		Tab( "Play style", "How the world treats you. Each style sets a few of the settings in the next tabs; change any of them after.", emptyList() ) { styleRows() },
	) + ServerSettings.categories.map { category ->
		val settings = category.settings.filter { it.inWorld( world ) }
		Tab( category.title, category.about, settings ) { settings.map { settingRow( it ) } }
	} + listOfNotNull(
		// nothing to choose in an APK without the Classic servers
		if( World.choices( context ).size > 1 ) Tab( "World", "Two games in one, each with its own characters, settings and backups.", null ) { worldRows() } else null,
		Tab( "Look", "How the world looks, against how long the battery lasts, from your next game. The windows' look is in the game: Settings, Display, Window look.", null ) { lookRows() },
		Tab( "Account", "What you can do with commands typed in chat. Saved now; from your next game.", null ) { groupRows() + continueRow() },
		Tab( "Game text", "The language of the game's own text.", null ) { englishRows() },
		Tab( "Save", "Your characters: copies of them, and going back to one.", null ) { saveRows() },
		Tab( "Server files", "Your own scripts, items and settings for the servers, for those who know rAthena.", null ) { serverFileRows() },
		Tab( "Storage", "The room the game takes on this device.", null ) { storageRows() },
	)
	private var current = 0

	private val help = Ui.text( context, 13f ).apply { maxLines = 3 }
	private val back = Ui.hint( context, listOf( "B" ), "Back" ) { close() }
	private val backLabel = Ui.hintLabel( back )
	private val reset = Ui.hint( context, listOf( "Y" ), "Reset tab" ) { resetTab() }
	private val discard = Ui.hint( context, listOf( "X" ), "Discard" ) { discard() }
	private val account = Ui.text( context, 12f, Ui.DIM ).apply { text = Account.name( context ).orEmpty() }
	private val strip = LinearLayout( context ).apply { gravity = Gravity.CENTER_VERTICAL }
	private val stripScroll = HorizontalScrollView( context ).apply {
		isHorizontalScrollBarEnabled = false
		addView( strip )
	}
	private val pages = FrameLayout( context )
	private val refreshers = mutableListOf<() -> Unit>()

	fun view(): View {
		for( ( i, tab ) in tabs.withIndex() ) {
			if( i > 0 && tabs[i - 1].settings != null && tab.settings == null )
				strip.addView( View( context ).apply { setBackgroundColor( Ui.FAINT ) },
					LinearLayout.LayoutParams( Ui.dp( context, 1f ), Ui.dp( context, 18f ) ).apply { marginStart = Ui.dp( context, 8f ); marginEnd = Ui.dp( context, 8f ) } )
			strip.addView( tabHeader( tab, i ) )
			tab.built = tab.rows()
			wire( tab.built )
			tab.page = page( tab.built, if( tab.settings != null ) RESTART_NOTE else null )
			pages.addView( tab.page, FrameLayout.LayoutParams( -1, -1 ) )
		}
		val tabBar = LinearLayout( context ).apply {
			gravity = Gravity.CENTER_VERTICAL
			addView( Ui.glyph( context, "L1" ), LinearLayout.LayoutParams( -2, -2 ).apply { marginEnd = Ui.dp( context, 6f ) } )
			addView( stripScroll, LinearLayout.LayoutParams( 0, -2, 1f ) )
			addView( Ui.glyph( context, "R1" ), LinearLayout.LayoutParams( -2, -2 ).apply { marginStart = Ui.dp( context, 6f ) } )
		}
		val body = LinearLayout( context ).apply {
			orientation = LinearLayout.VERTICAL
			addView( tabBar, LinearLayout.LayoutParams( -1, -2 ).apply { bottomMargin = Ui.dp( context, 6f ) } )
			addView( pages, LinearLayout.LayoutParams( -1, 0, 1f ) )
			// above the buttons, the whole width: what a setting does takes more than the space beside them
			addView( help, LinearLayout.LayoutParams( -1, Ui.dp( context, 50f ) ).apply { topMargin = Ui.dp( context, 6f ) } )
		}
		select( 0, focus = false )
		return Ui.screen( context,
			Ui.breadcrumb( context, "CHARACTERS ›", "SETTINGS" ),
			account,
			body,
			Ui.hint( context, listOf( "✥" ), "choose, change" ),
			listOf( reset, discard, back ),
		)
	}

	/** The first row of the tab, so the controller starts on the screen (as character creation starts on the name). */
	fun focusFirst() = select( current )

	/** Opens the tab called [title] (the hub's way to one). */
	fun open( title: String ) = select( tabs.indexOfFirst { it.title == title }.coerceAtLeast( 0 ) )

	/** The screen's own buttons (the rows take the D-pad and A); false for the rest. */
	fun onKey( event: KeyEvent ): Boolean {
		val act: () -> Unit = when( event.keyCode ) {
			KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BUTTON_START, KeyEvent.KEYCODE_MENU -> { { close() } }
			KeyEvent.KEYCODE_BUTTON_X -> { { if( changed ) discard() } }
			KeyEvent.KEYCODE_BUTTON_Y -> { { resetTab() } }
			KeyEvent.KEYCODE_BUTTON_L1 -> { { select( ( current - 1 ).mod( tabs.size ) ) } }
			KeyEvent.KEYCODE_BUTTON_R1 -> { { select( ( current + 1 ).mod( tabs.size ) ) } }
			else -> return false
		}
		// on the press: the release of the Start press that opened the screen must not close it again
		if( event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 )
			act()
		return true
	}

	/** B, Back or Start: saves what changed and goes back. */
	fun close() {
		save()
		onClose( changed )
	}

	private fun save() {
		if( changed ) {
			ServerSettings.save( context, draft )
			ServerOverrides.setEnabled( context, ownFiles )
		}
	}

	/** X: back without the server settings changed here (the account is in already). */
	private fun discard() = onClose( false )

	/** Y: the tab's server settings back to the official ones. */
	private fun resetTab() {
		val settings = tabs[current].settings ?: return
		draft = draft.reset( settings )
		refresh()
	}

	private fun select( index: Int, focus: Boolean = true ) {
		current = index
		tabs.forEachIndexed { i, tab -> tab.page.visibility = if( i == index ) View.VISIBLE else View.GONE }
		refresh()
		val header = tabs[index].header
		stripScroll.post { stripScroll.smoothScrollTo( header.left - ( stripScroll.width - header.width ) / 2, 0 ) }
		if( focus )
			tabs[index].built.firstOrNull()?.requestFocus()
		help.text = tabs[index].about
	}

	private fun refresh() {
		refreshers.forEach { it() }
		val settings = tabs[current].settings
		reset.visibility = if( settings != null && !draft.atDefaults( settings ) ) View.VISIBLE else View.GONE
		discard.visibility = if( changed ) View.VISIBLE else View.GONE
		backLabel.text = if( changed ) "Save and restart server" else "Back"
		for( ( i, tab ) in tabs.withIndex() ) {
			val chosen = i == current
			tab.label.text = SpannableStringBuilder( tab.title.uppercase() ).apply {
				if( tab.settings != null && draft.differs( saved, tab.settings ) )
					append( " •", ForegroundColorSpan( Ui.ACCENT ), 0 )
			}
			tab.label.setTextColor( if( chosen ) Ui.PARCHMENT else Ui.DIM )
			tab.label.typeface = if( chosen ) Ui.bold( context ) else Ui.regular( context )
			tab.bar.visibility = if( Ui.forge ) View.GONE else if( chosen ) View.VISIBLE else View.INVISIBLE
			// the open tab's own plate glows
			if( Ui.forge )
				tab.header.background = Forge.choice( context, chosen )
		}
	}

	/** A tab's name over the bar that marks the open one; a tap opens it (the controller has L1/R1). */
	private fun tabHeader( tab: Tab, index: Int ) = LinearLayout( context ).apply {
		orientation = LinearLayout.VERTICAL
		gravity = Gravity.CENTER_HORIZONTAL
		isClickable = true
		background = Ui.focusable( context, 0, 8f )
		pad( context, 10f, 6f )
		tab.label = Ui.text( context, 13f, Ui.DIM ).apply { letterSpacing = 0.15f }
		tab.bar = View( context ).apply { background = Ui.rounded( context, Ui.ACCENT, 1f ) }
		addView( tab.label )
		addView( tab.bar, LinearLayout.LayoutParams( -1, Ui.dp( context, 2f ) ).apply { topMargin = Ui.dp( context, 4f ) } )
		setOnClickListener { select( index ) }
		tab.header = this
	}

	/** A tab's rows in two columns (one when they fit), then [note]. */
	private fun page( rows: List<Row>, note: String? ): View {
		val split = if( rows.size > ONE_COLUMN ) ( rows.size + 1 ) / 2 else rows.size
		fun column( part: List<View> ) = LinearLayout( context ).apply {
			orientation = LinearLayout.VERTICAL
			part.forEach { addView( it ) }
		}
		return ScrollView( context ).apply {
			isVerticalScrollBarEnabled = false
			// the rows are the stops: the page itself would take the focus once more between tabs
			isFocusable = false
			addView( LinearLayout( context ).apply {
				orientation = LinearLayout.VERTICAL
				addView( LinearLayout( context ).apply {
					addView( column( rows.take( split ) ), LinearLayout.LayoutParams( 0, -2, 1f ) )
					if( split < rows.size )
						addView( column( rows.drop( split ) ), LinearLayout.LayoutParams( 0, -2, 1f ).apply { marginStart = Ui.dp( context, 16f ) } )
				} )
				if( note != null )
					addView( Ui.text( context, 12f, Ui.DIM ).apply {
						text = note
						setPadding( Ui.dp( context, 10f ), Ui.dp( context, 8f ), 0, 0 )
					} )
			} )
		}
	}

	/**
	 * A line of a page the controller rests on: [label], then its control, with [below] under them. The D-pad's left and
	 * right go to [onSide] (-1, 1), A to [onPress].
	 */
	private inner class Row( label: String, val about: String, below: View? = null ) : LinearLayout( context ) {
		var onSide: ( Int ) -> Unit = {}
		var onPress: () -> Unit = {}
		val line = LinearLayout( context ).apply {
			gravity = Gravity.CENTER_VERTICAL
			minimumHeight = Ui.dp( context, 44f )
			addView( Ui.text( context, 15f ).fit( 11, 15 ).apply { text = label; gravity = Gravity.CENTER_VERTICAL }, LayoutParams( 0, Ui.dp( context, 24f ), 1f ) )
		}

		init {
			orientation = VERTICAL
			isFocusable = true
			background = Ui.row( context )
			setPadding( Ui.dp( context, 10f ), 0, Ui.dp( context, 6f ), if( below != null ) Ui.dp( context, 6f ) else 0 )
			addView( line )
			if( below != null )
				addView( below )
			setOnFocusChangeListener { _, focused -> if( focused ) help.text = about.ifEmpty { tabs[current].about } }
		}
	}

	/** Up and down go through [rows] in order, across the columns; left, right and A to the row. */
	private fun wire( rows: List<Row> ) = rows.forEachIndexed { i, row ->
		row.setOnKeyListener { _, code, event ->
			val down = event.action == KeyEvent.ACTION_DOWN
			when( code ) {
				KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
					if( down )
						rows.getOrNull( i + if( code == KeyEvent.KEYCODE_DPAD_UP ) -1 else 1 )?.requestFocus()
					true
				}
				KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
					// held: keeps stepping
					if( down )
						row.onSide( if( code == KeyEvent.KEYCODE_DPAD_LEFT ) -1 else 1 )
					true
				}
				KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
					if( down && event.repeatCount == 0 )
						row.onPress()
					true
				}
				else -> false
			}
		}
	}

	private fun settingRow( setting: Setting<*> ): Row = when( setting ) {
		is ServerSettings.Step -> stepRow( setting.label, setting.help, setting.stepsIn( world ), setting.default, setting.format,
			{ draft[setting] } ) { draft = draft.with( setting, it ) }
		is ServerSettings.Toggle -> toggleRow( setting.label, setting.help, { draft[setting] } ) { draft = draft.with( setting, it ) }
	}

	/** A choice of [steps]: its name, then ‹ the value as [show]s it ›, highlighted off the [usual] one; A goes round. */
	private fun stepRow(
		label: String, about: String, steps: List<Int>, usual: Int, show: ( Int ) -> String,
		get: () -> Int, set: ( Int ) -> Unit,
	): Row {
		val row = Row( label, about )
		// as wide as its longest value needs, up to what a column of two has beside the name
		val value = Ui.text( context, 17f, typeface = Ui.bold( context ) )
		val width = steps.maxOf { value.paint.measureText( show( it ) ) }.toInt() + Ui.dp( context, 8f )
		value.fit( 11, 17 ).gravity = Gravity.CENTER
		fun step( by: Int ) {
			val at = ( steps.indexOf( get() ).coerceAtLeast( 0 ) + by ).coerceIn( steps.indices )
			set( steps[at] )
			refresh()
		}
		val down = arrow( "‹", about ) { step( -1 ) }
		val up = arrow( "›", about ) { step( 1 ) }
		row.onSide = { step( it ) }
		row.onPress = {
			set( steps[( steps.indexOf( get() ) + 1 ) % steps.size] )
			refresh()
		}
		refreshers += {
			val v = get()
			value.text = show( v )
			value.setTextColor( if( v == usual ) Ui.PARCHMENT else Ui.ACCENT )
			down.alpha = if( v == steps.first() ) 0.35f else 1f
			up.alpha = if( v == steps.last() ) 0.35f else 1f
		}
		row.line.addView( down, square() )
		row.line.addView( value, LinearLayout.LayoutParams( width.coerceIn( Ui.dp( context, 60f ), Ui.dp( context, 80f ) ), Ui.dp( context, 28f ) ) )
		row.line.addView( up, square() )
		return row
	}

	/** An on/off choice: its name, then the two pills, the chosen one banded; left picks On, right Off, A flips. */
	private fun toggleRow( label: String, about: String, get: () -> Boolean, set: ( Boolean ) -> Unit ): Row {
		val row = Row( label, about )
		fun pick( value: Boolean ) {
			if( get() != value ) {
				set( value )
				refresh()
			}
		}
		val pills = listOf( true to "On", false to "Off" ).map { ( value, text ) ->
			value to pill( text ) {
				help.text = about
				pick( value )
			}
		}
		row.onSide = { pick( it < 0 ) }
		row.onPress = { pick( !get() ) }
		refreshers += { pills.forEach { ( value, pill ) -> pill.background = Ui.choice( context, value == get() ) } }
		pills.forEach { ( _, pill ) ->
			row.line.addView( pill, LinearLayout.LayoutParams( Ui.dp( context, 60f ), Ui.dp( context, 34f ) ).apply { marginStart = Ui.dp( context, 4f ) } )
		}
		return row
	}

	/** Something to do: its name, a [button] for it (A or a tap), and how it stands [below]. */
	private fun actionRow( label: String, about: String, button: String, below: View? = null, act: ( TextView ) -> Unit ): Row {
		val row = Row( label, about, below )
		val pill = pill( button ) {
			help.text = about
			act( it )
		}
		pill.background = Ui.choice( context, true )
		row.onPress = { act( pill ) }
		row.line.addView( pill, LinearLayout.LayoutParams( -2, Ui.dp( context, 34f ) ) )
		return row
	}

	/** One of a few to choose from: its name over [about], and a pill saying whether it is the [chosen] one (A or a tap picks it). */
	private fun pickRow( label: String, about: String, chosen: () -> Boolean, pick: () -> Unit ): Row {
		val row = Row( label, "", Ui.text( context, 13f, Ui.DIM ).apply { text = about } )
		val pill = pill( "" ) { pick() }
		row.onPress = pick
		refreshers += {
			pill.text = if( chosen() ) "Chosen" else "Choose"
			pill.background = Ui.choice( context, chosen() )
		}
		row.line.addView( pill, LinearLayout.LayoutParams( Ui.dp( context, 96f ), Ui.dp( context, 34f ) ) )
		return row
	}

	private fun pill( label: String, onClick: ( TextView ) -> Unit ) = Ui.text( context, 14f ).apply {
		text = label
		maxLines = 1
		gravity = Gravity.CENTER
		isClickable = true
		pad( context, 16f, 0f )
		setOnClickListener { onClick( this ) }
	}

	/** The group goes to the account at once; not saved, the choice shows what the account still has. */
	private fun setGroup( picked: Account.Group ) {
		val before = group
		group = picked
		refresh()
		thread( name = "group" ) {
			if( runCatching { Account.setGroup( context, picked ) }.isFailure )
				help.post {
					group = before
					refresh()
					help.text = "It was not saved: the save database is busy. Try again."
				}
		}
	}

	private fun groupRows() = Account.Group.entries.map { group ->
		pickRow( group.label, group.about, { this.group == group } ) { setGroup( group ) }
	}

	private fun continueRow() = toggleRow( "Continue at once",
		"Starting the app goes straight into the game with the character you played last. B while it starts brings you here.",
		{ GameSession.continues( context ) } ) { GameSession.setContinues( context, it ) }

	private fun lookRows() = Look.entries.map { look ->
		pickRow( look.label, look.about, { GameConfig.look( context, gameConfig ) == look } ) {
			GameConfig.pickLook( context, look )
			refresh()
		}
	} + stepRow( "Frame rate", "Frames a second, with the screen's refresh rate to match. 120 is the smoothest and drains the battery fastest; Enhanced gets to about 85.",
		GameConfig.FRAME_RATES, 60, { "$it" }, { GameConfig.frameRate( context ) } ) { GameConfig.setFrameRate( context, it ) } +
		toggleRow( "Touch controls", "The stick and buttons on the screen when you play by finger. Off: only taps on windows and the ground. " +
			"Without a controller there is then no skill bar, camera or sitting down.",
			{ GameConfig.touchControls( context, gameConfig ) } ) { GameConfig.pickTouchControls( context, it ) }

	private fun worldRows() = World.choices( context ).map { world ->
		pickRow( world.label, world.about, { this.world == world } ) {
			if( world != this.world ) {
				save()
				onWorld( world, changed )
			}
		}
	}

	/** Whether the player's own files are used, which ones, and what is wrong with them. */
	private fun serverFileRows(): List<Row> {
		val applied = ServerOverrides.of( context ).applied()
		fun list( lines: List<String>, color: Int = Ui.DIM ) = Ui.text( context, 12f, color ).apply {
			text = ( lines.take( LISTED ) + if( lines.size > LISTED ) listOf( "and ${lines.size - LISTED} more" ) else emptyList() ).joinToString( "\n" )
		}
		val folder = "${GameDir.picked( context )?.path.orEmpty()}/${ServerOverrides.FOLDER}"
		return listOfNotNull(
			toggleRow( "Use my server files", "Files in npc, db/import and conf/import of that folder go over the app's own at every start of the server, " +
				"except where a setting here says otherwise. A new script in npc is loaded by itself.", { ownFiles } ) { ownFiles = it },
			Row( "The folder", "In your game folder. It is only read; make it yourself to use it.", list( listOf( folder ) ) ),
			if( fileProblems.isNotEmpty() ) Row( "Problems: ${fileProblems.size}", "What the server said about them at its last start. The rest of your files is in use.", list( fileProblems, Ui.ERROR ) ) else null,
			Row( "In use: ${applied.files.size}", "Your files as of the last start of the server. Restart it to have changes read.", if( applied.files.isEmpty() ) null else list( applied.files ) ),
		)
	}

	/** The room each part takes, counted in the background, and the way to another game folder. */
	private fun storageRows(): List<Row> {
		fun size() = Ui.text( context, 15f, typeface = Ui.bold( context ) ).apply { text = "…" }
		fun note( value: String ) = Ui.text( context, 12f, Ui.DIM ).apply { text = value }
		val ( game, app, backups ) = List( 3 ) { size() }
		val gameNote = note( GameDir.picked( context )?.path.orEmpty() )
		val appNote = note( "Characters, game server, English text and logs" )
		thread( name = "storage" ) {
			val use = runCatching { Storage.use( context ) }.getOrNull()
			help.post {
				if( use == null ) {
					listOf( game, app, backups ).forEach { it.text = "?" }
					return@post
				}
				game.text = Storage.show( use.game )
				app.text = Storage.show( use.app )
				backups.text = Storage.show( use.backups )
				gameNote.append( "\n${Storage.show( use.gameFree )} free there" )
				appNote.append( "\n${Storage.show( use.appFree )} free on the device" )
				if( Saves.lowSpace( context ) )
					appNote.setTextColor( Ui.ERROR )
			}
		}
		fun row( label: String, about: String, value: View, below: View ) = Row( label, about, below ).apply { line.addView( value ) }
		return listOf(
			row( "Game files", "Yours, only ever read. A opens the folder picker, for when you move them.", game, gameNote ).apply {
				onPress = {
					// the servers start anew with the folder: what was picked here goes along
					save()
					context.startActivity( GameSession.chooseFolderIntent( context ) )
				}
				line.addView( pill( "Change" ) { onPress() }.apply { background = Ui.choice( context, true ) },
					LinearLayout.LayoutParams( -2, Ui.dp( context, 34f ) ).apply { marginStart = Ui.dp( context, 12f ) } )
			},
			row( "The app", "Removing the English text (Game text) frees the most of it.", app, appNote ),
			row( "Backups", "In the \"${Saves.folder( context.packageName )}\" folder. Old ones are deleted by themselves.", backups, note( "Automatic backups of your characters" ) ),
		)
	}

	/** The styles, then what the picks are when they are none of them. */
	private fun styleRows() = PlayStyle.entries.map { style ->
		pickRow( style.label + if( style == PlayStyle.RECOMMENDED ) " (recommended)" else "", style.about, { PlayStyle.of( draft ) == style } ) {
			draft = style.apply( draft )
			refresh()
		}
	}

	/** Install, Update or neither, then Remove once it is there; the translation's credit below. */
	private fun englishRows(): List<Row> {
		val status = EnglishText.status( EnglishText.Dirs( context ) )
		val about = "Item, skill and game text in English: downloads ROenglishRE (about 100 MB) and converts it. " +
			"${EnglishText.CREDIT}, ${EnglishText.LINK}"
		fun act( remove: Boolean ) {
			save()
			onEnglish( remove )
		}
		val installed = status as? EnglishText.Status.Installed
			?: return listOf( actionRow( "English text: not installed", about, "Install", credit( context ) ) { act( false ) } )
		return listOfNotNull(
			// only when this app would install something else than what is there: else it would fetch the same 100 MB
			if( EnglishText.outdated( context ) ) actionRow( "A newer translation", about, "Update" ) { act( false ) } else null,
			actionRow( "English text: installed (ROenglishRE ${installed.sha.take( 7 )})",
				"Goes back to the text in your game files. Getting the English text back is a 100 MB download.", "Remove", credit( context ) ) { button ->
				// getting it back costs a 100 MB download: Remove takes a second press
				if( button.text != CONFIRM_REMOVE )
					button.text = CONFIRM_REMOVE
				else
					act( true )
			},
		)
	}

	/** What can be done with the save; when it was last backed up under the backups. */
	private fun saveRows(): List<Row> {
		val ( last, error ) = Saves.lastBackup( context )
		val state = Ui.text( context, 12f, if( error != null ) Ui.ERROR else Ui.DIM ).apply {
			text = when {
				error != null -> "The last backup failed. $error"
				last != null -> "Last one: ${DateFormat.getDateTimeInstance( DateFormat.MEDIUM, DateFormat.SHORT ).format( last )}"
				else -> "One is made after each session"
			}
		}
		return SaveAction.entries.map { action ->
			actionRow( action.label, action.about.format( Saves.folder( context.packageName ) ), action.button, state.takeIf { action == SaveAction.RESTORE } ) { onSave( action ) }
		}
	}

	/** ‹ or ›: a round touch target (the controller steps with the D-pad on the row). */
	private fun arrow( label: String, about: String, onClick: () -> Unit ) = Ui.text( context, 20f, Ui.ACCENT ).apply {
		text = label
		gravity = Gravity.CENTER
		isClickable = true
		background = Ui.focusable( context, 0x14FFFFFF, 18f )
		setOnClickListener {
			help.text = about
			onClick()
		}
	}

	private fun square() = LinearLayout.LayoutParams( Ui.dp( context, 34f ), Ui.dp( context, 34f ) )

	companion object {
		/** Of the player's server files, before "and more" */
		private const val LISTED = 8
		private const val CONFIRM_REMOVE = "Press again to remove"
		private const val RESTART_NOTE = "Takes effect when you leave this screen: the server restarts with it. Your characters keep everything."
		/** More rows than this go in two columns */
		private const val ONE_COLUMN = 4

		/** "Translation: ROenglishRE by llchrisll", opening the repository when tapped */
		fun credit( context: Context ) = Ui.text( context, 11f, Ui.DIM ).apply {
			text = "${EnglishText.CREDIT} · ${EnglishText.LINK.removePrefix( "https://" )}"
			isClickable = true
			setOnClickListener {
				runCatching { context.startActivity( Intent( Intent.ACTION_VIEW, Uri.parse( EnglishText.LINK ) ) ) }
			}
		}
	}
}
