package testkit4s.framework.munit

import munit.Fixture

import testkit4s.{Lease, Lifetime, Service, Services}

final class ServiceFixture[A](val service: Service[A], val lifetime: Lifetime = Lifetime.Run) extends Fixture[A](service.name):

  @volatile private var lease: Option[Lease[A]] = None

  def apply(): A = lease.fold(throw IllegalStateException(s"${service.name} is read before the suite started it; list the fixture in munitFixtures"))(_.value)

  override def beforeAll(): Unit = lease = Some(Services.acquire(service, lifetime))

  override def afterAll(): Unit =
    val held = lease
    lease = None
    held.foreach(_.close())
