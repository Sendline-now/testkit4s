package testkit4s.framework.ziotest

import zio.test.ZIOSpec
import zio.{Tag, ZLayer}

import testkit4s.runtime.zio.layer
import testkit4s.{Lifetime, Service}

abstract class ServiceSpec[A: Tag](service: Service[A], lifetime: Lifetime = Lifetime.Run) extends ZIOSpec[A]:

  override def bootstrap: ZLayer[Any, Any, A] = service.layer(lifetime)
