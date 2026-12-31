package io.github.siklyde.nostalre

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.File

/**
 * The app's screens laid out as on the Nova (1280x960 at 320 dpi: 640x480 dp) with Android's own text measuring. Each
 * is also drawn into build/screens, to look at.
 */
@RunWith( RobolectricTestRunner::class )
@Config( qualifiers = "w640dp-h480dp-land-xhdpi", shadows = [AllFilesEnvironment::class] )
@GraphicsMode( GraphicsMode.Mode.NATIVE )
open class ScreensTest {
	/** Of the game, which these screens take over */
	protected open val forge = false
	private val picture get() = if( forge ) "forge-" else ""
	private lateinit var activity: Activity
	private lateinit var root: View

	@Before fun anActivity() {
		// as with the controller: a focusable view only takes the focus out of touch mode
		androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().setInTouchMode( false )
		activity = Robolectric.buildActivity( Activity::class.java ).setup().get()
		activity.applicationInfo.nativeLibraryDir = "/none"
		GameConfig.file( activity ).apply { parentFile!!.mkdirs() }.writeText( """{"ui_theme": "${if( forge ) "Forge" else "Plain"}"}""" )
		Ui.followGame( activity )
		assertEquals( forge, Ui.forge )
	}

	private fun show( view: View ) {
		root = view
		activity.setContentView( view )
		layOut()
	}

	private fun layOut() {
		repeat( 3 ) {
			ShadowLooper.idleMainLooper()
			root.measure( View.MeasureSpec.makeMeasureSpec( 1280, View.MeasureSpec.EXACTLY ), View.MeasureSpec.makeMeasureSpec( 960, View.MeasureSpec.EXACTLY ) )
			root.layout( 0, 0, 1280, 960 )
		}
	}

	private fun draw( name: String ) {
		layOut()
		val bitmap = Bitmap.createBitmap( 1280, 960, Bitmap.Config.ARGB_8888 )
		root.draw( Canvas( bitmap ) )
		File( "build/screens" ).apply { mkdirs() }.resolve( "$picture$name.png" ).outputStream().use { bitmap.compress( Bitmap.CompressFormat.PNG, 100, it ) }
	}

	private fun texts( view: View = root ): List<TextView> = when {
		view.visibility != View.VISIBLE -> emptyList()
		view is TextView -> listOf( view )
		view is ViewGroup -> ( 0 until view.childCount ).flatMap { texts( view.getChildAt( it ) ) }
		else -> emptyList()
	}

	private fun text( value: String ) = texts().first { it.text.toString() == value }

	/** Nothing is cut off sideways, and what must be one line is one. */
	private fun fits( what: String ) {
		for( view in texts().filter { it.text.isNotEmpty() && it.layout != null } ) {
			val layout = view.layout
			val room = view.width - view.totalPaddingLeft - view.totalPaddingRight
			for( line in 0 until layout.lineCount )
				assertTrue( "$what: \"${view.text}\" is ${layout.getLineMax( line )} wide in $room", layout.getLineMax( line ) <= room + 1 )
			assertTrue( "$what: \"${view.text}\" broken inside a word", ( 0 until layout.lineCount - 1 ).all { line ->
				layout.getLineEnd( line ).let { end -> view.text[end - 1].isWhitespace() || view.text[end].isWhitespace() || view.text[end - 1] in "-/" }
			} )
		}
	}

	private fun press( screen: SettingsScreen, key: Int ) {
		if( !screen.onKey( KeyEvent( KeyEvent.ACTION_DOWN, key ) ) )
			root.findFocus()!!.dispatchKeyEvent( KeyEvent( KeyEvent.ACTION_DOWN, key ) )
		layOut()
	}

	private var closed: Boolean? = null

	private fun open( screen: SettingsScreen, tab: String ) {
		screen.open( tab )
		layOut()
	}

	private fun settings() = SettingsScreen( activity, Account.Group.ADVENTURER, { }, { } ) { closed = it }.also {
		show( it.view() )
		it.focusFirst()
	}

	@Test fun everySettingsTabFits() {
		val screen = settings()
		val seen = mutableSetOf<String>()
		while( true ) {
			val tab = texts().first { it.typeface == Ui.bold( activity ) && it.letterSpacing == 0.15f }.text.toString()
			if( !seen.add( tab ) )
				break
			draw( "settings-${seen.size}-${tab.lowercase().replace( ' ', '-' )}" )
			fits( "settings, $tab" )
			press( screen, KeyEvent.KEYCODE_BUTTON_R1 )
		}
		assertTrue( "$seen", seen.size > 6 )
	}

	private fun bothWorlds() {
		val libs = java.nio.file.Files.createTempDirectory( "lib" ).toFile().apply { deleteOnExit() }
		listOf( "login-server", "char-server", "map-server" ).forEach { File( libs, World.CLASSIC.program( it ) ).writeText( "" ) }
		activity.applicationInfo.nativeLibraryDir = libs.path
	}

	@Test fun aQuestionFits() {
		val dialog = Ui.show( android.app.AlertDialog.Builder( activity, android.R.style.Theme_DeviceDefault_Dialog_Alert )
			.setTitle( "Delete ${"W".repeat( 23 )}?" )
			.setMessage( "${"W".repeat( 23 )} and everything they carry will be gone for good." )
			.setNegativeButton( "Keep", null )
			.setPositiveButton( "Delete" ) { _, _ -> } )
		val no = dialog.getButton( android.app.AlertDialog.BUTTON_NEGATIVE )
		root = dialog.window!!.decorView
		layOut()
		no.requestFocus()
		draw( "question" )
		assertEquals( listOf( "Keep", "Delete" ), texts().filter { it.isClickable }.map { it.text.toString() } )
		assertTrue( "${no.width}x${no.height}", no.height >= Ui.dp( activity, 36f ) )
	}

	/** Where the starting servers are waited for, the longest there is to say. */
	@Test fun theStartFits() {
		val main = Robolectric.buildActivity( MainActivity::class.java ).create().get()
		MainActivity::class.java.declaredMethods.first { it.name == "screen" && it.parameterCount == 4 }.apply { isAccessible = true }
			.invoke( main, "The app was updated, and your save should be backed up before it is opened. No room is left on the device.",
				"Try again", "Continue without a backup" to { }, { } )
		root = main.findViewById<ViewGroup>( android.R.id.content ).getChildAt( 0 )
		draw( "start" )
		fits( "start" )
		assertTrue( "all in sight", texts().all { it.isLaidOut && it.top >= 0 && it.bottom <= 960 } )
	}

	/** The question before a save is replaced names everyone in it: the way out of it stays there however many they are. */
	@Test fun aLongQuestionKeepsItsWayOut() {
		val main = Robolectric.buildActivity( MainActivity::class.java ).create().get()
		MainActivity::class.java.declaredMethods.first { it.name == "screen" && it.parameterCount == 4 }.apply { isAccessible = true }
			.invoke( main, "Replace your characters?\n" + List( 14 ) { "Bartholomew$it, Dragon Knight 200" }.joinToString( "\n" ), "Replace", "Cancel" to { }, { } )
		root = main.findViewById<ViewGroup>( android.R.id.content ).getChildAt( 0 )
		// that activity is not on the screen: only there does a view take the focus
		( root.parent as ViewGroup ).removeView( root )
		show( root )
		draw( "long-question" )
		val cancel = text( "Cancel" )
		assertTrue( "${cancel.height} high", cancel.height >= Ui.dp( activity, 40f ) )
		assertTrue( "the pad reaches it", cancel.requestFocus() )
		layOut()
		val seen = android.graphics.Rect()
		assertTrue( cancel.getGlobalVisibleRect( seen ) )
		assertEquals( cancel.height, seen.height() )
	}

	/** Reached with the D-pad alone: L2 in the hub is only the short way. */
	@Test fun theWorldTabIsThereWithTheClassicServers() {
		assertFalse( settings().let { texts().any { it.text.toString() == "WORLD" } } )
		bothWorlds()
		var picked: Pair<World, Boolean>? = null
		val screen = SettingsScreen( activity, Account.Group.ADVENTURER, { }, { }, { world, restart -> picked = world to restart } ) { closed = it }
		show( screen.view() )
		open( screen, "World" )
		draw( "settings-world" )
		fits( "world" )
		press( screen, KeyEvent.KEYCODE_BUTTON_A )
		assertEquals( "it is in Renewal already", null, picked )
		press( screen, KeyEvent.KEYCODE_DPAD_DOWN )
		press( screen, KeyEvent.KEYCODE_BUTTON_A )
		assertEquals( World.CLASSIC to false, picked )
		open( screen, "Rates" )
		press( screen, KeyEvent.KEYCODE_DPAD_RIGHT )
		open( screen, "World" )
		press( screen, KeyEvent.KEYCODE_DPAD_DOWN )
		press( screen, KeyEvent.KEYCODE_BUTTON_A )
		assertEquals( "with settings the servers have yet to take", World.CLASSIC to true, picked )
	}

	@Test fun everyClassicSettingFits() {
		bothWorlds()
		World.switch( activity, World.CLASSIC )
		val screen = settings()
		open( screen, "NPCs" )
		assertTrue( texts().any { it.text.toString() == "Job Master" } )
		assertFalse( texts().any { it.text.toString() == "Booster Event" } )
		open( screen, "Extras" )
		repeat( 9 ) { press( screen, KeyEvent.KEYCODE_DPAD_RIGHT ) }
		assertTrue( "the last season there is", texts().any { it.text.toString() == "Valentine" } )
		draw( "settings-classic-extras" )
		fits( "classic extras" )
	}

	/** One screen for every wait. */
	@Test fun theLoadingScreenIsCentred() {
		for( title in listOf( "Loading", "Installing English text" ) ) {
			show( Ui.loading( activity, title ) )
			draw( "loading-${title.length}" )
			fits( title )
			val heading = text( title.uppercase() )
			assertEquals( 640f, heading.x + heading.width / 2f, 2f )
			val bar = ( root as ViewGroup ).run { getChildAt( childCount - 1 ) }
			assertEquals( 640f, bar.x + bar.width / 2f, 2f )
		}
	}

	/** The files in use and what the server said about them; turning them off restarts the servers without them. */
	@Test fun theServerFilesTabSaysWhatIsWrong() {
		val own = File( activity.cacheDir, "server_override/npc/mine" ).apply { mkdirs() }
		repeat( 12 ) { File( own, "a_script_with_quite_a_long_name_to_read_$it.txt" ).writeText( "" ) }
		Paths( activity ).server.mkdirs()
		ServerOverrides.of( activity ).apply( File( activity.cacheDir, "server_override" ) )
		val problems = listOf( "npc/mine/a_script_with_quite_a_long_name_to_read_1.txt, line 3: parse_line: expect command, missing function name or calling undeclared function" )
		val screen = SettingsScreen( activity, Account.Group.ADVENTURER, { }, { }, { _, _ -> }, problems ) { closed = it }
		show( screen.view() )
		open( screen, "Server files" )
		draw( "settings-server-files" )
		assertTrue( texts().any { it.text.toString() == "In use: 12" } )
		assertTrue( texts().any { "and 4 more" in it.text } )
		assertTrue( texts().any { "line 3" in it.text } )
		press( screen, KeyEvent.KEYCODE_BUTTON_A )
		press( screen, KeyEvent.KEYCODE_BUTTON_B )
		assertEquals( true, closed )
		assertFalse( ServerOverrides.enabled( activity ) )
	}

	/** The way out of a script that keeps the servers from starting. */
	@Test fun aFailureOffersToStartWithoutTheServerFiles() {
		val main = Robolectric.buildActivity( MainActivity::class.java ).create().get()
		main.applicationInfo.nativeLibraryDir = "/none"
		GameDir.set( main, java.nio.file.Files.createTempDirectory( "game" ).toFile().also { File( it, "data.grf" ).writeBytes( "Event Horizon".toByteArray().copyOf( 46 ).also { header -> header[43] = 3 } ) } )
		val own = File( main.cacheDir, "server_override" )
		File( own, "npc" ).mkdirs()
		File( own, "npc/bad.txt" ).writeText( "" )
		Paths( main ).server.mkdirs()
		ServerOverrides.of( main ).apply( own )
		MainActivity::class.java.getDeclaredMethod( "showFailure", ServerStatus.Failed::class.java ).apply { isAccessible = true }
			.invoke( main, ServerStatus.Failed( "map-server", ServerStatus.Reason.KEEPS_STOPPING, 5121 ) )
		root = main.findViewById<ViewGroup>( android.R.id.content ).getChildAt( 0 )
		draw( "failure-server-files" )
		fits( "failure" )
		val first = texts().first { it.isClickable }
		assertEquals( "Start without your server files", first.text.toString() )
		first.performClick()
		assertFalse( ServerOverrides.enabled( main ) )
	}

	@Test fun theRoomEachPartTakesIsCounted() {
		val screen = settings()
		open( screen, "Storage" )
		val deadline = System.nanoTime() + 20_000_000_000
		while( texts().any { it.text.toString() == "…" } ) {
			assertTrue( "still counting", System.nanoTime() < deadline )
			Thread.sleep( 20 )
			layOut()
		}
		assertTrue( texts().any { "free on the device" in it.text } )
		draw( "settings-storage-counted" )
		fits( "storage" )
	}

	@Test fun thePadStepsSavesAndResets() {
		val screen = settings()
		open( screen, "Rates" )
		press( screen, KeyEvent.KEYCODE_DPAD_RIGHT )
		assertTrue( texts().any { it.text.toString() == "Save and restart server" } )
		press( screen, KeyEvent.KEYCODE_BUTTON_Y )
		assertFalse( "back at the official ones", texts().any { it.text.toString() == "Save and restart server" } )
		press( screen, KeyEvent.KEYCODE_DPAD_RIGHT )
		press( screen, KeyEvent.KEYCODE_BUTTON_START )
		assertEquals( true, closed )
		assertFalse( ServerSettings.load( activity ) == ServerSettings.defaults )
	}

	/** Choosing another game folder leaves the screen, and starts the servers anew: the settings go along. */
	@Test fun changingTheFolderKeepsWhatWasPicked() {
		val screen = settings()
		open( screen, "Rates" )
		press( screen, KeyEvent.KEYCODE_DPAD_RIGHT )
		open( screen, "Storage" )
		press( screen, KeyEvent.KEYCODE_BUTTON_A )
		assertEquals( 2, ServerSettings.load( activity )[ServerSettings.BASE_EXP] )
	}

	@Test fun discardSavesNothing() {
		val screen = settings()
		open( screen, "Rates" )
		press( screen, KeyEvent.KEYCODE_DPAD_RIGHT )
		press( screen, KeyEvent.KEYCODE_BUTTON_X )
		assertEquals( false, closed )
		assertEquals( ServerSettings.defaults, ServerSettings.load( activity ) )
	}

	@Test fun choosingAStyleSetsItsRates() {
		val screen = settings()
		press( screen, KeyEvent.KEYCODE_DPAD_DOWN )
		press( screen, KeyEvent.KEYCODE_BUTTON_A )
		assertEquals( listOf( "Choose", "Chosen", "Choose" ), texts().map { it.text.toString() }.filter { it.startsWith( "Cho" ) } )
		draw( "settings-style-chosen" )
		press( screen, KeyEvent.KEYCODE_BUTTON_B )
		assertEquals( true, closed )
		assertEquals( PlayStyle.SOLO, PlayStyle.of( ServerSettings.load( activity ) ) )
	}

	@Test fun aLookIsKeptForTheNextGame() {
		val screen = settings()
		open( screen, "Look" )
		press( screen, KeyEvent.KEYCODE_DPAD_DOWN )
		press( screen, KeyEvent.KEYCODE_DPAD_DOWN )
		press( screen, KeyEvent.KEYCODE_BUTTON_A )
		assertEquals( Look.BATTERY, GameConfig.look( activity ) )
		assertEquals( 30, GameConfig.frameRate( activity ) )
		press( screen, KeyEvent.KEYCODE_DPAD_DOWN )
		press( screen, KeyEvent.KEYCODE_DPAD_RIGHT )
		assertEquals( "60 frames is the original look", Look.ORIGINAL, GameConfig.look( activity ) )
		press( screen, KeyEvent.KEYCODE_BUTTON_B )
		assertEquals( "no server restart for it", false, closed )
	}

	/** Applied once: what the player then changes in the game stays. */
	@Test fun aPickedLookIsWrittenOnce() {
		GameConfig.pickLook( activity, Look.ENHANCED )
		val looks = mutableListOf<Look?>()
		repeat( 2 ) {
			GameConfig.save( activity ) { look, _ ->
				looks += look
				GameConfig.Launch( File( "/game" ), null, emptyList(), "player", 1, GameConfig.frameRate( activity ), look )
			}
		}
		assertEquals( listOf( Look.ENHANCED, null ), looks )
		assertEquals( Look.ENHANCED, GameConfig.look( activity ) )
	}

	/** Off in the hub goes to the next game, once: turned on again in the game, it stays on, and the hub shows it. */
	@Test fun thePickedTouchControlsAreWrittenOnce() {
		val config = GameConfig.file( activity ).apply { parentFile!!.mkdirs() }
		val screen = settings()
		open( screen, "Look" )
		repeat( 4 ) { press( screen, KeyEvent.KEYCODE_DPAD_DOWN ) }
		assertTrue( "on at first", GameConfig.touchControls( activity ) )
		press( screen, KeyEvent.KEYCODE_BUTTON_A )
		assertFalse( GameConfig.touchControls( activity ) )
		draw( "settings-touch-controls" )
		fits( "touch controls" )
		press( screen, KeyEvent.KEYCODE_BUTTON_B )
		assertEquals( "no server restart for it", false, closed )
		fun play() = GameConfig.save( activity ) { look, touch ->
			GameConfig.Launch( File( "/game" ), null, emptyList(), "player", 1, 60, look, touchControls = touch )
		}
		play()
		assertEquals( false, GameConfig.read( activity )["touch_controls"] )
		config.writeText( GameConfig.read( activity ).put( "touch_controls", true ).toString() )
		play()
		assertEquals( true, GameConfig.read( activity )["touch_controls"] )
		assertTrue( GameConfig.touchControls( activity ) )
	}

	/** With the longest username, and English still to install: all that the top line can hold. */
	@Test fun theHubFits() = hubFits( "hub", "Install English", "Help", "Settings", "Play", "New", "Delete" )

	@Test fun theHubOfTwoWorldsFits() {
		bothWorlds()
		hubFits( "hub-worlds", "Renewal", "Install English", "Help", "Settings", "Play", "New", "Delete" )
	}

	@Test fun theHubSaysThatAServerFileIsNotUsed() {
		val own = File( activity.cacheDir, "server_override/conf" ).apply { mkdirs() }
		File( own, "map_athena.conf" ).writeText( "" )
		Paths( activity ).server.mkdirs()
		ServerOverrides.of( activity ).apply( own.parentFile!! )
		hubFits( "hub-server-files", "Play" )
		val deadline = System.nanoTime() + 10_000_000_000
		while( texts().none { it.text.toString() == "1 server file problem: see Settings" } ) {
			assertTrue( "${texts().map { it.text }}", System.nanoTime() < deadline )
			Thread.sleep( 20 )
			layOut()
		}
		draw( "hub-server-files" )
		assertEquals( "the end is not cut off", 1, text( "1 server file problem: see Settings" ).lineCount )
	}

	/** What Continue does, and where the character was, are said to their end: a long map name was cut off. */
	@Test fun theHubNamesTheMapItEntersWhole() {
		File( activity.filesDir, "mapnametable.txt" ).writeText( "prontera.rsw#Prontera, Capital of Rune Midgard#\n" )
		hubFits( "hub-long-map", "Play" )
		val named = texts().filter { "Prontera, Capital" in it.text }
		assertEquals( 2, named.size )
		for( said in named ) {
			val shown = minOf( said.layout.lineCount, said.maxLines )
			assertEquals( "\"${said.text}\" is cut off", said.text.length, said.layout.getLineEnd( shown - 1 ) )
			assertEquals( 0, said.layout.getEllipsisCount( shown - 1 ) )
			assertTrue( "no room for $shown lines", said.height >= said.layout.getLineBottom( shown - 1 ) )
		}
	}

	private fun hubFits( picture: String, vararg labels: String ) {
		assumeTrue( "the APK's assets are not staged", runCatching { activity.assets.open( "ragnarok.db" ).close() }.isSuccess )
		Installer.createSave( activity )
		Account.setName( activity, "W".repeat( 23 ) )
		SaveDb.open( activity ).use { it.execSQL( "INSERT INTO `char` (account_id, name, class, base_level, last_map) VALUES ((SELECT MAX(account_id) FROM login), ?, 4252, 200, 'prontera')", arrayOf( "W".repeat( 23 ) ) ) }
		show( Hub( activity, 0, { }, { }, { }, { _, _ -> }, { } ).view() )
		val deadline = System.nanoTime() + 20_000_000_000
		while( texts().none { it.text.startsWith( "Base 200" ) } ) {
			assertTrue( "characters read; ${texts().map { it.text }}", System.nanoTime() < deadline )
			Thread.sleep( 20 )
			layOut()
		}
		draw( picture )
		for( label in labels )
			text( label ).let { view ->
				assertEquals( label, 1, view.lineCount )
				assertEquals( "$label cut off", 0, view.layout.getEllipsisCount( 0 ) )
				val at = IntArray( 2 ).also { view.getLocationInWindow( it ) }
				assertTrue( "$label off the screen: ${at[0]}, ${view.width} wide", at[0] >= 0 && at[0] + view.layout.getLineMax( 0 ) <= 1280 && view.width >= view.layout.getLineMax( 0 ) )
			}
	}

	@Test fun theFirstQuestionFits() {
		val main = Robolectric.buildActivity( MainActivity::class.java ).create().get()
		MainActivity::class.java.getDeclaredMethod( "askStyle" ).apply { isAccessible = true }.invoke( main )
		root = main.findViewById<ViewGroup>( android.R.id.content ).getChildAt( 0 )
		draw( "play-style" )
		fits( "play style" )
		val page = ( root as ViewGroup ).getChildAt( 0 )
		assertTrue( "${page.height} high: it scrolls", page.height <= 960 )
	}

	@Test fun aLauncherSeesAGameWithABanner() {
		val app = activity.applicationInfo
		assertEquals( android.content.pm.ApplicationInfo.CATEGORY_GAME, app.category )
		assertEquals( "banner", activity.resources.getResourceEntryName( app.banner ) )
	}

	@Test fun theHelpFits() {
		show( HelpScreen( activity ) { }.view() )
		draw( "help" )
		fits( "help" )
	}

	@Test fun aClassicCharacterIsHuman() {
		show( Creator( activity, 0, 15, ServerConf.Hair( 1..42, 1..42, 1..10, 0..8 ), "Novice Training Grounds (new_1-1)" to "", World.CLASSIC, { }, { } ).view() )
		draw( "creator-classic" )
		fits( "classic character creation" )
		assertFalse( texts().any { it.text.toString() == "Doram" || "fourth" in it.text } )
	}

	@Test fun characterCreationFits() {
		val creator = Creator( activity, 0, 15, ServerConf.Hair( 1..42, 1..42, 1..10, 0..8 ), "Izlude (iz_int)" to "Lasagna (lasa_fild01)", World.RENEWAL, { }, { } )
		show( creator.view() )
		draw( "creator" )
		fits( "character creation" )
		// the last thing there is to say, at its longest
		creator.onKey( KeyEvent( KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_START ) )
		val tiles = tiles( root )
		assertEquals( 12, tiles.size )
		assertTrue( "hair styles too small to tell apart: ${tiles.first().width}", tiles.all { it.width >= 64 } )
		val cancel = text( "Cancel" )
		assertEquals( "Cancel on one line", 1, cancel.lineCount )
	}

	private fun tiles( view: View ): List<android.widget.ImageView> = when( view ) {
		is android.widget.ImageView -> listOf( view )
		is ViewGroup -> ( 0 until view.childCount ).flatMap { tiles( view.getChildAt( it ) ) }
		else -> emptyList()
	}
}
