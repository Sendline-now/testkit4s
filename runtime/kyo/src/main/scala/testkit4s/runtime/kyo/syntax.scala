package testkit4s.runtime.kyo

import kyo.{<, Abort, Frame, Scope, Sync}

import testkit4s.{Lifetime, Service, ServiceUnavailable, Services}

extension [A](service: Service[A])

  def scoped(lifetime: Lifetime = Lifetime.Run)(using Frame): A < (Scope & Sync & Abort[ServiceUnavailable]) =
    Scope
      .acquireRelease(Abort.catching[ServiceUnavailable](Sync.defer(Services.acquire(service, lifetime))))(lease => Sync.defer(lease.close()))
      .map(_.value)
