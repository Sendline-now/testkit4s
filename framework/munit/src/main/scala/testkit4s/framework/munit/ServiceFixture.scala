package testkit4s.framework.munit

import munit.Fixture

import testkit4s.internal.Slot
import testkit4s.{Lifetime, Service}

final class ServiceFixture[A](val service: Service[A], val lifetime: Lifetime = Lifetime.Run) extends Fixture[A](service.name):

  @volatile private var slot: Slot[A] = ServiceFixture.slot(service, lifetime, onFirstRead = false)

  def apply(): A = slot.read()

  override def beforeAll(): Unit = slot.begin()

  override def afterAll(): Unit = slot.end()

object ServiceFixture:

  def lazily[A](service: Service[A], lifetime: Lifetime = Lifetime.Run): ServiceFixture[A] =
    val fixture = ServiceFixture(service, lifetime)
    fixture.slot = slot(service, lifetime, onFirstRead = true)
    fixture

  private def slot[A](service: Service[A], lifetime: Lifetime, onFirstRead: Boolean): Slot[A] =
    Slot(service, lifetime, onFirstRead, "list the fixture in munitFixtures")
