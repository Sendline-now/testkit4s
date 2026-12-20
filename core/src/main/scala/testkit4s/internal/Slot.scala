package testkit4s.internal

import testkit4s.{Lease, Lifetime, Service, Services}

private[testkit4s] final class Slot[A](service: Service[A], lifetime: Lifetime, onFirstRead: Boolean, unread: String):

  @volatile private var lease: Option[Lease[A]] = None
  private var open                              = false

  def begin(): Unit =
    synchronized {
      open = true
      if !onFirstRead
      then lease = Some(Services.acquire(service, lifetime))
    }

  def read(): A =
    lease match
      case Some(held) => held.value
      case None       =>
        synchronized {
          lease match
            case Some(held) => held.value
            case None       =>
              if onFirstRead && open
              then
                val held = Services.acquire(service, lifetime)
                lease = Some(held)
                held.value
              else throw IllegalStateException(s"${service.name} is read before the suite started it; $unread")
        }

  def end(): Unit =
    val held = synchronized {
      open = false
      val current = lease
      lease = None
      current
    }
    held.foreach(_.close())
