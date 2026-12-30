package testkit4s.runtime.ox

import ox.{useInScope, Ox}

import testkit4s.{Lease, Lifetime, Service, Services}

extension [A](service: Service[A])

  def lease(lifetime: Lifetime = Lifetime.Run)(using Ox): Lease[A] = useInScope(Services.acquire(service, lifetime))(_.close())

  def scoped(lifetime: Lifetime = Lifetime.Run)(using Ox): A = lease(lifetime).value
