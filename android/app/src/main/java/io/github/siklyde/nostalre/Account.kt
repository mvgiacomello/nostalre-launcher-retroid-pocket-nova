package io.github.siklyde.nostalre

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase

/** A world's one player account: named by the user, same password everywhere (offline game, nothing to protect). */
object Account {
	const val PASSWORD = "ragnarokoffline"

	/** What the account may do, by its rAthena group [id] (conf/groups.yml). */
	enum class Group( val id: Int, val label: String, val about: String ) {
		PLAYER( 0, "Player", "Just the game: no commands but the few every rAthena player has." ),
		ADVENTURER( 1, "Adventurer", "The commands that suit playing alone, like @go, @autoloot, @whodrops, @mobinfo and @refresh. Type @commands in chat for all." ),
		GM( 99, "GM", "Every command, and a Game Master page in the game's menu: any item, upgrade, map, monster or level. It can take the fun out of a world quickly." );

		companion object {
			/** The group an account of the database is in: a GM stays one, everyone else plays as an Adventurer. */
			fun of( id: Int ) = if( id >= GM.id ) GM else ADVENTURER

			fun picked( id: Int ): Group? = entries.firstOrNull { it.id == id }
		}
	}

	/** rAthena's userid limit, kept to characters safe in SQL and packets. */
	val NAME = Regex( "[A-Za-z0-9_]{4,23}" )

	private const val KEY_NAME = "username"
	/** The [Group] picked: the database alone can't tell a Player from an account of before there was a choice */
	private const val KEY_GROUP = "group"

	fun name( context: Context, world: World = World.current( context ) ): String? = prefs( context, world ).getString( KEY_NAME, null )

	/**
	 * Saves [name] and makes the database match: the player account is renamed (its characters stay with it), or one
	 * is created. The servers' own account (sex 'S') is left alone.
	 */
	fun setName( context: Context, name: String, world: World = World.current( context ) ) {
		SaveDb.open( context, world ).use { db ->
			val values = ContentValues().apply {
				put( "userid", name )
				put( "user_pass", PASSWORD )
			}
			val id = playerId( db )
			if( id != null ) {
				db.update( "login", values, "account_id = ?", arrayOf( id.toString() ) )
			} else {
				values.put( "sex", "M" )
				values.put( "email", "a@a.com" )
				values.put( "group_id", ( picked( context, world ) ?: Group.ADVENTURER ).id )
				db.insertOrThrow( "login", null, values )
			}
		}
		prefs( context, world ).edit().putString( KEY_NAME, name ).apply()
	}

	/**
	 * After another save took the place of this one: goes by its player account's name, with the password the app uses,
	 * in the [group] its backup says (null: what its database has).
	 */
	fun adopt( context: Context, group: Group? = null, world: World = World.current( context ) ) {
		val name = userid( context, world )
		prefs( context, world ).edit().remove( KEY_GROUP ).commit()
		if( name == null )
			return forget( context, world )
		setName( context, name, world )
		setGroup( context, group ?: group( context, world ), world )
	}

	/** A world's new save goes by the username its player has in another one, if any: not asked for twice. */
	fun carryOver( context: Context, world: World ) {
		if( name( context, world ) == null )
			World.entries.firstNotNullOfOrNull { name( context, it ) }?.let { setName( context, it, world ) }
	}

	/**
	 * The save's account and the name the app logs in with are the same again, when the app was killed between the two:
	 * the save's wins, and gets one when it has none.
	 */
	fun settle( context: Context ) {
		val world = World.current( context )
		val name = name( context, world )
		val inSave = userid( context, world )
		if( inSave != null && inSave != name )
			adopt( context, world = world )
		else if( inSave == null && name != null )
			setName( context, name, world )
	}

	/** For a new save: the username is asked for again, which makes its account. */
	fun forget( context: Context, world: World = World.current( context ) ) = prefs( context, world ).edit().remove( KEY_NAME ).apply()

	private fun userid( context: Context, world: World ): String? = SaveDb.open( context, world ).use { db ->
		playerId( db )?.let { id -> db.rawQuery( "SELECT userid FROM login WHERE account_id = ?", arrayOf( id.toString() ) ).use { if( it.moveToFirst() ) it.getString( 0 ) else null } }
	}

	fun id( context: Context ): Int? = SaveDb.open( context ).use { playerId( it ) }

	/** The group picked; without a pick (an app or a save from before there was one), what the database says. */
	fun group( context: Context, world: World = World.current( context ) ): Group = picked( context, world ) ?: Group.of( SaveDb.open( context, world ).use { db ->
		val id = playerId( db ) ?: return Group.ADVENTURER
		db.rawQuery( "SELECT group_id FROM login WHERE account_id = ?", arrayOf( id.toString() ) ).use { if( it.moveToFirst() ) it.getInt( 0 ) else 0 }
	} )

	/** Read by the login-server at the next login. */
	fun setGroup( context: Context, group: Group, world: World = World.current( context ) ) {
		SaveDb.open( context, world ).use { db ->
			playerId( db )?.let { id -> db.update( "login", ContentValues().apply { put( "group_id", group.id ) }, "account_id = ?", arrayOf( id.toString() ) ) }
		}
		prefs( context, world ).edit().putInt( KEY_GROUP, group.id ).apply()
	}

	/** Accounts made before the choice, all plain players or GMs, get their [Group] once. */
	fun migrateGroup( context: Context ) {
		if( picked( context, World.current( context ) ) == null && id( context ) != null )
			setGroup( context, group( context ) )
	}

	private fun picked( context: Context, world: World ): Group? = Group.picked( prefs( context, world ).getInt( KEY_GROUP, -1 ) )

	/** The player account: the first one that is not the servers' (a database from elsewhere may have more). */
	private fun playerId( db: SQLiteDatabase ): Int? =
		db.rawQuery( "SELECT MIN(account_id) FROM login WHERE sex != 'S'", null ).use { if( it.moveToFirst() && !it.isNull( 0 ) ) it.getInt( 0 ) else null }

	private fun prefs( context: Context, world: World ) = world.prefs( context, "account" )
}
