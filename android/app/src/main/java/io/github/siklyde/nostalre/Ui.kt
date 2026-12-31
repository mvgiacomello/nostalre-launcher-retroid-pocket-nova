package io.github.siklyde.nostalre

import android.app.AlertDialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.os.SystemClock
import android.util.TypedValue
import android.view.View
import android.view.Window
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView

/** Colours, type and drawables shared by the app's own screens. */
object Ui {
	val NIGHT get() = tone( 0xFF1C2335, 0xFF120E0C )     // background
	val SLATE get() = tone( 0xFF283149, 0xFF3A302A )     // panels, buttons
	val SLATE_LIGHT get() = tone( 0xFF35405C, 0xFF7A4A24 )
	val PARCHMENT get() = tone( 0xFFEFE7D2, 0xFFF0E4D2 ) // text, focus ring
	val MUTED get() = tone( 0xFF8F98AE, 0xFF9A8B7A )
	const val HP = 0xFF5DBB46.toInt()
	const val SP = 0xFF4C8EDB.toInt()
	val GOLD get() = tone( 0xFFE2B34A, 0xFFFFC163 )      // zeny and Play only
	val ERROR get() = tone( 0xFFE58A7A, 0xFFFF8A6A )
	val ACCENT get() = tone( 0xFFD2EAFC, 0xFFFFC163 )    // RO's pale blue: section labels, the cursor, focus
	val DIM get() = tone( 0xFFAAB4CC, 0xFFC4B4A0 )       // labels beside values
	const val AP = 0xFFE8914A.toInt()
	const val PICK = 0xBF8294C8.toInt()      // the chosen row's band, fading out to the right

	/** Faint marks: the dots of those not chosen, a line between tabs */
	val FAINT get() = tone( 0x40D2EAFC, 0x59FFB24A )
	/** Letters on [GOLD], which is a button's iron in the forge */
	val ON_GOLD get() = if( forge ) PARCHMENT else NIGHT

	/** The game's Dwarven Forge look ([Forge]), for these screens too */
	var forge = false
		private set

	private fun tone( plain: Long, forged: Long ) = ( if( forge ) forged else plain ).toInt()

	/** Takes the look the player chose in the game, for the screens built from now on. */
	fun followGame( context: Context ) {
		forge = GameConfig.forge( context ) ?: return
	}

	private var regular: Typeface? = null
	private var bold: Typeface? = null

	/** Noto Sans, the font nostalRE draws its own text in (lib/renderer/src/fonts): the hub reads like the game. */
	fun regular( context: Context ): Typeface = regular ?: context.resources.getFont( R.font.noto_sans ).also { regular = it }

	/** Noto Sans Bold: names, numbers, the chosen option. */
	fun bold( context: Context ): Typeface = bold ?: context.resources.getFont( R.font.noto_sans_bold ).also { bold = it }

	fun dp( context: Context, value: Float ): Int =
		TypedValue.applyDimension( TypedValue.COMPLEX_UNIT_DIP, value, context.resources.displayMetrics ).toInt()

	fun text( context: Context, size: Float, color: Int = PARCHMENT, typeface: Typeface? = null ) = TextView( context ).apply {
		textSize = size
		setTextColor( color )
		this.typeface = typeface ?: regular( context )
		// Noto's ascent and descent padding: lines as tight as the game's, more room for the characters
		includeFontPadding = false
	}

	fun rounded( context: Context, color: Int, radius: Float = 8f, stroke: Int = 0 ) = GradientDrawable().apply {
		setColor( color )
		cornerRadius = dp( context, radius ).toFloat()
		if( stroke != 0 )
			setStroke( dp( context, 3f ), stroke )
	}

	/**
	 * Background for anything the gamepad can focus: [color] fill, a parchment ring when focused (or [selected]),
	 * a ripple on touch.
	 */
	fun focusable( context: Context, color: Int, radius: Float = 8f, selected: Boolean = false ): Drawable {
		if( forge )
			return Forge.focusable( context, color, selected )
		val states = StateListDrawable().apply {
			addState( intArrayOf( android.R.attr.state_focused ), rounded( context, color, radius, PARCHMENT ) )
			addState( intArrayOf(), rounded( context, color, radius, if( selected ) MUTED else 0 ) )
		}
		// mask: the ripple shape, opaque also over a transparent fill
		return RippleDrawable( ColorStateList.valueOf( 0x33FFFFFF ), states, rounded( context, PARCHMENT, radius ) )
	}

	/** The controller's mark over something to be seen under it: [focusable]'s, and nothing else. */
	fun ring( context: Context, radius: Float ): Drawable = if( forge ) Forge.ring( context ) else focusable( context, 0, radius )

	/** Full screen: status and navigation bars hidden, a swipe from the edge shows them for a moment. */
	fun hideSystemBars( window: Window ) {
		window.insetsController?.apply {
			hide( WindowInsets.Type.systemBars() )
			systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
		}
	}

	/** Shows a dialog without bringing back the system bars the app hides. */
	fun show( builder: AlertDialog.Builder ): AlertDialog = builder.create().apply {
		// not focusable while shown: a focused dialog window makes the bars appear
		window?.setFlags( WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE )
		show()
		if( forge )
			forged( this )
		window?.let { hideSystemBars( it ) }
		window?.clearFlags( WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE )
	}

	private fun forged( dialog: AlertDialog ) {
		dialog.window?.setBackgroundDrawable( Forge.plate( dialog.context ) )
		val title = dialog.context.resources.getIdentifier( "alertTitle", "id", "android" )
		dialog.findViewById<TextView>( title )?.setTextColor( ACCENT )
		dialog.findViewById<TextView>( android.R.id.message )?.setTextColor( PARCHMENT )
		for( which in listOf( AlertDialog.BUTTON_POSITIVE, AlertDialog.BUTTON_NEGATIVE, AlertDialog.BUTTON_NEUTRAL ) )
			dialog.getButton( which )?.apply {
				setTextColor( PARCHMENT )
				background = focusable( context, SLATE )
			}
	}

	/** A hairline under a section label, fading out to the right like the in-game menu's. */
	fun rule( context: Context ) = View( context ).apply {
		background = GradientDrawable( GradientDrawable.Orientation.LEFT_RIGHT, if( forge ) intArrayOf( 0x8CFFB24A.toInt(), 0x00FFB24A ) else intArrayOf( 0x73D2EAFC, 0x00D2EAFC ) )
		minimumHeight = 1
	}

	/** A band behind the chosen entry (pill, row), fading out to the right. */
	fun pick( context: Context, radius: Float = 17f ) = GradientDrawable( GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf( PICK, 0x408294C8 ) ).apply {
		cornerRadius = dp( context, radius ).toFloat()
	}

	/** A controller button's glyph (A, L1, ≡) in a small round badge: the hint beside an action. */
	fun glyph( context: Context, label: String, color: Int = PARCHMENT ) = text( context, 11f, color, bold( context ) ).apply {
		text = label
		gravity = android.view.Gravity.CENTER
		minWidth = dp( context, 22f )
		background = if( forge ) Forge.piece( context, Forge.Piece.TAG, 1f ) else GradientDrawable().apply {
			cornerRadius = dp( context, 10f ).toFloat()
			setColor( 0x14FFFFFF )
			setStroke( dp( context, 1f ), if( color == PARCHMENT ) 0xFF9AA6C8.toInt() else color )
		}
		setPadding( dp( context, 6f ), dp( context, 1f ), dp( context, 6f ), dp( context, 1f ) )
	}

	/** The chosen option's band, or none; a ring when the controller is on it. */
	fun choice( context: Context, chosen: Boolean ): Drawable {
		if( forge )
			return Forge.choice( context, chosen )
		val states = StateListDrawable().apply {
			addState( intArrayOf( android.R.attr.state_focused ), ( if( chosen ) pick( context ) else rounded( context, 0x14FFFFFF, 17f ) ).apply {
				setStroke( dp( context, 2f ), ACCENT )
			} )
			addState( intArrayOf(), if( chosen ) pick( context ) else rounded( context, 0, 17f ) )
		}
		return RippleDrawable( ColorStateList.valueOf( 0x33FFFFFF ), states, rounded( context, PARCHMENT, 17f ) )
	}

	/** A settings row the controller rests on: clear, with a faint fill and an accent ring while focused. */
	fun row( context: Context ): Drawable = if( forge ) Forge.row( context ) else StateListDrawable().apply {
		addState( intArrayOf( android.R.attr.state_focused ), rounded( context, 0x14FFFFFF, 10f ).apply {
			setStroke( dp( context, 2f ), ACCENT )
		} )
		addState( intArrayOf(), rounded( context, 0, 10f ) )
	}

	/** A section label in the accent, letter spaced, with its rule running to the right (and [extra] after it). */
	fun section( context: Context, label: String, extra: View? = null ) = LinearLayout( context ).apply {
		gravity = android.view.Gravity.CENTER_VERTICAL
		addView( text( context, 11f, ACCENT ).apply {
			text = label
			letterSpacing = 0.25f
		} )
		addView( rule( context ), LinearLayout.LayoutParams( 0, dp( context, 1f ), 1f ).apply { marginStart = dp( context, 10f ) } )
		if( extra != null )
			addView( extra, LinearLayout.LayoutParams( -2, -2 ).apply { marginStart = dp( context, 10f ) } )
	}

	/** "CHARACTERS ›" dim, then where you are in the accent. */
	fun breadcrumb( context: Context, parent: String?, here: String ) = text( context, 12f, ACCENT ).apply {
		letterSpacing = 0.3f
		text = android.text.SpannableStringBuilder().apply {
			if( parent != null ) {
				append( "$parent ", android.text.style.ForegroundColorSpan( DIM ), 0 )
			}
			append( here )
		}
	}

	/**
	 * A controller button's action: its glyphs and what it does, frameless. With [onClick] it is a touch button too
	 * (at least 44 dp tall, a ripple where it is touched), [primary] in gold.
	 */
	fun hint( context: Context, glyphs: List<String>, label: String, primary: Boolean = false, onClick: ( () -> Unit )? = null ) =
		LinearLayout( context ).apply {
			gravity = android.view.Gravity.CENTER_VERTICAL
			val color = if( primary ) GOLD else if( onClick != null ) PARCHMENT else DIM
			for( button in glyphs )
				addView( glyph( context, button, if( primary ) GOLD else PARCHMENT ), LinearLayout.LayoutParams( -2, -2 ).apply { marginEnd = dp( context, 5f ) } )
			addView( text( context, if( onClick != null ) 15f else 11f, color, if( primary ) bold( context ) else null ).apply { text = label; maxLines = 1 } )
			if( onClick != null ) {
				isClickable = true
				minimumHeight = dp( context, 44f )
				background = focusable( context, 0, 22f )
				setPadding( dp( context, 8f ), 0, dp( context, 8f ), 0 )
				setOnClickListener { onClick() }
			}
		}

	/** The label of a [hint], to change what it says. */
	fun hintLabel( hint: LinearLayout ) = hint.getChildAt( hint.childCount - 1 ) as TextView

	/** The hub's background; the client's loading screen has the same (client/lib/ui-component/src/loading). */
	fun backdrop( context: Context ): Drawable = if( forge ) Forge.page( context ) else GradientDrawable( GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf( 0xFF222B42.toInt(), NIGHT, 0xFF121726.toInt() ) )

	/**
	 * The one screen for every wait: [title] as the menus write a heading, over a thin bar with a light running along
	 * it. The client draws the same between Play and the map, so the way into the game is one screen.
	 */
	fun loading( context: Context, title: String = "Loading" ) = LinearLayout( context ).apply {
		orientation = LinearLayout.VERTICAL
		gravity = android.view.Gravity.CENTER
		background = backdrop( context )
		if( forge )
			addView( android.widget.ImageView( context ).apply { setImageDrawable( Forge.piece( context, Forge.Piece.CREST ) ) },
				LinearLayout.LayoutParams( -2, -2 ).apply { bottomMargin = dp( context, 15f ) } )
		addView( text( context, 14f, ACCENT ).apply {
			text = title.uppercase()
			letterSpacing = 0.15f
			gravity = android.view.Gravity.CENTER
		}, LinearLayout.LayoutParams( -2, -2 ) )
		addView( if( forge ) Forge.Sweep( context ) else Sweep( context ),
			( if( forge ) LinearLayout.LayoutParams( dp( context, 289f ), dp( context, 13f ) ) else LinearLayout.LayoutParams( dp( context, 150f ), dp( context, 1.5f ) ) )
				.apply { topMargin = dp( context, if( forge ) 7f else 9f ) } )
	}

	/** The lit part of such a bar now, from and to */
	fun sweep(): Pair<Float, Float> {
		val head = SystemClock.uptimeMillis() % 1400 / 1400f * 1.3f
		return ( head - 0.3f ).coerceAtLeast( 0f ) to head.coerceAtMost( 1f )
	}

	/** The bar of a wait whose length nobody knows, as the client's `sweep` draws it. */
	private class Sweep( context: Context ) : View( context ) {
		private val light = Paint().apply { color = ACCENT }

		init { setBackgroundColor( 0x33D2EAFC ) }

		override fun onDraw( canvas: Canvas ) {
			val ( from, to ) = sweep()
			canvas.drawRect( width * from, 0f, width * to, height.toFloat(), light )
			postInvalidateOnAnimation()
		}
	}

	/**
	 * A full screen of the hub, frameless like the game's menu: [title] and [corner] on the top line over a rule,
	 * [body], then a rule over [help] and the [hints] of what the buttons do.
	 */
	fun screen( context: Context, title: View, corner: View?, body: View, help: View, hints: List<View> ) = LinearLayout( context ).apply {
		orientation = LinearLayout.VERTICAL
		background = backdrop( context )
		// clear of the frame, where there is one
		val frame = if( forge ) 6f else 0f
		setPadding( dp( context, 28f ), dp( context, 12f + frame ), dp( context, 28f ), dp( context, 8f + frame ) )
		addView( LinearLayout( context ).apply {
			gravity = android.view.Gravity.CENTER_VERTICAL
			minimumHeight = dp( context, 32f )
			addView( title, LinearLayout.LayoutParams( 0, -2, 1f ) )
			if( corner != null ) addView( corner )
		} )
		addView( rule( context ), LinearLayout.LayoutParams( -1, dp( context, 1f ) ).apply { bottomMargin = dp( context, 10f ) } )
		addView( body, LinearLayout.LayoutParams( -1, 0, 1f ) )
		addView( rule( context ), LinearLayout.LayoutParams( -1, dp( context, 1f ) ).apply { topMargin = dp( context, 6f ) } )
		addView( LinearLayout( context ).apply {
			gravity = android.view.Gravity.CENTER_VERTICAL
			minimumHeight = dp( context, 48f )
			addView( help, LinearLayout.LayoutParams( 0, -2, 1f ) )
			for( hint in hints )
				addView( hint, LinearLayout.LayoutParams( -2, -2 ).apply { marginStart = dp( context, 10f ) } )
		} )
	}

	/** One line, shrinking from [size] down to [minSize] sp when the width runs out (small screens). */
	fun TextView.fit( minSize: Int, size: Int ): TextView = apply {
		maxLines = 1
		setAutoSizeTextTypeUniformWithConfiguration( minSize, size, 1, TypedValue.COMPLEX_UNIT_SP )
	}

	fun View.pad( context: Context, horizontal: Float, vertical: Float ) =
		setPadding( dp( context, horizontal ), dp( context, vertical ), dp( context, horizontal ), dp( context, vertical ) )
}
