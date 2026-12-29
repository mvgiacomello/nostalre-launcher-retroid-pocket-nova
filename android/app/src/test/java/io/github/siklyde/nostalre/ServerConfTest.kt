package io.github.siklyde.nostalre

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

class ServerConfTest {
	/** "key: value" lines of a conf text, as rAthena reads them. */
	private fun parse( text: String ): Map<String, String> =
		text.lines().map { it.substringBefore( "//" ) }.filter { ':' in it }
			.associate { it.substringBefore( ':' ).trim() to it.substringAfter( ':' ).trim() }

	private val dropKeys = ServerSettings.DROP_KEYS
	private val cardKeys = ServerSettings.CARD_KEYS

	private val aiKeys = listOf(
		"population_engine_chat_enable", "population_engine_chat_reply_enable",
		"population_engine_vending_enable", "population_engine_daily_cycle", "population_engine_scored_skills",
		"population_engine_parties",
	)

	private val defaults = ServerSettings.defaults

	private fun battle( values: ServerSettings.Values ) = parse( ServerConf.battleFile( values ) )

	@Test fun noSavedSettingsMeanShellsOnAtTwoHundredAndOfficialEverything() {
		val conf = battle( ServerSettings.read( emptyMap() ) )
		assertEquals( "1", conf["population_engine_enable"] )
		assertEquals( "200", conf["population_engine_max_count"] )
		assertEquals( "100", conf["population_engine_density_pct"] )
		assertEquals( "100", conf["mob_count_rate"] )
		assertEquals( "100", conf["mob_spawn_delay"] )
		assertEquals( "100", conf["base_exp_rate"] )
		assertEquals( "100", conf["quest_exp_rate"] )
		assertEquals( "0", conf["skip_teleport_lv1_menu"] )
	}

	@Test fun eachWorldPickGoesToItsOwnKey() {
		val conf = battle( defaults
			.with( ServerSettings.AI, false ).with( ServerSettings.MAX_AI, 500 ).with( ServerSettings.DENSITY, 50 )
			.with( ServerSettings.MONSTERS, 300 ).with( ServerSettings.RESPAWN, 10 ) )
		assertEquals( "0", conf["population_engine_enable"] )
		assertEquals( "500", conf["population_engine_max_count"] )
		assertEquals( "50", conf["population_engine_density_pct"] )
		assertEquals( "300", conf["mob_count_rate"] )
		assertEquals( "10", conf["mob_spawn_delay"] )
	}

	@Test fun respawnSpeedIsTheDelayDivided() {
		val delays = ServerSettings.RESPAWN_STEPS.map { battle( defaults.with( ServerSettings.RESPAWN, it ) )["mob_spawn_delay"] }
		assertEquals( listOf( "100", "50", "33", "20", "10" ), delays )
	}

	@Test fun worldStepsAsPlanned() {
		assertEquals( listOf( 50, 100, 200, 300, 500 ), ServerSettings.MAX_AI_STEPS )
		assertEquals( listOf( 50, 100, 150, 200, 300 ), ServerSettings.DENSITY_STEPS )
		assertEquals( listOf( 50, 100, 150, 200, 300 ), ServerSettings.MONSTER_STEPS )
		assertEquals( listOf( 1, 2, 3, 5, 10 ), ServerSettings.RESPAWN_STEPS )
	}

	/** The ranges in the server's battle config table (src/custom/battle_config_init.inc): out of range is ignored. */
	@Test fun everyWorldStepIsInTheServersRange() {
		assertTrue( ServerSettings.MAX_AI_STEPS.all { it in 1..30000 } )
		assertTrue( ServerSettings.DENSITY_STEPS.all { it in 10..300 } )
		assertTrue( ServerSettings.MONSTER_STEPS.all { it >= 0 } )
		assertTrue( ServerSettings.RESPAWN_STEPS.all { 100 / it >= 0 } )
	}

	/** Saved as the app saved them before the settings had tabs: the same stores and keys, so old picks carry over. */
	@Test fun picksSavedBeforeTheTabsReadBack() {
		val values = ServerSettings.read( mapOf(
			"rates" to mapOf( "base_exp" to 25, "job_exp" to 50, "drop" to 3, "card" to 1 ),
			"world" to mapOf( "ai" to false, "max_shells" to 50, "density" to 300, "monsters" to 150, "respawn" to 5 ),
			"helpers" to mapOf( "warper" to false, "healer" to true ),
		) )
		assertEquals( 25, values[ServerSettings.BASE_EXP] )
		assertEquals( 50, values[ServerSettings.JOB_EXP] )
		assertEquals( 3, values[ServerSettings.ITEM_DROPS] )
		assertEquals( 1, values[ServerSettings.CARD_DROPS] )
		assertEquals( false, values[ServerSettings.AI] )
		assertEquals( 50, values[ServerSettings.MAX_AI] )
		assertEquals( 300, values[ServerSettings.DENSITY] )
		assertEquals( 150, values[ServerSettings.MONSTERS] )
		assertEquals( 5, values[ServerSettings.RESPAWN] )
		assertEquals( 1, values[ServerSettings.QUEST_EXP] )
		assertEquals( false, values[ServerSettings.SKIP_TELEPORT_MENU] )
		assertEquals( listOf( true, false, true, true, true ), ServerSettings.NPCS.take( 5 ).map { values[it] } )
	}

	@Test fun aPickOffTheStepsReadsAsDefault() {
		val values = ServerSettings.read( mapOf(
			"rates" to mapOf( "base_exp" to 7 ),
			"world" to mapOf( "max_shells" to 7, "density" to 999, "monsters" to "x", "respawn" to 4 ),
		) )
		assertEquals( defaults, values )
	}

	@Test fun officialRatesWriteOneHundredEverywhere() {
		val conf = battle( defaults )
		for( key in listOf( "base_exp_rate", "job_exp_rate", "mvp_exp_rate", "quest_exp_rate" ) + dropKeys + cardKeys )
			assertEquals( key, "100", conf[key] )
	}

	@Test fun eachRateGoesToItsOwnKeys() {
		val conf = battle( defaults
			.with( ServerSettings.BASE_EXP, 10 ).with( ServerSettings.JOB_EXP, 3 ).with( ServerSettings.QUEST_EXP, 25 )
			.with( ServerSettings.ITEM_DROPS, 5 ).with( ServerSettings.CARD_DROPS, 1000 ) )
		assertEquals( "1000", conf["base_exp_rate"] )
		assertEquals( "1000", conf["mvp_exp_rate"] )
		assertEquals( "300", conf["job_exp_rate"] )
		assertEquals( "2500", conf["quest_exp_rate"] )
		for( key in dropKeys )
			assertEquals( key, "500", conf[key] )
		for( key in cardKeys )
			assertEquals( key, "100000", conf[key] )
	}

	@Test fun quickTeleportSkipsTheLevelOneMenu() {
		assertEquals( "1", battle( defaults.with( ServerSettings.SKIP_TELEPORT_MENU, true ) )["skip_teleport_lv1_menu"] )
	}

	/** Every key written is one the server's own battle confs set (a typo would be ignored by rAthena, silently). */
	@Test fun everyKeyIsARealSetting() {
		val battle = File( "../../server/conf/battle" )
		val known = listOf( "exp.conf", "drops.conf", "population_engine.conf", "monster.conf", "skill.conf", "player.conf", "party.conf" )
			.flatMap { parse( File( battle, it ).readText() ).keys }.toSet()
		val written = parse( ServerConf.battleFile( defaults ) ).keys
		for( key in written )
			assertTrue( key, key in known )
	}

	/** No two settings write the same key (the later would win, silently). */
	@Test fun noTwoSettingsWriteTheSameConfKey() {
		val lines = ServerSettings.all.flatMap { it.battleLines( defaults ) }.map { it.first }
		assertEquals( lines.distinct(), lines )
		assertEquals( lines.size, parse( ServerConf.battleFile( defaults ) ).size )
	}

	@Test fun autolootIsOnUntilTurnedOff() {
		assertEquals( "1", battle( defaults )["item_auto_get"] )
		assertEquals( "0", battle( defaults.with( ServerSettings.AUTOLOOT, false ) )["item_auto_get"] )
	}

	@Test fun pickupAreaIsOffUntilPicked() {
		assertEquals( "0", battle( defaults )["pickup_area"] )
		assertEquals( "3", battle( defaults.with( ServerSettings.PICKUP_AREA, 3 ) )["pickup_area"] )
		assertEquals( listOf( "Off", "3×3", "5×5", "7×7", "11×11", "15×15", "29×29" ),
			ServerSettings.PICKUP_AREA_STEPS.map( ServerSettings.PICKUP_AREA.format ) )
	}

	/** pickup_area's range in the server's battle config table (src/custom/battle_config_init.inc). */
	@Test fun everyPickupAreaIsInTheServersRange() {
		assertTrue( ServerSettings.PICKUP_AREA_STEPS.all { it in 0..14 } )
	}

	@Test fun multiLevelUpIsOffUntilTurnedOn() {
		assertEquals( "0", battle( defaults )["multi_level_up"] )
		assertEquals( "1", battle( defaults.with( ServerSettings.MULTI_LEVEL_UP, true ) )["multi_level_up"] )
	}

	@Test fun eachAiPickGoesToItsOwnKey() {
		assertEquals( listOf( "1", "1", "1", "0", "1", "1" ), aiKeys.map { battle( defaults )[it] } )
		val conf = battle( defaults
			.with( ServerSettings.AI_CHAT, false ).with( ServerSettings.AI_REPLIES, false )
			.with( ServerSettings.AI_SHOPS, false ).with( ServerSettings.AI_ROUTINE, true )
			.with( ServerSettings.AI_SKILLS, false ).with( ServerSettings.AI_PARTIES, false ) )
		assertEquals( listOf( "0", "0", "0", "1", "0", "0" ), aiKeys.map { conf[it] } )
	}

	@Test fun transcendentShareStartsAsTheServerShipsIt() {
		assertEquals( "30", battle( defaults )["population_engine_trans_pct"] )
		assertEquals( "70", battle( defaults.with( ServerSettings.AI_TRANS, 70 ) )["population_engine_trans_pct"] )
		assertTrue( ServerSettings.TRANS_STEPS.all { it in 0..100 } ) // the server's range
	}

	@Test fun shopsStartAsTheServerShipsThem() {
		val conf = battle( defaults )
		assertEquals( "100", conf["population_engine_vendor_pct"] )
		assertEquals( "1", conf["population_engine_vendor_towns"] )
		assertEquals( "100", conf["population_engine_vendor_price_pct"] )
		assertEquals( "900000", conf["population_engine_vendor_shift_min_ms"] )
		assertEquals( "2700000", conf["population_engine_vendor_shift_max_ms"] )
		val kinds = listOf( "loot", "supplies", "gear", "cards" ).map { conf["population_engine_vendor_$it"] }
		assertEquals( listOf( "1", "1", "1", "0" ), kinds )
	}

	@Test fun eachShopPickGoesToItsOwnKey() {
		val conf = battle( defaults
			.with( ServerSettings.SHOPS_PER_TOWN, 300 ).with( ServerSettings.SHOP_TOWNS, 2 ).with( ServerSettings.SHOP_PRICES, 50 )
			.with( ServerSettings.SHOP_LOOT, false ).with( ServerSettings.SHOP_SUPPLIES, false ).with( ServerSettings.SHOP_GEAR, false )
			.with( ServerSettings.SHOP_CARDS, true ) )
		assertEquals( "300", conf["population_engine_vendor_pct"] )
		assertEquals( "2", conf["population_engine_vendor_towns"] )
		assertEquals( "50", conf["population_engine_vendor_price_pct"] )
		val kinds = listOf( "loot", "supplies", "gear", "cards" ).map { conf["population_engine_vendor_$it"] }
		assertEquals( listOf( "0", "0", "0", "1" ), kinds )
	}

	/** A shift is half to one and a half times the step; Never writes 0, which the server reads as no moves. */
	@Test fun shopsMoveSetsTheShiftRange() {
		val shifts = ServerSettings.SHOP_MOVE_STEPS.map { minutes ->
			battle( defaults.with( ServerSettings.SHOPS_MOVE, minutes ) ).let {
				it["population_engine_vendor_shift_min_ms"] + "-" + it["population_engine_vendor_shift_max_ms"]
			}
		}
		assertEquals( listOf( "0-0", "300000-900000", "900000-2700000", "1800000-5400000" ), shifts )
	}

	/** The heal timer ticks every 500 ms (NATURAL_HEAL_INTERVAL), the least the server takes. */
	@Test fun regenSpeedDividesTheHealIntervals() {
		val official = battle( defaults )
		assertEquals( "6000", official["natural_healhp_interval"] )
		assertEquals( "8000", official["natural_healsp_interval"] )
		val twice = battle( defaults.with( ServerSettings.REGEN, 2 ) )
		assertEquals( "3000", twice["natural_healhp_interval"] )
		assertEquals( "4000", twice["natural_healsp_interval"] )
		for( step in ServerSettings.REGEN_STEPS ) {
			val conf = battle( defaults.with( ServerSettings.REGEN, step ) )
			assertTrue( conf["natural_healhp_interval"]!!.toInt() >= 500 )
			assertTrue( conf["natural_healsp_interval"]!!.toInt() >= 500 )
		}
	}

	@Test fun deathPenaltyGoesToBaseAndJob() {
		assertEquals( "100", battle( defaults )["death_penalty_base"] )
		val conf = battle( defaults.with( ServerSettings.DEATH_PENALTY, 0 ) )
		assertEquals( "0", conf["death_penalty_base"] )
		assertEquals( "0", conf["death_penalty_job"] )
		assertEquals( listOf( "Off", "0.25%", "0.5%", "1%", "2%" ), ServerSettings.DEATH_PENALTY_STEPS.map( ServerSettings.DEATH_PENALTY.format ) )
	}

	@Test fun partyBonusIsOffUntilPicked() {
		assertEquals( "0", battle( defaults )["party_even_share_bonus"] )
		assertEquals( "10", battle( defaults.with( ServerSettings.PARTY_BONUS, 10 ) )["party_even_share_bonus"] )
		assertEquals( listOf( "Off", "+5%", "+10%", "+15%", "+20%", "+25%", "+50%" ),
			ServerSettings.PARTY_BONUS_STEPS.map( ServerSettings.PARTY_BONUS.format ) )
	}

	/** Each setting saves under its own key of its store: none overwrites another's pick. */
	@Test fun noTwoSettingsShareAKey() {
		val keys = ServerSettings.all.map { it.store to it.key }
		assertEquals( keys.distinct(), keys )
	}

	@Test fun rateStepsGoFromOneToAThousand() {
		assertEquals( listOf( 1, 2, 3, 5, 10, 25, 50, 100, 250, 500, 1000 ), ServerSettings.RATE_STEPS )
	}

	@Test fun everyStepDefaultIsOneOfItsSteps() {
		for( setting in ServerSettings.all.filterIsInstance<ServerSettings.Step>() )
			assertTrue( setting.key, setting.default in setting.steps )
	}

	private fun npcLines( values: ServerSettings.Values ) =
		ServerConf.npcFile( values ).lines().filter { it.isNotBlank() && !it.startsWith( "//" ) }

	@Test fun npcsAsTheyStartWriteNothing() {
		assertEquals( emptyList<String>(), npcLines( defaults ) )
	}

	@Test fun eachNpcOffBecomesADelnpcLine() {
		val ( jobMaster, _, healer ) = ServerSettings.NPCS
		val lines = npcLines( defaults.with( jobMaster, false ).with( healer, false ) )
		assertEquals( listOf( "delnpc: npc/custom/jobmaster.txt", "delnpc: npc/custom/healer.txt" ), lines )
	}

	@Test fun anNpcTheServerLeavesOutIsLoadedWhenTurnedOn() {
		val platinum = ServerSettings.NPCS.first { it.file == "platinum_skills" }
		assertEquals( false, defaults[platinum] )
		assertEquals( listOf( "npc: npc/custom/platinum_skills.txt" ), npcLines( defaults.with( platinum, true ) ) )
	}

	/** Each helper is one the server loads, and the off file comes after them (delnpc only drops a file already listed). */
	@Test fun theServerLoadsEveryHelperBeforeTheOffFile() {
		val conf = File( "../../server/npc/scripts_custom.conf" ).readLines().map { it.substringBefore( "//" ).trim() }
		val offAt = conf.indexOf( "import: npc/nostalre_off.conf" )
		assertTrue( "scripts_custom.conf imports npc/nostalre_off.conf", offAt >= 0 )
		for( npc in ServerSettings.NPCS + ServerSettings.EXTRAS ) {
			assertTrue( npc.file, File( "../../server/npc/custom/${npc.file}.txt" ).isFile )
			val at = conf.indexOf( "npc: npc/custom/${npc.file}.txt" )
			// on to start with: one the server loads; off: one it leaves out, else turning it on would load it twice
			if( npc.default )
				assertTrue( npc.file, at in 0 until offAt )
			else
				assertEquals( npc.file, -1, at )
		}
	}

	@Test fun bossesComeBackFasterByTheDelayDivided() {
		assertEquals( "100", battle( defaults )["boss_spawn_delay"] )
		assertEquals( "20", battle( defaults.with( ServerSettings.BOSS_RESPAWN, 5 ) )["boss_spawn_delay"] )
	}

	@Test fun companionsStartAsTheServerShipsThemAndFitAParty() {
		val shipped = parse( File( "../../server/conf/battle/population_engine.conf" ).readText() )["population_engine_companion_max"]
		assertEquals( shipped, battle( defaults )["population_engine_companion_max"] )
		assertEquals( "0", battle( defaults.with( ServerSettings.COMPANIONS, 0 ) )["population_engine_companion_max"] )
		assertTrue( ServerSettings.COMPANION_STEPS.all { it in 0..11 } ) // the server's range: a party of 12 less the player
	}

	/** The plan's table, as rAthena's own numbers. */
	@Test fun playStylesWriteWhatTheySay() {
		val keys = listOf( "base_exp_rate", "job_exp_rate", "quest_exp_rate", "item_rate_common", "item_rate_card",
			"death_penalty_base", "death_penalty_job", "boss_spawn_delay" )
		fun conf( style: PlayStyle ) = battle( style.apply( defaults ) ).let { conf -> keys.map { conf.getValue( it ).toInt() } }
		assertEquals( listOf( 100, 100, 100, 100, 100, 100, 100, 100 ), conf( PlayStyle.CLASSIC ) )
		assertEquals( listOf( 500, 500, 300, 300, 500, 0, 0, 50 ), conf( PlayStyle.SOLO ) )
		assertEquals( listOf( 2500, 2500, 1000, 1000, 2500, 0, 0, 20 ), conf( PlayStyle.WEEKEND ) )
		assertEquals( listOf( "npc: npc/custom/etc/quest_warper.txt", "delnpc: npc/custom/warper.txt" ).toSet(), npcLines( PlayStyle.CLASSIC.apply( defaults ) ).toSet() )
		assertEquals( emptyList<String>(), npcLines( PlayStyle.SOLO.apply( defaults ) ) )
		assertEquals( listOf( "npc: npc/custom/etc/mvp_room.txt" ), npcLines( PlayStyle.WEEKEND.apply( defaults ) ) )
	}

	/** Every style's value is one the settings offer, else it would read back as the default. */
	@Test fun aStyleReadsBackAndKeepsTheOtherPicks() {
		val mine = defaults.with( ServerSettings.MAX_AI, 50 )
		for( style in PlayStyle.entries ) {
			val values = style.apply( mine )
			assertEquals( values, ServerSettings.read( ServerSettings.toMap( values ) ) )
			assertEquals( style, PlayStyle.of( values ) )
			assertEquals( 50, values[ServerSettings.MAX_AI] )
			// one style after another leaves nothing of the first
			assertEquals( values, style.apply( PlayStyle.WEEKEND.apply( mine ) ) )
		}
		assertEquals( null, PlayStyle.of( PlayStyle.SOLO.apply( mine ).with( ServerSettings.BASE_EXP, 10 ) ) )
	}

	@Test fun onlyOneWarperStandsInTheTowns() {
		val lines = npcLines( defaults.with( ServerSettings.EXPLORER_WARPER, true ).with( ServerSettings.WARPER, false ) )
		assertEquals( 1, lines.count { it == "delnpc: npc/custom/warper.txt" } )
		assertTrue( "delnpc: npc/custom/warper.txt" !in npcLines( defaults ) )
	}

	@Test fun theSeasonsEventIsLoadedOnItsDays() {
		fun lines( season: Season, day: String ) = ServerConf.npcFile( defaults.with( ServerSettings.SEASON, season.ordinal ), LocalDate.parse( day ) )
			.lines().filter { it.startsWith( "npc:" ) }
		assertEquals( emptyList<String>(), lines( Season.OFF, "2026-12-24" ) )
		assertEquals( listOf( "npc: npc/events/christmas_2013.txt" ), lines( Season.BY_DATE, "2026-12-24" ) )
		assertEquals( emptyList<String>(), lines( Season.BY_DATE, "2026-06-15" ) )
		assertEquals( "a picked one runs all year", listOf( "npc: npc/events/easter_2010.txt" ), lines( Season.EASTER, "2026-12-24" ) )
	}

	@Test fun seasonsAsTheCalendarHasThem() {
		val days = mapOf( "2026-11-30" to null, "2026-12-01" to Season.CHRISTMAS, "2027-01-06" to Season.CHRISTMAS, "2027-01-07" to null,
			"2027-02-14" to Season.VALENTINE, "2027-02-22" to null, "2027-03-28" to Season.EASTER, "2027-03-20" to null, "2027-04-05" to null,
			"2026-10-31" to Season.HALLOWEEN, "2026-11-08" to null )
		for( ( day, season ) in days )
			assertEquals( day, season, Season.on( LocalDate.parse( day ) ) )
		val easters = listOf( "2024-03-31", "2025-04-20", "2026-04-05", "2027-03-28", "2038-04-25" ).map { LocalDate.parse( it ) }
		for( easter in easters )
			assertEquals( easter, Season.easter( easter.year ) )
	}

	/** Each event is a script the server has and does not load by itself. */
	@Test fun everySeasonsScriptIsThereAndNotYetLoaded() {
		val confs = File( "../../server/npc" ).walk().maxDepth( 2 ).filter { it.extension == "conf" && it.name != "nostalre_off.conf" }.toList()
		assertTrue( confs.size > 3 )
		for( file in Season.entries.mapNotNull { it.file } ) {
			assertTrue( file, File( "../../server/npc/events/$file.txt" ).isFile )
			assertTrue( file, confs.none { conf -> conf.readLines().any { it.trim() == "npc: npc/events/$file.txt" } } )
		}
	}

	/** Permission and group names as the server's own file has them; a wrong one is an error in its log. */
	@Test fun adventurersKeepTheAttendanceRewards() {
		val shipped = File( "../../server/conf/groups.yml" ).readText()
		assertTrue( "  - Id: 1\n    Name: Super Player\n" in shipped )
		assertTrue( "import: conf/import/groups.yml" in shipped.lowercase().replace( "- path", "import" ) )
		assertTrue( "  - Id: ${Account.Group.ADVENTURER.id}\n    Permissions:\n      attendance: true\n" in ServerConf.groupsFile() )
		assertEquals( listOf( 0, 1, 99 ), Account.Group.entries.map { it.id } )
		assertTrue( "  - Id: 99\n" in shipped )
	}

	@Test fun starterWingsOffByDefaultAndWriteNothing() {
		assertEquals( false, defaults[ServerSettings.STARTER_WINGS] )
		assertTrue( parse( ServerConf.wingsCharFile( false, "1201,1,2", "1681,1,2" ) ).isEmpty() )
		assertTrue( "Body:" !in ServerConf.wingsItemFile( false ) )
	}

	@Test fun starterWingsGoAfterTheServersOwnItems() {
		val conf = parse( ServerConf.wingsCharFile( true, "1201,1,2:2301,1,16:23484,1,0", "1681,1,2:2301,1,16" ) )
		assertEquals( "1201,1,2:2301,1,16:23484,1,0:12887,1,0:602,1,0", conf["start_items"] )
		assertEquals( "1681,1,2:2301,1,16:12887,1,0:602,1,0", conf["start_items_doram"] )
	}

	@Test fun starterWingsWithoutTheServersItemsStillGiveTheWings() {
		val conf = parse( ServerConf.wingsCharFile( true, null, " " ) )
		assertEquals( "12887,1,0:602,1,0", conf["start_items"] )
		assertEquals( "12887,1,0:602,1,0", conf["start_items_doram"] )
	}

	@Test fun starterWingsMakeButterflyWingsEndlessAndKept() {
		val yml = ServerConf.wingsItemFile( true )
		assertTrue( yml.startsWith( "# " ) )
		assertTrue( "Type: ITEM_DB" in yml && "Version: 3" in yml )
		assertTrue( "  - Id: 602\n    Flags:\n      NoConsume: true\n    Trade:\n      NoDrop: true\n      NoSell: true\n" in yml )
	}

	@Test fun theWingsAndTheServersStartItemsAreRealIds() {
		// the server's own lines, which the wings follow; 12887 and 602 exist in its item tables
		val conf = parse( File( "../../server/conf/char_athena.conf" ).readText() )
		assertTrue( conf["start_items"]!!.isNotBlank() && conf["start_items_doram"]!!.isNotBlank() )
		val items = File( "../../server/db/re/item_db_usable.yml" ).readText()
		assertTrue( "  - Id: 12887\n" in items && "  - Id: 602\n" in items )
	}

	/** A backup carries every pick, and one from before a setting was there leaves it as it is. */
	@Test fun picksReadBackFromTheirMap() {
		val values = defaults.with( ServerSettings.STARTER_WINGS, true ).with( ServerSettings.QUEST_EXP, 10 ).with( ServerSettings.NPCS[1], false )
		assertEquals( values, ServerSettings.read( ServerSettings.toMap( values ) ) )
	}

	/** The setting's lines in the servers' own conf files, commented out or not: a typo would be ignored, silently. */
	private fun known( name: String ) = File( "../../server/conf/$name" ).readLines()
		.map { it.trim().removePrefix( "//" ).trim().substringBefore( ':' ) }.toSet()

	@Test fun aSleepingDeviceAndQuickReconnectsKeepTheirConnection() {
		val packet = parse( ServerConf.packetFile() )
		assertTrue( "longer than a night", packet.getValue( "stall_time" ).toInt() >= 12 * 60 * 60 )
		assertEquals( "127.0.0.1", packet["allow"] )
		assertTrue( known( "packet_athena.conf" ).containsAll( packet.keys ) )
	}

	@Test fun charactersAreSavedEveryMinute() {
		val map = parse( ServerConf.mapFile() )
		assertEquals( "60", map["autosave_time"] )
		assertTrue( known( "map_athena.conf" ).containsAll( map.keys ) )
	}

	@Test fun everyServerPutsTheTimeInItsLog() {
		assertTrue( "rAthena keeps 19 characters", ServerConf.TIMESTAMPS.substringAfter( ": " ).length <= 19 )
		for( ( text, conf ) in listOf( ServerConf.mapFile() to "map_athena.conf", ServerConf.loginFile() to "login_athena.conf" ) ) {
			assertTrue( conf, ServerConf.TIMESTAMPS in text.lines() )
			assertTrue( conf, "timestamp_format" in known( conf ) )
		}
	}

	/** The shipped conf stays as it is. */
	@Test fun reliabilitySettingsGoIntoTheImportFolderOnly() {
		val server = java.nio.file.Files.createTempDirectory( "server" ).toFile()
		try {
			ServerConf.writeReliability( server )
			assertEquals( setOf( "conf/import/packet_conf.txt", "conf/import/map_conf.txt", "conf/import/login_conf.txt", "conf/import/groups.yml" ),
				server.walk().filter { it.isFile }.map { it.relativeTo( server ).path }.toSet() )
		} finally {
			server.deleteRecursively()
		}
	}
}
