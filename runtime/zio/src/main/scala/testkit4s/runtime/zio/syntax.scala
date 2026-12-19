package testkit4s.runtime.zio

import zio.{Scope, Tag, ZIO, ZLayer}

import testkit4s.{Lifetime, Service, ServiceUnavailable, Services}

extension [A](service: Service[A])

  def scoped(lifetime: Lifetime = Lifetime.Run): ZIO[Scope, ServiceUnavailable, A] =
    ZIO
      .acquireRelease(ZIO.attemptBlocking(Services.acquire(service, lifetime)).refineToOrDie[ServiceUnavailable])(lease => ZIO.attemptBlocking(lease.close()).orDie)
      .map(_.value)

  def layer(lifetime: Lifetime = Lifetime.Run)(using Tag[A]): ZLayer[Any, ServiceUnavailable, A] = ZLayer.scoped(scoped(lifetime))
