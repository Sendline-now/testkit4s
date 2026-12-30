package testkit4s.testcontainers

import org.testcontainers.containers.GenericContainer

import testkit4s.{Running, Service, ServiceKey}
import testkit4s.testcontainers.internal.Containers

object ContainerService:

  def apply[A](serviceName: String, spec: ContainerSpec, configure: GenericContainer[?] => Any = _ => ())(prepare: StartedContainer => A): Service[A] =
    new Service[A]:
      val name: String             = serviceName
      override val key: ServiceKey = ServiceKey(s"$serviceName $spec")
      def start(): Running[A]      = Containers.start(serviceName, spec, configure)(prepare)
