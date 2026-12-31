package io.github.siklyde.nostalre

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowLog
import java.io.File

/** All of [ScreensTest] again, in the game's Dwarven Forge look. */
class ForgeScreensTest : ScreensTest() {
	override val forge = true
	private val context get() = RuntimeEnvironment.getApplication()

	private fun chosen( config: String ) = GameConfig.run {
		file( context ).writeText( config )
		forge( context )
	}

	@Test fun theLookIsTheOneTheGameHas() {
		assertEquals( true, chosen( """{"ui_theme": "forge", "hud_layout": "Modern"}""" ) )
		assertEquals( "kRO's own windows have no such look", false, chosen( """{"ui_theme": "Forge", "hud_layout": "Classic"}""" ) )
		assertEquals( false, chosen( """{"ui_theme": "Plain"}""" ) )
		assertEquals( false, chosen( """{"ui_theme": "plain"}""" ) )
		assertEquals( "a game from before the looks starts in it", true, chosen( "{}" ) )
		assertEquals( "one it does not know, as the game", true, chosen( """{"ui_theme": "Gilded"}""" ) )
		assertEquals( false, chosen( """{"hud_layout": "Classic"}""" ) )
		write( "Plain" )
		Ui.followGame( context )
		assertNull( "half written", chosen( """{"ui_theme": "Fo""" ) )
		Ui.followGame( context )
		assertFalse( "it stays as it is until it can be read", Ui.forge )
		GameConfig.file( context ).delete()
		Ui.followGame( context )
		assertTrue( "before the first game", Ui.forge )
	}

	@Test fun everyPictureIsThereAndCutAsItIsPainted() {
		for( piece in Forge.Piece.entries ) {
			val picture = context.assets.open( "forge/${piece.file}.png" ).use { android.graphics.BitmapFactory.decodeStream( it ) }
			assertNotNull( piece.file, picture )
			assertEquals( piece.file, piece.cols.sum() to piece.rows.sum(), picture.width to picture.height )
		}
	}

	@Test fun aMiddleRepeatsAndIsCutAlikeAtBothEnds() {
		fun spans( room: Int ) = Forge.spans( listOf( 10, 20, 10 ), room ).map { Triple( it.to, it.from, it.length ) }
		assertEquals( listOf( Triple( 0, 0, 10 ), Triple( 10, 15, 15 ), Triple( 25, 10, 15 ), Triple( 40, 30, 10 ) ), spans( 50 ) )
		assertEquals( "no room for the ends", listOf( Triple( 0, 0, 6 ), Triple( 6, 34, 6 ) ), spans( 12 ) )
		assertEquals( emptyList<Any>(), spans( 0 ) )
	}

	/** Android may end the app in the middle of a write: what a reader has open stays whole, and Plain stays chosen. */
	@Test fun theGamesSettingsAreReplacedWhole() {
		write( "Plain" )
		val file = GameConfig.file( context )
		val before = file.readText()
		file.inputStream().use { open ->
			GameConfig.save( context ) { look, touchControls ->
				GameConfig.Launch( File( context.filesDir, "game" ), null, emptyList(), "player", 150000, 60, look, touchControls = touchControls )
			}
			assertEquals( before, open.readBytes().decodeToString() )
		}
		assertEquals( "Plain", GameConfig.read( context ).getString( "ui_theme" ) )
		assertEquals( "nothing left beside it", listOf( file.name ), context.filesDir.list()!!.filter { it.startsWith( file.name ) } )
	}

	private fun hub( main: MainActivity ) = MainActivity::class.java.getDeclaredField( "hub" ).apply { isAccessible = true }.get( main )

	private fun write( look: String ) = GameConfig.file( context ).writeText( """{"ui_theme": "$look"}""" )

	/** Back from a game that was started through a screen of its own: there is no hub to compare with then. */
	@Test fun aLookPickedInTheGameIsThereWhenTheAppGoesOn() {
		val main = Robolectric.buildActivity( MainActivity::class.java ).create()
		assertTrue( Ui.forge )
		write( "Plain" )
		main.start().resume()
		assertFalse( Ui.forge )
	}

	/** One that a launcher starts over the game steps aside, and leaves the hub under it to see the change. */
	@Test fun theHubIsBuiltAnewInAnotherLook() {
		val first = Robolectric.buildActivity( MainActivity::class.java ).create()
		val main = first.get()
		main.applicationInfo.nativeLibraryDir = "/none"
		GameDir.set( main, java.nio.file.Files.createTempDirectory( "game" ).toFile().also { File( it, "data.grf" ).writeBytes( "Event Horizon".toByteArray().copyOf( 46 ).also { header -> header[43] = 3 } ) } )
		MainActivity::class.java.getDeclaredMethod( "showHub", Int::class.java ).apply { isAccessible = true }.invoke( main, 0 )
		val before = hub( main )
		first.start().resume().pause()
		assertSame( "the same look: the same hub", before, hub( main ) )

		write( "Plain" )
		val second = Robolectric.buildActivity( MainActivity::class.java, Intent( Intent.ACTION_MAIN ) )
		shadowOf( second.get() ).setIsTaskRoot( false )
		second.create()
		assertTrue( "it stepped aside", second.get().isFinishing )
		first.resume()
		assertFalse( Ui.forge )
		assertNotNull( hub( main ) )
		assertNotSame( before, hub( main ) )
	}

	/** On a hair colour the controller's mark leaves the colour to be seen. */
	@Test fun theMarkOnAColourLeavesItInSight() {
		val swatch = Bitmap.createBitmap( 56, 56, Bitmap.Config.ARGB_8888 )
		Ui.ring( context, 14f ).apply {
			state = intArrayOf( android.R.attr.state_focused )
			setBounds( 0, 0, 56, 56 )
		}.draw( Canvas( swatch ) )
		assertEquals( "clear in the middle", 0, swatch.getPixel( 28, 28 ) )
		assertTrue( "and there around it", ( 0 until 56 ).any { swatch.getPixel( it, 28 ) != 0 } )
	}

	/** Android writes a trace for each drawable it cannot copy: enough of them push all else out of an exported log. */
	@Test fun theScreensLeaveTheLogAlone() {
		ShadowLog.clear()
		val screen = SettingsScreen( context, Account.Group.ADVENTURER, { }, { } ) { }
		screen.view()
		screen.onKey( KeyEvent( KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_R1 ) )
		Ui.focusable( context, 0x14FFFFFF )
		assertEquals( emptyList<String>(), ShadowLog.getLogs().filter { "drawable" in it.msg }.map { it.msg }.distinct() )
	}

	/** The screens that come before the app goes on: the servers stopped under the game, or are stopped for another folder. */
	@Test fun whatComesBeforeIsInTheNewLookToo() {
		for( ( name, argument ) in listOf( "closeGame" to null, "showFailure" to ServerStatus.Failed( "map-server", ServerStatus.Reason.KEEPS_STOPPING, 5121 ) ) ) {
			write( "Forge" )
			Ui.followGame( context )
			val main = Robolectric.buildActivity( MainActivity::class.java ).create().get()
			write( "Plain" )
			MainActivity::class.java.declaredMethods.first { it.name == name }.apply { isAccessible = true }.run { if( argument == null ) invoke( main ) else invoke( main, argument ) }
			assertFalse( name, Ui.forge )
		}
	}

	@Test fun aTouchIsSeen() {
		for( ground in listOf( Ui.focusable( context, 0 ), Ui.focusable( context, Ui.GOLD ), Ui.choice( context, true ), Ui.choice( context, false ) ) )
			assertTrue( "$ground", ground is android.graphics.drawable.RippleDrawable )
	}

	/** The glow is a finger's: the line the controller is on has its own mark, and stays iron. */
	@Test fun theGlowIsForAFinger() {
		fun glow( vararg state: Int ) = Forge.GLOW.getColorForState( state, 0 )
		assertEquals( 0, glow( android.R.attr.state_enabled, android.R.attr.state_focused ) )
		assertTrue( glow( android.R.attr.state_enabled ) != 0 && glow( android.R.attr.state_focused, android.R.attr.state_pressed ) != 0 )
	}
}
