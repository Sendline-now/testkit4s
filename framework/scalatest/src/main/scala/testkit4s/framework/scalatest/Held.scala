package testkit4s.framework.scalatest

import testkit4s.internal.Slot
import testkit4s.{Lifetime, Service}

final class Held[A] private[scalatest] (val service: Service[A], val lifetime: Lifetime):

  @volatile private var slot: Slot[A] = Held.slot(service, lifetime, onFirstRead = false)

  def value: A = slot.read()

  def apply(): A = value

  private[scalatest] def onFirstRead(): Held[A] =
    slot = Held.slot(service, lifetime, onFirstRead = true)
    this

  private[scalatest] def acquire(): Unit = slot.begin()

  private[scalatest] def release(): Unit = slot.end()

private[scalatest] object Held:

  private def slot[A](service: Service[A], lifetime: Lifetime, onFirstRead: Boolean): Slot[A] =
    Slot(service, lifetime, onFirstRead, "read it inside a test, not while the suite is built")
