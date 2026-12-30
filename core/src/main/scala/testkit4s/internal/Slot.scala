package testkit4s.internal

import testkit4s.{Lease, Lifetime, Service, Services}

private[testkit4s] final class Slot[A](service: Service[A], lifetime: Lifetime, onFirstRead: Boolean, unread: String):

  @volatile private var lease: Option[Lease[A]] = None
  private var open                              = false
  private var ended                             = false

  def begin(): Unit =
    synchronized {
      open = true
      ended = false
    }
    if !onFirstRead
    then take(): Unit

  def read(): A =
    lease match
      case Some(held)          => held.value
      case None if onFirstRead => take()
      case None                => throw unreadable

  def end(): Unit =
    val held = synchronized {
      open = false
      ended = true
      val current = lease
      lease = None
      current
    }
    held.foreach(_.close())

  private def take(): A =
    if !synchronized(open)
    then throw unreadable
    val mine = Services.acquire(service, lifetime)
    val kept = synchronized {
      if open && lease.isEmpty
      then lease = Some(mine)
      lease.filter(_ => open)
    }
    if !kept.exists(_ eq mine)
    then mine.close()
    kept.fold(throw unreadable)(_.value)

  private def unreadable: IllegalStateException =
    synchronized {
      if ended
      then IllegalStateException(s"${service.name} is read after the suite ended and let go of it")
      else IllegalStateException(s"${service.name} is read before the suite started it; $unread")
    }
