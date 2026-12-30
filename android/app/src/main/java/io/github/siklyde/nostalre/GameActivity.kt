package io.github.siklyde.nostalre

import android.app.NativeActivity
import android.os.Bundle
import android.view.ViewGroup
import android.view.WindowManager

/** NativeActivity (libnostalre_client.so, see NativeGame) full screen like the rest of the app. */
class GameActivity : NativeActivity() {
	override fun onCreate( savedInstanceState: Bundle? ) {
		super.onCreate( savedInstanceState )
		// before the window is shown, so the panel changes its rate once
		runCatching {
			val rate = GameConfig.read( this ).optInt( "frame_rate", 60 )
			display?.let { DisplayRate.pick( it, rate ) }?.let { mode ->
				window.attributes = window.attributes.apply { preferredDisplayModeId = mode }
			}
		}
		// NativeActivity's content view is not focusable, so the window's focus stays on the DecorView and the input
		// method ignores the client's showSoftInput (made on the content view) as "not served"
		val content = findViewById<ViewGroup>( android.R.id.content ).getChildAt( 0 )
		content.isFocusable = true
		content.isFocusableInTouchMode = true
		content.requestFocus()
	}

	override fun onWindowFocusChanged( hasFocus: Boolean ) {
		super.onWindowFocusChanged( hasFocus )
		if( hasFocus )
			Ui.hideSystemBars( window )
	}

	/** Called by the client, from its own thread (client/src/away.rs), while somebody plays. */
	@Suppress( "unused" )
	fun keepScreenOn( on: Boolean ) = runOnUiThread {
		if( on ) window.addFlags( WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON )
		else window.clearFlags( WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON )
	}
}
