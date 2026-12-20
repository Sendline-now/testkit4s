package testkit4s.internal

import scala.collection.mutable
import scala.util.control.NonFatal

import testkit4s.{Lease, Lifetime, Running, Service, ServiceKey, ServiceUnavailable}

private[testkit4s] final class Registry(exit: Registry.Exit = Registry.Exit.jvm):

  private val entries = mutable.LinkedHashMap.empty[ServiceKey, Registry.Entry]
  private var hooked  = false

  def acquire[A](service: Service[A], lifetime: Lifetime): Lease[A] = service.acquireIn(this, lifetime)

  def running: Set[ServiceKey] = synchronized(entries.collect { case (key, entry) if entry.isRunning => key }.toSet)

  def holders(key: ServiceKey): Int = synchronized(entries.get(key).fold(0)(_.holders))

  def stopAll(): Unit =
    val stopping = synchronized {
      val all = entries.values.toList.reverse
      entries.clear()
      all
    }
    val failures = stopping.flatMap(entry => attempt(entry.stop()))
    failures.headOption.foreach { first =>
      failures.drop(1).foreach(first.addSuppressed)
      throw first
    }

  private[testkit4s] def hold[A](service: Service[A], lifetime: Lifetime): Lease[A] =
    val entry = synchronized {
      val found = entries.getOrElseUpdate(service.key, Registry.Entry())
      found.holders += 1
      found
    }
    val value =
      try entry.startOnce(service)
      catch
        case NonFatal(failure) =>
          synchronized(entry.holders -= 1)
          throw failure
    if lifetime == Lifetime.Run
    then pin(entry)
    Lease(value.asInstanceOf[A], () => release(service.key, entry))
  end hold

  private def pin(entry: Registry.Entry): Unit =
    val hook = synchronized {
      entry.pinned = true
      val first = !hooked
      hooked = true
      first
    }
    if hook
    then exit.register(() => stopAll())

  private def release(key: ServiceKey, entry: Registry.Entry): Unit =
    val stopping = synchronized {
      entry.holders -= 1
      if entry.holders == 0 && !entry.pinned && entries.get(key).contains(entry)
      then
        entries.remove(key): Unit
        true
      else false
    }
    if stopping
    then entry.stop()

  private def attempt(action: => Unit): Option[Throwable] =
    try
      action
      None
    catch case NonFatal(failure) => Some(failure)

private[testkit4s] object Registry:

  trait Exit:
    def register(action: () => Unit): Unit

  object Exit:

    val jvm: Exit = action => Runtime.getRuntime.addShutdownHook(Thread(() => action()))

  final class Entry:

    var holders: Int    = 0
    var pinned: Boolean = false

    @volatile private var started: Option[Running[Any]] = None
    private var failed: Option[ServiceUnavailable]      = None

    def isRunning: Boolean = started.nonEmpty

    def startOnce(service: Service[Any]): Any =
      synchronized {
        (started, failed) match
          case (Some(running), _)  => running.value
          case (None, Some(first)) => throw ServiceUnavailable(first.service, s"it failed to start earlier in this run: ${first.reason}", Option(first.getCause))
          case (None, None)        =>
            try
              val running = service.start()
              started = Some(running)
              running.value
            catch
              case NonFatal(failure) =>
                val unavailable = ServiceUnavailable.of(service.name, failure)
                failed = Some(unavailable)
                throw unavailable
      }

    def stop(): Unit =
      val stopping = synchronized {
        val current = started
        started = None
        current
      }
      stopping.foreach(_.stop())
