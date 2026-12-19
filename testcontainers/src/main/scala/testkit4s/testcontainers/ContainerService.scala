package testkit4s.testcontainers

import testkit4s.{Running, Service, ServiceKey}
import testkit4s.testcontainers.internal.Containers

object ContainerService:

  def apply[A](serviceName: String, spec: ContainerSpec)(prepare: StartedContainer => A): Service[A] =
    new Service[A]:
      val name: String             = serviceName
      override val key: ServiceKey = ServiceKey(s"$serviceName $spec")
      def start(): Running[A]      = Containers.start(serviceName, spec)(prepare)
