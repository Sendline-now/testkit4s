package testkit4s.runtime.cats

import cats.effect.kernel.{Resource, Sync}

import testkit4s.{Lease, Lifetime, Service, Services}

extension [A](service: Service[A])

  def lease[F[*]](lifetime: Lifetime = Lifetime.Run)(using F: Sync[F]): Resource[F, Lease[A]] =
    Resource.make(F.blocking(Services.acquire(service, lifetime)))(lease => F.blocking(lease.close()))

  def resource[F[*]: Sync](lifetime: Lifetime = Lifetime.Run): Resource[F, A] = lease[F](lifetime).map(_.value)
