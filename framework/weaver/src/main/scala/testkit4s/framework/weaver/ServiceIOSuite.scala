package testkit4s.framework.weaver

import weaver.IOSuite
import cats.effect.{IO, Resource}

import testkit4s.{Lifetime, Service}
import testkit4s.runtime.cats.resource

abstract class ServiceIOSuite[A](service: Service[A], lifetime: Lifetime = Lifetime.Run) extends IOSuite:

  type Res = A

  def sharedResource: Resource[IO, A] = service.resource[IO](lifetime)
