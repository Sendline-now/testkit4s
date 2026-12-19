package testkit4s

import testkit4s.internal.Registry

object Services:

  private val registry = Registry()

  def acquire[A](service: Service[A], lifetime: Lifetime = Lifetime.Run): Lease[A] = registry.acquire(service, lifetime)

  def running: Set[ServiceKey] = registry.running

  def stopAll(): Unit = registry.stopAll()
