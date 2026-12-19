package testkit4s.framework.scalatest

import testkit4s.{Lease, Lifetime, Service, Services}

final class Held[A] private[scalatest] (val service: Service[A], val lifetime: Lifetime):

  @volatile private var lease: Option[Lease[A]] = None

  def value: A =
    lease.fold(throw IllegalStateException(s"${service.name} is read before the suite started it; read it inside a test, not while the suite is built"))(_.value)

  def apply(): A = value

  private[scalatest] def acquire(): Unit = lease = Some(Services.acquire(service, lifetime))

  private[scalatest] def release(): Unit =
    val held = lease
    lease = None
    held.foreach(_.close())
