package io.github.siklyde.nostalre

import android.content.Context
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView

/**
 * One page on playing with a controller and alone: the game's buttons, the NPCs that help, companions, being away.
 * The D-pad scrolls it, X exports the logs ([LogExport]), B goes back ([onClose]).
 */
class HelpScreen( private val context: Context, private val onClose: () -> Unit ) {
	private companion object {
		// the client's defaults (its gamepad.rs); the game's Controller page changes them
		val CONTROLS = listOf(
			listOf( "L stick" ) to "Walk",
			listOf( "R stick" ) to "Turn the camera, scroll lists",
			listOf( "A" ) to "Use the target or the nearest, OK",
			listOf( "B" ) to "Back, let the target go",
			listOf( "X" ) to "Attack the nearest monster",
			listOf( "Y" ) to "Pick up, or talk to the nearest NPC",
			listOf( "L1", "R1" ) to "Hold + A, B, X or Y: a skill",
			listOf( "SEL", "L1" ) to "or R1: the next set of skills",
			listOf( "L2", "R2" ) to "Turn the camera",
			listOf( "SEL", "✥" ) to "up or down: zoom",
			listOf( "R3" ) to "Camera back to normal",
			listOf( "L3" ) to "Sit, stand up",
			listOf( "M1" ) to "Mouse cursor on or off",
			listOf( "M2" ) to "Camera above or behind you",
			listOf( "≡" ) to "The menu",
			listOf( "SEL" ) to "Hold: the wheel, R stick picks",
		)
	}

	private val scroll = ScrollView( context )

	fun view(): View {
		val body = LinearLayout( context ).apply {
			orientation = LinearLayout.VERTICAL
			section( "CONTROLS IN THE GAME" )
			val half = ( CONTROLS.size + 1 ) / 2
			addView( LinearLayout( context ).apply {
				for( ( i, part ) in CONTROLS.chunked( half ).withIndex() )
					addView( LinearLayout( context ).apply {
						orientation = LinearLayout.VERTICAL
						part.forEach { ( glyphs, does ) -> addView( control( glyphs, does ) ) }
					}, LinearLayout.LayoutParams( 0, -2, 1f ).apply { marginStart = Ui.dp( context, if( i > 0 ) 16f else 0f ) } )
			} )
			addView( View( context ), LinearLayout.LayoutParams( -1, Ui.dp( context, 6f ) ) )
			text( "Another button suits you better? Menu, Settings, Controller in the game." )
			section( "NPCS THAT HELP" )
			text( "In every town a Healer (full HP and SP) and a Warper (towns, fields and dungeons), both free. In Prontera the Job Master " +
				"changes your job at the right level, the Stylist your looks, and the Reset Girl gives stat and skill points back. In Morroc " +
				"the Arena Manager runs fights against AI players. Each can be turned off, and more turned on, in Settings: NPCs and Extras." )
			section( "COMPANIONS" )
			text( "The other adventurers are run by the server, and will join you: whisper \"party\" to one, or lock them with Select + D-pad, " +
				"then press A and invite them. They follow you across maps, fight and heal as their job does, and get up by themselves after " +
				"dying. Whisper \"bye\" to send one off. How many can come is in Settings, AI Players." )
			section( "BEING AWAY" )
			text( "Put the device to sleep or go to another app at any time: the game stays open and your character is saved every minute. " +
				"Sit down in a town first if monsters are about. Your characters are also backed up after each session (Settings, Save)." )
			section( "YOUR OWN SCRIPTS" )
			text( "Made for rAthena: put them in server_override/npc in your game folder, items and monsters in server_override/db/import, server " +
				"settings in server_override/conf/import. Settings, Server files says what is in use and what is wrong with it." )
			section( "WHEN SOMETHING GOES WRONG" )
			text( "X exports the logs: one file that says what happened, to send with a problem report. Your characters are not in it." )
		}
		scroll.apply {
			// what the D-pad scrolls: it has nothing else to go to here
			isFocusable = true
			defaultFocusHighlightEnabled = false
			addView( body )
		}
		return Ui.screen( context, Ui.breadcrumb( context, "CHARACTERS ›", "HELP" ), null, scroll,
			Ui.hint( context, listOf( "✥" ), "scroll" ),
			listOf( Ui.hint( context, listOf( "X" ), "Export logs" ) { LogExport.ask( context ) }, Ui.hint( context, listOf( "B" ), "Back" ) { onClose() } ) )
	}

	fun onKey( event: KeyEvent ): Boolean {
		val down = event.action == KeyEvent.ACTION_DOWN
		val first = down && event.repeatCount == 0
		when( event.keyCode ) {
			KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BUTTON_SELECT -> if( first ) onClose()
			KeyEvent.KEYCODE_BUTTON_X -> if( first ) LogExport.ask( context )
			// held: goes on
			KeyEvent.KEYCODE_DPAD_UP -> if( down ) scroll.smoothScrollBy( 0, -Ui.dp( context, 80f ) )
			KeyEvent.KEYCODE_DPAD_DOWN -> if( down ) scroll.smoothScrollBy( 0, Ui.dp( context, 80f ) )
			KeyEvent.KEYCODE_BUTTON_L1 -> if( first ) scroll.pageScroll( View.FOCUS_UP )
			KeyEvent.KEYCODE_BUTTON_R1 -> if( first ) scroll.pageScroll( View.FOCUS_DOWN )
			else -> return false
		}
		return true
	}

	private fun LinearLayout.section( label: String ) = addView( Ui.section( context, label ),
		LinearLayout.LayoutParams( -1, -2 ).apply { topMargin = Ui.dp( context, if( childCount > 0 ) 14f else 0f ); bottomMargin = Ui.dp( context, 6f ) } )

	private fun LinearLayout.text( value: String ) = addView( Ui.text( context, 13f ).apply {
		text = value
		setLineSpacing( 0f, 1.15f )
	} )

	private fun control( glyphs: List<String>, does: String ) = LinearLayout( context ).apply {
		gravity = Gravity.CENTER_VERTICAL
		minimumHeight = Ui.dp( context, 26f )
		addView( LinearLayout( context ).apply {
			for( label in glyphs )
				addView( Ui.glyph( context, label ), LinearLayout.LayoutParams( -2, -2 ).apply { marginEnd = Ui.dp( context, 4f ) } )
		}, LinearLayout.LayoutParams( Ui.dp( context, 74f ), -2 ) )
		addView( Ui.text( context, 13f ).apply { text = does }, LinearLayout.LayoutParams( 0, -2, 1f ) )
	}
}
