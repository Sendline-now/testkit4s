package testkit4s.internal

import java.io.InterruptedIOException
import java.nio.channels.ClosedByInterruptException
import java.util.concurrent.{CountDownLatch, TimeUnit}

import scala.collection.mutable
import scala.concurrent.duration.*
import scala.util.control.NonFatal

import testkit4s.{Lease, Lifetime, Running, Service, ServiceKey, ServiceUnavailable}

private[testkit4s] final class Registry(exit: Registry.Exit = Registry.Exit.Jvm(), patience: FiniteDuration = 10.seconds):

  private val entries = mutable.LinkedHashMap.empty[ServiceKey, Registry.Entry]
  private var watched = false
  private var exiting = false

  def acquire[A](service: Service[A], lifetime: Lifetime): Lease[A] = service.acquireIn(this, lifetime)

  def running: Set[ServiceKey] = synchronized(entries.collect { case (key, entry) if entry.isRunning => key }.toSet)

  def holders(key: ServiceKey): Int = synchronized(entries.get(key).fold(0)(_.holders))

  def stopAll(): Unit = stop(synchronized(drain()))

  def shutdown(): Unit =
    synchronized {
      exiting = true
    }
    stopAll()

  private[testkit4s] def hold[A](service: Service[A], lifetime: Lifetime): Lease[A] =
    val entry = enter(service)
    val value =
      try entry.startOnce(service)
      catch
        case failure: Throwable =>
          synchronized(entry.holders -= 1)
          throw failure
    if lifetime == Lifetime.Run
    then synchronized(entry.pinned = true)
    Lease(value.asInstanceOf[A], () => release(service.key, entry))
  end hold

  private def enter(service: Service[?]): Registry.Entry =
    synchronized {
      if exiting
      then throw ServiceUnavailable(service.name, Registry.Exiting)
      if !watched
      then
        try exit.watch(this)
        catch
          case failure: IllegalStateException =>
            exiting = true
            throw ServiceUnavailable(service.name, Registry.Exiting, Some(failure))
        watched = true
      val entry = entries.getOrElseUpdate(service.key, Registry.Entry(patience))
      entry.holders += 1
      entry
    }

  private def release(key: ServiceKey, entry: Registry.Entry): Unit =
    val stopping = synchronized {
      entry.holders -= 1
      val last = entry.holders == 0 && !entry.pinned && entries.get(key).contains(entry)
      if last
      then entries.remove(key): Unit
      last
    }
    if stopping
    then entry.stop()

  private def drain(): List[Registry.Entry] =
    val all = entries.values.toList.reverse
    entries.clear()
    all

  private def stop(stopping: List[Registry.Entry]): Unit =
    val failures = stopping.flatMap { entry =>
      try
        entry.stop()
        None
      catch case NonFatal(failure) => Some(failure)
    }
    failures.headOption.foreach { first =>
      failures.drop(1).foreach(first.addSuppressed)
      throw first
    }

private[testkit4s] object Registry:

  val Exiting = "the JVM is exiting, and nothing would stop a service that starts now"
  val Stopped = "it was stopped while it was starting"

  trait Exit:
    def watch(registry: Registry): Unit

  object Exit:

    final class Jvm extends Exit:
      def watch(registry: Registry): Unit = Runtime.getRuntime.addShutdownHook(Thread(() => registry.shutdown(), "testkit4s-exit"))

  private enum State:
    case Idle
    case Starting(done: CountDownLatch, starter: Thread)
    case Started(running: Running[Any])
    case Failed(first: ServiceUnavailable)
    case Stopped

  private enum Step:
    case Use(running: Running[Any])
    case Wait(done: CountDownLatch)
    case Start(done: CountDownLatch, dead: Option[Running[Any]])

  final class Entry(patience: FiniteDuration):

    var holders: Int    = 0
    var pinned: Boolean = false

    private var state: State = State.Idle
    private var removed      = false

    def isRunning: Boolean = synchronized(state.isInstanceOf[State.Started])

    def startOnce(service: Service[Any]): Any =
      var dead  = Option.empty[Running[Any]]
      var value = Option.empty[Any]
      while value.isEmpty do
        step(service, dead) match
          case Step.Use(running)      =>
            if alive(running)
            then value = Some(running.value)
            else dead = Some(running)
          case Step.Wait(done)        => done.await()
          case Step.Start(done, gone) =>
            gone.foreach(quietly)
            value = Some(start(service, done))
      value.get

    def stop(): Unit =
      val (running, starting) = synchronized {
        removed = true
        state match
          case State.Started(current)        =>
            state = State.Stopped
            (Some(current), None)
          case State.Starting(done, starter) =>
            starter.interrupt()
            (None, Some(done))
          case _                             =>
            state = State.Stopped
            (None, None)
      }
      starting.foreach(_.await(patience.toMillis, TimeUnit.MILLISECONDS))
      running.foreach(_.stop())

    private def step(service: Service[Any], dead: Option[Running[Any]]): Step =
      synchronized {
        state match
          case State.Started(running) if dead.exists(_ eq running) => claim(dead)
          case State.Started(running)                              => Step.Use(running)
          case State.Starting(done, _)                             => Step.Wait(done)
          case State.Idle                                          => claim(None)
          case State.Stopped                                       => throw ServiceUnavailable(service.name, Stopped)
          case State.Failed(first)                                 =>
            throw ServiceUnavailable(first.service, s"it failed to start earlier in this run: ${first.reason}", Option(first.getCause))
      }

    private def claim(dead: Option[Running[Any]]): Step =
      val done = CountDownLatch(1)
      state = State.Starting(done, Thread.currentThread)
      Step.Start(done, dead)

    private def start(service: Service[Any], done: CountDownLatch): Any =
      val outcome   =
        try Right(service.start())
        catch
          case failure: Throwable if interrupted(failure) => Left(InterruptedException(s"${service.name} was interrupted while it was starting").initCause(failure))
          case NonFatal(failure)                          => Left(ServiceUnavailable.of(service.name, failure))
          case failure: Throwable                         => Left(failure)
      val abandoned = synchronized {
        state = outcome match
          case _ if removed                          => State.Stopped
          case Right(running)                        => State.Started(running)
          case Left(unavailable: ServiceUnavailable) => State.Failed(unavailable)
          case Left(_)                               => State.Idle
        removed
      }
      done.countDown()
      if abandoned
      then
        Thread.interrupted(): Unit
        outcome.foreach(quietly)
        throw ServiceUnavailable(service.name, Stopped, outcome.left.toOption)
      outcome match
        case Right(running)                      => running.value
        case Left(failure: InterruptedException) =>
          Thread.interrupted(): Unit
          throw failure
        case Left(failure)                       => throw failure
    end start

    private def interrupted(failure: Throwable): Boolean =
      Thread.currentThread.isInterrupted || Iterator.iterate(failure)(_.getCause).takeWhile(_ != null).take(32).exists {
        case _: InterruptedException | _: InterruptedIOException | _: ClosedByInterruptException => true
        case _                                                                                   => false
      }

    private def alive(running: Running[Any]): Boolean =
      try running.alive
      catch case NonFatal(_) => false

    private def quietly(running: Running[Any]): Unit =
      try running.stop()
      catch case NonFatal(_) => ()

  end Entry
