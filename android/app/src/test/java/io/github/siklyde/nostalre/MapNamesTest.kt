package io.github.siklyde.nostalre

import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File
import java.nio.charset.Charset

@RunWith( RobolectricTestRunner::class )
class MapNamesTest {
	private val app: Application = RuntimeEnvironment.getApplication()
	private val english = EnglishText.Dirs( app )

	private fun gameTable( text: String ) = File( app.filesDir, "mapnametable.txt" ).writeBytes( text.toByteArray( Charset.forName( "EUC-KR" ) ) )

	private fun installEnglish( text: String ) {
		english.data.mkdirs()
		File( english.data, "mapnametable.txt" ).writeText( text )
		File( english.data, ".nostalre-english" ).writeText( "" )
	}

	@Test fun aMapWithoutATableIsItsCode() = assertEquals( "pay_dun00", MapNames.get( app, "pay_dun00" ) )

	/** The hub went on in Korean after the install: it had read the game's own table before. */
	@Test fun theEnglishNamesShowAsSoonAsTheyAreInstalledAndGoWithThem() {
		gameTable( "// a comment\npay_dun00.rsw#페이욘 동굴#\nold_map.rsw#옛날#\n" )
		assertEquals( "페이욘 동굴", MapNames.get( app, "pay_dun00" ) )
		installEnglish( "pay_dun00.rsw#Payon Cave F1#\n" )
		assertEquals( "Payon Cave F1", MapNames.get( app, "PAY_DUN00" ) )
		assertEquals( "a map the translation lacks keeps the game's name", "옛날", MapNames.get( app, "old_map" ) )
		EnglishText.remove( english )
		assertEquals( "페이욘 동굴", MapNames.get( app, "pay_dun00" ) )
	}
}
