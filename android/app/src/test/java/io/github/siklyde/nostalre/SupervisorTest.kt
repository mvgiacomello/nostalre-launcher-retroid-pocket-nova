package io.github.siklyde.nostalre

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList

class SupervisorTest {
	/** What happened, in order: "start map-server", "term map-server", "exit map-server"... */
	private val events = CopyOnWriteArrayList<String>()

	private inner class Child( val name: String ) : Supervisor.Child {
		private val lock = Object()
		private var code: Int? = null
		@Volatile var log = ""
		/** What it does when asked to stop: exit at once, unless a test says otherwise */
		@Volatile var onTerminate: () -> Unit = { exit( 0 ) }

		fun exit( exitCode: Int ) = synchronized( lock ) {
			if( code == null ) {
				code = exitCode
				events += "exit $name"
				lock.notifyAll()
			}
		}

		override val alive get() = synchronized( lock ) { code == null }

		override fun waitFor( timeoutMs: Long ): Int? = synchronized( lock ) {
			val deadline = System.nanoTime() / 1_000_000 + timeoutMs
			while( code == null ) {
				val left = deadline - System.nanoTime() / 1_000_000
				if( left <= 0 )
					break
				lock.wait( left )
			}
			code
		}

		override fun awaitExit() = synchronized( lock ) { while( code == null ) lock.wait() }

		override fun terminate() {
			events += "term $name"
			onTerminate()
		}

		override fun kill() {
			events += "kill $name"
			exit( 137 )
		}

		override fun logSize() = log.length.toLong()

		override fun logged( text: String, from: Long ) = log.substring( from.toInt() ).contains( text )
	}

	private val children = CopyOnWriteArrayList<Child>()
	private fun child( name: String ) = children.last { it.name == name }

	private inner class Host : Supervisor.Host {
		val statuses = CopyOnWriteArrayList<ServerStatus>()
		val deaths = CopyOnWriteArrayList<String>()
		@Volatile var othersPort: Int? = null
		@Volatile var onLaunch: ( Child ) -> Unit = { }
		@Volatile var closed = emptySet<String>()
		/** Whether a server that starts finds the one it needs, as that one's log tells */
		@Volatile var links = true

		override fun prepare() { events += "prepare" }

		override fun launch( spec: ServerSpec ): Supervisor.Child {
			events += "start ${spec.name}"
			return Child( spec.name ).also {
				children += it
				if( links )
					specs.firstOrNull { it.client == spec.name }?.let { needed -> child( needed.name ).log += "${needed.linked}." }
				onLaunch( it )
			}
		}

		override fun portOpen( port: Int ): Boolean {
			val name = specs.first { it.port == port }.name
			return port == othersPort || ( name !in closed && children.any { it.name == name && it.alive } )
		}

		override fun died( spec: ServerSpec, exitCode: Int, uptimeMs: Long ) { deaths += "${spec.name} $exitCode" }
		override fun status( status: ServerStatus ) { if( statuses.lastOrNull() !== status ) statuses += status }
		override fun stopped() { events += "stopped" }
		override fun now() = System.nanoTime() / 1_000_000
	}

	private val specs = ServerService.specs( emptyList() )
	private val host = Host()
	private var supervisor: Supervisor? = null

	private fun supervise( limit: Int = 5, linkMs: Long = 60_000, joinMs: Long = 60_000, stopMs: Long? = null, drainMs: Long = 150 ) = Supervisor(
		if( stopMs == null ) specs else specs.map { ServerSpec( it.name, it.program, it.args, it.port, it.needed, it.client, it.linked, it.unlinked, stopMs ) },
		ServerService.STOP_ORDER, host,
		RestartPolicy( listOf( 5 ), 60_000 ) { limit },
		Supervisor.Timing( pollMs = 2, portFreeMs = 50, drainMs = drainMs, linkMs = linkMs, joinMs = joinMs ),
	).also {
		supervisor = it
		it.start()
	}

	private fun until( what: String, condition: () -> Boolean ) {
		val deadline = System.nanoTime() + 5_000_000_000
		while( !condition() ) {
			assertTrue( "$what; events: $events", System.nanoTime() < deadline )
			Thread.sleep( 2 )
		}
	}

	private fun running() = until( "all running" ) { host.statuses.lastOrNull() === ServerStatus.Running }

	private fun Supervisor.end() {
		stop()
		assertTrue( "still stopping; events: $events", join( 5_000 ) )
	}

	@After fun leaveNothingRunning() {
		supervisor?.stop()
		children.forEach { it.exit( 0 ) }
		supervisor?.join( 5_000 )
	}

	@Test fun startsInOrderEachOnceTheOneItNeedsAnswers() {
		host.closed = setOf( "char-server" )
		supervise()
		until( "char started" ) { "start char-server" in events }
		Thread.sleep( 30 )
		assertEquals( listOf( "prepare", "start login-server", "start char-server" ), events.toList() )
		host.closed = emptySet()
		running()
		assertEquals( listOf( "start login-server", "start char-server", "start map-server", "start grf-server" ), events.drop( 1 ) )
	}

	/** rAthena's map server opens its port a second before it tells the char server its maps: no character gets in until then. */
	@Test fun theyRunOnceTheyHaveFoundEachOther() {
		host.links = false
		supervise()
		until( "all started" ) { "start grf-server" in events }
		child( "login-server" ).log += "Connection of the char-server 'nostalRE' accepted."
		Thread.sleep( 50 )
		assertFalse( host.statuses.any { it === ServerStatus.Running } )
		child( "char-server" ).log += "Map-server 0 loading complete."
		running()
	}

	/** Their logs are only words: without the ones looked for, the game still starts. */
	@Test fun aLinkThatIsNeverLoggedDelaysTheGameOnly() {
		host.links = false
		supervise( joinMs = 30 )
		running()
	}

	/** The point of F2: the map server's last save goes through the char server. */
	@Test fun stopsOneAfterTheOtherAndTheMapServerFirst() {
		host.onLaunch = { child -> if( child.name == "map-server" ) child.onTerminate = {
			// it takes a moment to save, and the char server a moment to read it
			Thread {
				Thread.sleep( 40 )
				child.exit( 0 )
				Thread.sleep( 40 )
				events += "saved"
				child( "char-server" ).log += "Map-server #0 has disconnected."
			}.start()
		} }
		// the save is waited for as long as a slow machine takes with it
		val supervisor = supervise( drainMs = 60_000 )
		running()
		events.clear()
		supervisor.end()
		assertEquals( listOf(
			"term map-server", "exit map-server", "saved", "term char-server", "exit char-server",
			"term login-server", "exit login-server", "term grf-server", "exit grf-server", "stopped",
		), events.toList() )
		assertTrue( host.statuses.last() === ServerStatus.Stopped )
	}

	@Test fun anEarlierDisconnectDoesNotPassForTheLastSave() {
		val supervisor = supervise()
		running()
		child( "char-server" ).log = "Map-server #0 has disconnected."
		val began = System.nanoTime()
		supervisor.end()
		assertTrue( "waited for the line to come again", System.nanoTime() - began >= 140_000_000 )
	}

	@Test fun aServerThatHangsIsKilledAndTheOthersStillStop() {
		host.onLaunch = { if( it.name == "map-server" ) it.onTerminate = { } }
		val supervisor = supervise( stopMs = 50 )
		running()
		events.clear()
		supervisor.end()
		assertEquals( listOf( "term map-server", "kill map-server", "exit map-server", "term char-server" ), events.take( 4 ) )
		assertTrue( "stopped" in events )
	}

	@Test fun aDeadServerComesBackAloneAndIsReported() {
		supervise()
		running()
		host.statuses.clear()
		child( "map-server" ).exit( 139 )
		running()
		assertEquals( listOf( "map-server 139" ), host.deaths.toList() )
		assertEquals( 2, events.count { it == "start map-server" } )
		assertEquals( 1, events.count { it == "start char-server" } )
		assertTrue( host.statuses.first() is ServerStatus.Restarting )
	}

	/** rAthena's map server keeps its players while the char server is away, and saves them when it is back. */
	@Test fun theMapServerStaysWhenTheCharServerComesBack() {
		supervise()
		running()
		host.statuses.clear()
		child( "char-server" ).exit( 1 )
		until( "char back" ) { events.count { it == "start char-server" } == 2 }
		child( "char-server" ).log += "Map-server 0 loading complete."
		running()
		assertEquals( 1, events.count { it == "start map-server" } )
		assertFalse( "term map-server" in events )
	}

	@Test fun aMapServerThatNeverFindsTheCharServerAgainIsRestarted() {
		supervise( linkMs = 60 )
		running()
		host.statuses.clear()
		child( "char-server" ).exit( 1 )
		running()
		assertTrue( events.indexOf( "term map-server" ) > events.lastIndexOf( "start char-server" ) )
		assertEquals( 2, events.count { it == "start map-server" } )
		assertEquals( "its restart is no crash of its own", listOf( "char-server 1" ), host.deaths.toList() )
	}

	@Test fun givesUpOnAServerThatKeepsDyingAndStopsTheRest() {
		host.onLaunch = { if( it.name == "map-server" ) it.exit( 139 ) }
		val supervisor = supervise( limit = 3 )
		assertTrue( supervisor.join( 5_000 ) )
		val failed = host.statuses.last() as ServerStatus.Failed
		assertEquals( "map-server", failed.name )
		assertEquals( ServerStatus.Reason.KEEPS_STOPPING, failed.reason )
		assertEquals( 3, events.count { it == "start map-server" } )
		assertTrue( children.none { it.alive } )
		assertTrue( "the save is backed up then too", "stopped" in events )
	}

	/** The hub's pictures come from grf-server; the game itself never asks it: no reason to end a game. */
	@Test fun theGameGoesOnWithoutTheServerOfTheHubsPictures() {
		host.onLaunch = { if( it.name == "grf-server" ) it.exit( 134 ) }
		val supervisor = supervise( limit = 3 )
		running()
		assertEquals( 3, events.count { it == "start grf-server" } )
		assertTrue( listOf( "login-server", "char-server", "map-server" ).all { child( it ).alive } )
		// and the others are still looked after
		host.statuses.clear()
		child( "map-server" ).exit( 139 )
		running()
		assertEquals( 2, events.count { it == "start map-server" } )
		supervisor.end()
		assertTrue( host.statuses.last() === ServerStatus.Stopped )
	}

	@Test fun anotherAppOnThePicturesPortDoesNotKeepTheGameFromStarting() {
		host.othersPort = 8001
		supervise()
		running()
		assertFalse( "start grf-server" in events )
	}

	@Test fun aPortSomeoneElseHoldsIsNotTakenForTheServer() {
		host.othersPort = 6900
		assertTrue( supervise().join( 5_000 ) )
		val failed = host.statuses.last() as ServerStatus.Failed
		assertEquals( ServerStatus.Reason.PORT_TAKEN, failed.reason )
		assertEquals( 6900, failed.port )
		assertFalse( "start login-server" in events )
	}

	@Test fun stoppingWhileOneIsStartingLeavesNothing() {
		host.closed = setOf( "login-server" )
		val supervisor = supervise()
		until( "login started" ) { "start login-server" in events }
		supervisor.end()
		assertTrue( children.none { it.alive } )
		assertFalse( "start char-server" in events )
		assertTrue( host.statuses.last() === ServerStatus.Stopped )
	}

	@Test fun aProgramThatCannotRunCountsAsADeath() {
		host.onLaunch = { if( it.name == "login-server" ) throw IOException( "no such file" ) }
		assertTrue( supervise( limit = 2 ).join( 5_000 ) )
		assertEquals( "login-server", ( host.statuses.last() as ServerStatus.Failed ).name )
	}

	@Test fun restartsWaitLongerEachTimeUntilTheLimit() {
		val policy = RestartPolicy( listOf( 1, 2, 5 ), windowMs = 1000 ) { if( it == "map-server" ) 3 else 5 }
		assertEquals( listOf( 1L, 2L, 5L, 5L ), ( 1L..4L ).map { policy.died( "char-server", it )!!.delayMs } )
		assertNull( policy.died( "char-server", 5 ) )
		assertNotNull( "counted by server", policy.died( "map-server", 5 ) )
		assertNotNull( policy.died( "map-server", 6 ) )
		assertNull( policy.died( "map-server", 7 ) )
	}

	@Test fun deathsLongAgoAreForgotten() {
		val policy = RestartPolicy( listOf( 1, 2 ), windowMs = 100 ) { 3 }
		repeat( 20 ) { assertNotNull( policy.died( "map-server", it * 60L ) ) }
	}

	@Test fun exitCodesReadAsSignals() {
		assertEquals( "signal 11 (SIGSEGV)", ServerProcess.describe( 139 ) )
		assertEquals( "signal 9 (SIGKILL)", ServerProcess.describe( 137 ) )
		assertEquals( "exit code 1", ServerProcess.describe( 1 ) )
	}
}
