package io.github.siklyde.nostalre

import java.io.IOException
import java.util.concurrent.locks.ReentrantLock
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.concurrent.withLock

/**
 * A backend server: its program, port, and how it ties to the others. The next one starts once a [needed] one's port is
 * open. [client] is the server that connects to this one: it finds its way back by itself when this one is restarted,
 * which this one's log shows with [linked]; [unlinked] is the line for it leaving, after everything it sent was read.
 */
class ServerSpec(
	val name: String,
	val program: String,
	val args: List<String>,
	val port: Int,
	val needed: Boolean = false,
	val client: String? = null,
	val linked: String? = null,
	val unlinked: String? = null,
	/** How long it may take to save and exit before it is killed */
	val stopMs: Long = 10_000,
	/** The game can do without it: when it can't run it is left out, and the others go on */
	val optional: Boolean = false,
)

/** What the servers are doing, for the hub and the notification. */
sealed interface ServerStatus {
	object Stopped : ServerStatus
	class Starting( val name: String, val step: Int, val steps: Int ) : ServerStatus
	object Running : ServerStatus
	/** [name] died and is coming back, for the [attempt]th time in a while */
	class Restarting( val name: String, val attempt: Int ) : ServerStatus
	object Stopping : ServerStatus
	/** Given up: everything is stopped until the player decides */
	class Failed( val name: String, val reason: Reason, val port: Int ) : ServerStatus

	enum class Reason { KEEPS_STOPPING, PORT_TAKEN }

	/** Whether server processes may exist (they hold the ports and the save) */
	val alive: Boolean get() = this !is Stopped && this !is Failed
}

/**
 * When a server that died comes back: soon the first time, later each time after, never past [limit] deaths within
 * [windowMs]: a server that dies on something in the save or the world would do so forever, and drain the battery.
 */
class RestartPolicy(
	private val delaysMs: List<Long> = listOf( 1_000, 2_000, 5_000, 15_000, 30_000 ),
	private val windowMs: Long = 10 * 60_000L,
	private val limit: ( name: String ) -> Int = { 5 },
) {
	class Restart( val attempt: Int, val delayMs: Long )

	private val deaths = mutableMapOf<String, List<Long>>()

	/** [name] died at [now]: when to start it again, or null to give up. */
	fun died( name: String, now: Long ): Restart? {
		val recent = deaths[name].orEmpty().filter { now - it < windowMs } + now
		deaths[name] = recent
		return if( recent.size >= limit( name ) ) null else Restart( recent.size, delaysMs[( recent.size - 1 ).coerceAtMost( delaysMs.lastIndex )] )
	}
}

/**
 * Keeps the servers running, from [start] until [stop]: starts [specs] in order, restarts one that dies, and at the end
 * stops them one after the other in [stopOrder], each only once the one before has handed over its last save. One
 * instance is one run. Its own thread does it all; only an exit or [stop] wakes it once everything is up.
 */
class Supervisor(
	private val specs: List<ServerSpec>,
	private val stopOrder: List<String>,
	private val host: Host,
	private val policy: RestartPolicy = RestartPolicy(),
	private val timing: Timing = Timing(),
) {
	/** A started server process and its log. */
	interface Child {
		val alive: Boolean
		/** Its exit code, or null when it still runs after [timeoutMs] */
		fun waitFor( timeoutMs: Long ): Int?
		/** Waits for its exit, however long, without polling: hours of play pass in here */
		fun awaitExit()
		/** Asks it to save and exit (SIGTERM) */
		fun terminate()
		fun kill()
		/** How much it has logged; for [logged] */
		fun logSize(): Long
		/** Whether it logged [text] past [from] */
		fun logged( text: String, from: Long ): Boolean
	}

	interface Host {
		/** Before the first server: configuration, leftovers of a killed run */
		fun prepare()
		fun launch( spec: ServerSpec ): Child
		fun portOpen( port: Int ): Boolean
		/** A server ended by itself: its log is still the run's */
		fun died( spec: ServerSpec, exitCode: Int, uptimeMs: Long )
		fun status( status: ServerStatus )
		/** Every server has exited: the save is complete and nobody else writes it */
		fun stopped()
		/** Milliseconds, only going forward */
		fun now(): Long
	}

	class Timing(
		val pollMs: Long = 100,
		/** A port still open from before: the last servers may be leaving */
		val portFreeMs: Long = 10_000,
		/** For the last save to be read after the server that sent it has exited */
		val drainMs: Long = 5_000,
		/** For a server to find a restarted one again (rAthena tries every 10 s) */
		val linkMs: Long = 40_000,
		/** The same for one that has just started: its port answers before it has found the other */
		val joinMs: Long = 15_000,
	)

	private class Run( val child: Child, val since: Long ) {
		var ready = false
		/** Until when its client has to be back, or null when it is, or there was none */
		var linkBy: Long? = null
		/** Until when it is waited for to find the server it needs, whose log tells from [joinFrom] on; null when it has */
		var joinBy: Long? = null
		var joinFrom = 0L
	}

	private val lock = ReentrantLock()
	private val changed = lock.newCondition()
	private var stopping = false
	private val running = mutableMapOf<String, Run>()
	private val startAt = mutableMapOf<String, Long>()
	private var restarting: ServerStatus.Restarting? = null
	/** [ServerSpec.optional] ones that could not run */
	private val without = mutableSetOf<String>()
	private var worker: Thread? = null

	fun start() = lock.withLock {
		check( worker == null ) { "one run per supervisor" }
		worker = thread( name = "servers" ) { run() }
	}

	/** Stops everything, in order; returns at once ([Host.stopped] and the status tell when it is done). */
	fun stop() = lock.withLock {
		stopping = true
		changed.signalAll()
	}

	/** Waits for the run to be over: every process gone and the save complete. */
	fun join( timeoutMs: Long ): Boolean {
		worker?.join( timeoutMs )
		return worker?.isAlive != true
	}

	private fun stopRequested() = lock.withLock { stopping }

	private fun pause( ms: Long ) = lock.withLock { if( !stopping ) changed.await( ms, TimeUnit.MILLISECONDS ) }

	private fun run() {
		var failure: ServerStatus.Failed? = null
		try {
			host.prepare()
			while( !stopRequested() && failure == null ) {
				failure = reap() ?: startNext()
				if( failure == null )
					settle()
			}
		} finally {
			host.status( ServerStatus.Stopping )
			shutdown()
			// the snapshot is worth having, not worth a crash
			runCatching { host.stopped() }
			host.status( failure ?: ServerStatus.Stopped )
		}
	}

	/** Servers that died: when they come back, or the failure of one that did it too often. */
	private fun reap(): ServerStatus.Failed? {
		for( spec in specs ) {
			val run = running[spec.name] ?: continue
			if( run.child.alive )
				continue
			running.remove( spec.name )
			// stopped from outside in the same moment: not a crash
			if( stopRequested() )
				return null
			died( spec, run.child.waitFor( 0 ) ?: -1, host.now() - run.since )?.let { return it }
		}
		return null
	}

	private fun died( spec: ServerSpec, exitCode: Int, uptimeMs: Long ): ServerStatus.Failed? {
		runCatching { host.died( spec, exitCode, uptimeMs ) }
		val again = policy.died( spec.name, host.now() ) ?: return fail( spec, ServerStatus.Reason.KEEPS_STOPPING )
		startAt[spec.name] = host.now() + again.delayMs
		restarting = ServerStatus.Restarting( spec.name, again.attempt ).also { host.status( it ) }
		return null
	}

	private fun fail( spec: ServerSpec, reason: ServerStatus.Reason ): ServerStatus.Failed? {
		if( !spec.optional )
			return ServerStatus.Failed( spec.name, reason, spec.port )
		without += spec.name
		return null
	}

	/** Starts the next server that is due, if the ones it needs are up. */
	private fun startNext(): ServerStatus.Failed? {
		for( ( i, spec ) in specs.withIndex() ) {
			if( spec.name in without )
				continue
			val run = running[spec.name]
			if( run == null ) {
				val again = startAt[spec.name]
				if( again != null && host.now() < again )
					return null
				if( restarting == null )
					host.status( ServerStatus.Starting( spec.name, i + 1, specs.size ) )
				if( !portFree( spec.port ) )
					return if( stopRequested() ) null else fail( spec, ServerStatus.Reason.PORT_TAKEN )
				return launch( spec, restarted = again != null )
			}
			if( spec.needed && !run.ready && !host.portOpen( spec.port ) )
				return null
		}
		return null
	}

	private fun launch( spec: ServerSpec, restarted: Boolean ): ServerStatus.Failed? {
		val needed = specs.firstOrNull { it.client == spec.name && it.linked != null }?.let { running[it.name] }
		val joinFrom = needed?.child?.logSize() ?: 0
		val child = try {
			host.launch( spec )
		} catch( e: IOException ) {
			return died( spec, -1, 0 )
		}
		val run = Run( child, host.now() )
		if( restarted && spec.linked != null && running[spec.client]?.child?.alive == true )
			run.linkBy = host.now() + timing.linkMs
		if( needed != null ) {
			run.joinBy = host.now() + timing.joinMs
			run.joinFrom = joinFrom
		}
		running[spec.name] = run
		// a client starting anew connects at its start, in its own time
		specs.filter { it.client == spec.name }.forEach { running[it.name]?.linkBy = null }
		thread( name = "watch-${spec.name}", isDaemon = true ) {
			child.awaitExit()
			lock.withLock { changed.signalAll() }
		}
		return null
	}

	/** Something else on the port would take the game's connections, or keep the server from starting. */
	private fun portFree( port: Int ): Boolean {
		val deadline = host.now() + timing.portFreeMs
		while( host.portOpen( port ) ) {
			if( stopRequested() || host.now() >= deadline )
				return false
			pause( timing.pollMs )
		}
		return true
	}

	/** Notes what has come up, then waits: a moment while something is still coming, else until something happens. */
	private fun settle() {
		for( spec in specs ) {
			val run = running[spec.name] ?: continue
			if( !run.ready )
				run.ready = host.portOpen( spec.port )
			run.joinBy?.let { joinBy ->
				val needed = specs.first { it.client == spec.name }
				// one that was restarted since has a new log, and a wait of its own
				if( running[needed.name]?.let { it.since <= run.since && !it.child.logged( needed.linked!!, run.joinFrom ) } != true || host.now() >= joinBy )
					run.joinBy = null
			}
			val linkBy = run.linkBy ?: continue
			if( run.child.logged( spec.linked!!, 0 ) ) {
				run.linkBy = null
			} else if( host.now() >= linkBy ) {
				// it never came back: a fresh one connects at its start. Not a death of its own, so not counted
				run.linkBy = null
				running.remove( spec.client )?.let { client -> end( client.child, specs.first { it.name == spec.client }.stopMs ) }
				startAt[spec.client!!] = host.now()
			}
		}
		val up = running.size == specs.size - without.size && running.values.all { it.ready && it.linkBy == null && it.joinBy == null }
		if( up && running.values.all { it.child.alive } ) {
			restarting = null
			host.status( ServerStatus.Running )
			lock.withLock {
				while( !stopping && running.values.all { it.child.alive } )
					changed.await()
			}
		} else {
			pause( timing.pollMs )
		}
	}

	private fun shutdown() {
		for( name in stopOrder ) {
			val run = running[name] ?: continue
			// the server its last save goes to: still running, and reading
			val reader = specs.firstOrNull { it.client == name && it.unlinked != null }
			val readerRun = reader?.let { running[it.name] }?.takeIf { it.child.alive }
			val from = readerRun?.child?.logSize() ?: 0
			end( run.child, specs.first { it.name == name }.stopMs )
			if( readerRun != null ) {
				val deadline = host.now() + timing.drainMs
				while( readerRun.child.alive && !readerRun.child.logged( reader.unlinked!!, from ) && host.now() < deadline )
					Thread.sleep( timing.pollMs )
			}
		}
	}

	private fun end( child: Child, timeoutMs: Long ) {
		child.terminate()
		if( child.waitFor( timeoutMs ) == null ) {
			child.kill()
			child.waitFor( 5_000 )
		}
	}
}
