package io.github.siklyde.nostalre

import android.content.ComponentName
import android.content.Intent
import android.content.pm.ActivityInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** The icon and the notification must bring back the game above the hub, not close it. */
@RunWith( RobolectricTestRunner::class )
class GameSessionTest {
	private val context = RuntimeEnvironment.getApplication()

	/** singleTask (or singleInstance) finishes the activities above the hub whenever it is started again. */
	@Test fun theHubDoesNotCloseTheGameWhenStartedAgain() {
		val info = context.packageManager.getActivityInfo( ComponentName( context, MainActivity::class.java ), 0 )
		assertEquals( ActivityInfo.LAUNCH_MULTIPLE, info.launchMode )
	}

	@Test fun theNotificationDoesWhatTheIconDoes() {
		val intent = GameSession.resumeIntent( context )
		val icon = Intent( Intent.ACTION_MAIN ).addCategory( Intent.CATEGORY_LAUNCHER ).setClass( context, MainActivity::class.java )
		assertTrue( "Android resumes a task for the intent that started it", icon.filterEquals( intent ) )
		assertEquals( 0, intent.flags and ( Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_CLEAR_TASK ) )
		assertTrue( intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0 )
	}

	@Test fun choosingAFolderReachesTheRunningHubAndClosesTheGame() {
		val flags = GameSession.chooseFolderIntent( context ).flags
		val wanted = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
		assertEquals( wanted, flags and wanted )
	}

	@Test fun aSecondHubStepsAside() {
		assertEquals( GameSession.Entry.HUB, GameSession.entry( Intent.ACTION_MAIN, root = true ) )
		assertEquals( GameSession.Entry.STEP_ASIDE, GameSession.entry( Intent.ACTION_MAIN, root = false ) )
		assertEquals( GameSession.Entry.STEP_ASIDE, GameSession.entry( null, root = false ) )
		assertEquals( GameSession.Entry.CHOOSE_FOLDER, GameSession.entry( MainActivity.ACTION_CHOOSE_DIR, root = false ) )
	}

	@Test fun theLastCharacterIsRemembered() {
		assertEquals( 0, GameSession.character( context ) )
		GameSession.played( context, 150001 )
		assertEquals( 150001, GameSession.character( context ) )
	}
}
