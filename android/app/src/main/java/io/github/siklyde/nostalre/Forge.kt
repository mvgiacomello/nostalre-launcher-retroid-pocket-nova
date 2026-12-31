package io.github.siklyde.nostalre

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.view.View
import kotlin.math.roundToInt

/**
 * The game's Dwarven Forge look for the app's own screens: the client's pictures (assets/forge, straight from its
 * source), cut and repeated as its lib/renderer/src/ui_theme.rs does.
 */
object Forge {
	/** The pictures' pixels in a dp: the Nova shows them at the size the game does */
	private const val PAINTED = 4f
	const val EMBER = 0xFFFF6A14.toInt()

	/** A picture's columns and rows, an end, a middle that repeats and an end, and the shadow around its place. */
	enum class Piece( val file: String, val cols: List<Int>, val rows: List<Int> = cols, val margin: Int = 0 ) {
		WALL( "wall", listOf( 128, 512, 128 ) ),
		PANEL( "panel", listOf( 144, 256, 144 ), margin = 28 ),
		PANEL_SMALL( "panel_s", listOf( 96, 256, 96 ), margin = 20 ),
		PLATE( "plate", listOf( 0, 512, 0 ) ),
		ROW( "row", listOf( 64, 256, 64 ), listOf( 50, 28, 50 ), 16 ),
		ROW_PICKED( "row_pick", listOf( 64, 256, 64 ), listOf( 50, 28, 50 ), 16 ),
		BUTTON( "btn", listOf( 80, 256, 80 ), listOf( 66, 32, 66 ), 16 ),
		BUTTON_HOT( "btn_hot", listOf( 80, 256, 80 ), listOf( 66, 32, 66 ), 16 ),
		SLOT( "slot", listOf( 56, 240, 56 ), margin = 16 ),
		SLOT_PICKED( "slot_pick", listOf( 56, 240, 56 ), margin = 16 ),
		TAG( "tag", listOf( 40, 240, 40 ), listOf( 30, 20, 30 ), 8 ),
		TROUGH( "trough", listOf( 32, 256, 32 ), listOf( 28, 16, 28 ), 8 ),
		FLUID_HP( "fluid_hp", listOf( 0, 128, 0 ) ),
		FLUID_SP( "fluid_sp", listOf( 0, 128, 0 ) ),
		FLUID_XP( "fluid_xp", listOf( 0, 128, 0 ) ),
		CREST( "crest", listOf( 0, 222, 0 ), listOf( 0, 236, 0 ) ),
	}

	/** A stretch of the screen, and the stretch of the picture on it. */
	internal class Span( val to: Int, val from: Int, val length: Int )

	/** [cells] over [room]: the ends whole, the middle repeated and cut alike at both ends; without room, the ends give way. */
	internal fun spans( cells: List<Int>, room: Int ): List<Span> {
		var ( first, tile, last ) = cells
		if( first + last > room ) {
			first = room * first / ( first + last )
			last = room - first
		}
		val out = mutableListOf( Span( 0, 0, first ) )
		val middle = room - first - last
		if( tile > 0 && middle > 0 ) {
			var skip = ( ( middle + tile - 1 ) / tile * tile - middle ) / 2
			var at = 0
			while( at < middle ) {
				val length = minOf( tile - skip, middle - at )
				out += Span( first + at, cells[0] + skip, length )
				at += length
				skip = 0
			}
		}
		out += Span( room - last, cells.sum() - last, last )
		return out.filter { it.length > 0 }
	}

	/** A picture at the screen's density, each cell by itself: they meet on whole pixels, and a middle has no seam. */
	private class Art( val bitmap: Bitmap, val cols: List<Int>, val rows: List<Int>, val margin: Int )

	private val arts = mutableMapOf<Piece, Art?>()
	private var density = 0f

	private fun art( context: Context, piece: Piece ): Art? {
		val now = context.resources.displayMetrics.density
		if( now != density ) {
			arts.clear()
			density = now
		}
		return arts.getOrPut( piece ) {
			// without its picture a screen is plainer, and still works
			runCatching { context.assets.open( "forge/${piece.file}.png" ).use { BitmapFactory.decodeStream( it ) } }.getOrNull()?.let { scaled( piece, it, now / PAINTED ) }
		}
	}

	private fun scaled( piece: Piece, source: Bitmap, scale: Float ): Art {
		fun sizes( cells: List<Int> ) = cells.map { if( it == 0 ) 0 else ( it * scale ).roundToInt().coerceAtLeast( 1 ) }
		val cols = sizes( piece.cols )
		val rows = sizes( piece.rows )
		val out = Bitmap.createBitmap( cols.sum(), rows.sum(), Bitmap.Config.ARGB_8888 )
		val canvas = Canvas( out )
		val paint = Paint( Paint.FILTER_BITMAP_FLAG )
		for( j in 0..2 ) for( i in 0..2 ) {
			fun cell( cols: List<Int>, rows: List<Int> ): Rect {
				val ( x, y ) = cols.take( i ).sum() to rows.take( j ).sum()
				return Rect( x, y, x + cols[i], y + rows[j] )
			}
			canvas.drawBitmap( source, cell( piece.cols, piece.rows ), cell( cols, rows ), paint )
		}
		return Art( out, cols, rows, ( piece.margin * scale ).roundToInt() )
	}

	/** [piece] over a view, its shadow and glow outside the [inset] place where the view leaves room for them. */
	private class PieceDrawable( private val art: Art, private val inset: Int, tint: Int ) : Drawable() {
		private val paint = Paint().apply { if( tint != 0 ) colorFilter = PorterDuffColorFilter( tint, PorterDuff.Mode.MULTIPLY ) }
		private val source = Rect()
		private val place = Rect()

		override fun draw( canvas: Canvas ) {
			val out = art.margin - inset
			val ( left, top ) = bounds.left - out to bounds.top - out
			val across = spans( art.cols, bounds.width() + 2 * out )
			for( y in spans( art.rows, bounds.height() + 2 * out ) ) for( x in across ) {
				source.set( x.from, y.from, x.from + x.length, y.from + y.length )
				place.set( left + x.to, top + y.to, left + x.to + x.length, top + y.to + y.length )
				canvas.drawBitmap( art.bitmap, source, place, paint )
			}
		}

		// a picture that stands alone, the crest
		override fun getIntrinsicWidth() = if( art.cols[0] == 0 ) art.bitmap.width else -1

		override fun getIntrinsicHeight() = if( art.rows[0] == 0 ) art.bitmap.height else -1

		override fun setAlpha( alpha: Int ) {
			paint.alpha = alpha
		}

		override fun setColorFilter( filter: ColorFilter? ) = Unit

		@Deprecated( "framework Drawable API" )
		override fun getOpacity() = PixelFormat.TRANSLUCENT
	}

	/**
	 * [layers] over each other, what they are behind kept [padding] clear of the edge. A LayerDrawable copies its layers
	 * where it is one of several states, and logs a trace for each of ours, which have no copy to give.
	 */
	private class Stack( private val padding: Int, private vararg val layers: Drawable ) : Drawable() {
		override fun onBoundsChange( bounds: Rect ) = layers.forEach { it.bounds = bounds }

		override fun draw( canvas: Canvas ) = layers.forEach { it.draw( canvas ) }

		override fun getPadding( padding: Rect ): Boolean {
			padding.set( this.padding, this.padding, this.padding, this.padding )
			return this.padding != 0
		}

		override fun setAlpha( alpha: Int ) = layers.forEach { it.alpha = alpha }

		override fun setColorFilter( filter: ColorFilter? ) = Unit

		@Deprecated( "framework Drawable API" )
		override fun getOpacity() = PixelFormat.TRANSLUCENT
	}

	/** [piece] filling a view but for [inset] dp; [tint] darkens it. */
	fun piece( context: Context, piece: Piece, inset: Float = 0f, tint: Int = 0 ): Drawable =
		art( context, piece )?.let { PieceDrawable( it, Ui.dp( context, inset ), tint ) } ?: Ui.rounded( context, Ui.SLATE )

	/** The ground of a full screen: a wall of iron sheets, framed. */
	fun page( context: Context ): Drawable =
		Stack( 0, piece( context, Piece.WALL, tint = 0xFF9E9E9E.toInt() ), piece( context, Piece.PANEL, 1.5f ) )

	/** The ground of a dialog over a page. */
	fun plate( context: Context ): Drawable =
		Stack( Ui.dp( context, 6f ), piece( context, Piece.PLATE, 5f, 0xFFB0B0B0.toInt() ), piece( context, Piece.PANEL_SMALL, 3f ) )

	/** Around what the controller is on: a pale line with the corners of the iron it lies on. */
	private class Ring( private val width: Float, private val corner: Float, color: Int ) : Drawable() {
		private val path = Path()
		private val paint = Paint( Paint.ANTI_ALIAS_FLAG ).apply {
			style = Paint.Style.STROKE
			strokeWidth = width
			this.color = color
		}

		override fun onBoundsChange( bounds: Rect ) {
			val ( l, t ) = bounds.left + width / 2 to bounds.top + width / 2
			val ( r, b ) = bounds.right - width / 2 to bounds.bottom - width / 2
			val c = minOf( corner, ( b - t ) / 2, ( r - l ) / 2 )
			path.reset()
			path.moveTo( l + c, t )
			for( ( x, y ) in listOf( r - c to t, r to t + c, r to b - c, r - c to b, l + c to b, l to b - c, l to t + c ) )
				path.lineTo( x, y )
			path.close()
		}

		override fun draw( canvas: Canvas ) = canvas.drawPath( path, paint )

		override fun setAlpha( alpha: Int ) {
			paint.alpha = alpha
		}

		override fun setColorFilter( filter: ColorFilter? ) = Unit

		@Deprecated( "framework Drawable API" )
		override fun getOpacity() = PixelFormat.TRANSLUCENT
	}

	private fun mark( context: Context ): Drawable = Ring( Ui.dp( context, 1.5f ).toFloat(), Ui.dp( context, 7f ).toFloat(), Ui.PARCHMENT )

	/** Under a finger only: what the controller is on would be washed over with it */
	val GLOW: ColorStateList = ColorStateList(
		arrayOf( intArrayOf( android.R.attr.state_pressed ), intArrayOf( android.R.attr.state_focused ), intArrayOf() ),
		intArrayOf( 0x4DFFC163, 0, 0x4DFFC163 ),
	)

	/** [focused] or [otherwise], and a glow where it is touched: a finger leaves no focus behind. */
	private fun states( context: Context, focused: Drawable, otherwise: Drawable? ): Drawable {
		val states = StateListDrawable().apply {
			addState( intArrayOf( android.R.attr.state_focused ), focused )
			if( otherwise != null )
				addState( intArrayOf(), otherwise )
		}
		return RippleDrawable( GLOW, states, Ui.rounded( context, Ui.PARCHMENT, 6f ) )
	}

	/** [Ui.ring], with the corners of the iron elsewhere. */
	fun ring( context: Context ): Drawable = states( context, mark( context ), null )

	/** [Ui.focusable] in iron: a [color]ed one is a button, a faint one a slot, a clear one shows its row only in focus. */
	fun focusable( context: Context, color: Int, selected: Boolean ): Drawable {
		val solid = color ushr 24 == 0xFF
		return when {
			solid -> states( context, piece( context, Piece.BUTTON_HOT, 2f ), piece( context, Piece.BUTTON, 2f ) )
			color != 0 -> piece( context, if( selected ) Piece.SLOT_PICKED else Piece.SLOT, 2f ).let { slot ->
				states( context, Stack( 0, slot, mark( context ) ), slot )
			}
			else -> states( context, piece( context, Piece.ROW_PICKED, 2f ), if( selected ) piece( context, Piece.TAG, 1f ) else null )
		}
	}

	/** [Ui.choice] in iron: the chosen one glows, as an open tab in the game's menu does. */
	fun choice( context: Context, chosen: Boolean ): Drawable {
		val look = piece( context, if( chosen ) Piece.ROW_PICKED else Piece.TAG, 2f )
		return states( context, Stack( 0, look, mark( context ) ), look )
	}

	/** [Ui.row] in iron. */
	fun row( context: Context ): Drawable = states( context, Stack( 0, piece( context, Piece.ROW, 1f ), mark( context ) ), null )

	/** A trough, [fraction] of it full of [fluid]. */
	open class Bar( context: Context, fluid: Piece ) : View( context ) {
		var fraction = 0f
			set( value ) {
				field = value
				invalidate()
			}
		private val rim = Ui.dp( context, 2f )
		private val trough = piece( context, Piece.TROUGH )
		private val fluid = piece( context, fluid )
		private val surface = Paint().apply { color = 0xD9FFEDCC.toInt() }

		/** From and to where it is full */
		protected open fun lit() = 0f to fraction.coerceIn( 0f, 1f )

		override fun onDraw( canvas: Canvas ) {
			trough.setBounds( 0, 0, width, height )
			trough.draw( canvas )
			val ( start, end ) = lit().run { rim + ( width - 2 * rim ) * first to rim + ( width - 2 * rim ) * second }
			if( end <= start )
				return
			canvas.save()
			canvas.clipRect( start, rim.toFloat(), end, ( height - rim ).toFloat() )
			fluid.setBounds( rim, rim, width - rim, height - rim )
			fluid.draw( canvas )
			// the fluid's bright surface
			canvas.drawRect( end - rim / 2f, 0f, end, height.toFloat(), surface )
			canvas.restore()
		}
	}

	/** [Ui.loading]'s bar: embers running along the trough. */
	class Sweep( context: Context ) : Bar( context, Piece.FLUID_XP ) {
		override fun lit() = Ui.sweep()

		override fun onDraw( canvas: Canvas ) {
			super.onDraw( canvas )
			postInvalidateOnAnimation()
		}
	}
}
