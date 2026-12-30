package testkit4s.testcontainers

import java.net.URI

import scala.concurrent.duration.*

import testkit4s.{Running, Service, ServiceKey}

final case class Valkey(host: String, port: Int, uri: String)

object Valkey:

  def apply(host: String, port: Int): Valkey = Valkey(host, port, s"redis://$host:$port")

  def fromUri(uri: String): Valkey =
    val parsed = URI.create(uri)
    require(parsed.getHost != null, s"$uri names no host")
    Valkey(parsed.getHost, if parsed.getPort == -1 then ValkeyContainer.port else parsed.getPort, uri)

final case class ValkeyContainer(image: String = ValkeyContainer.image, startupTimeout: FiniteDuration = 1.minute) extends Service[Valkey]:

  def name: String = "valkey"

  override def key: ServiceKey = ServiceKey(toString)

  def withImage(other: String): ValkeyContainer = copy(image = other)

  def spec: ContainerSpec =
    ContainerSpec(
      image = image,
      ports = List(ValkeyContainer.port),
      readiness = Readiness.LogLine("(?s).*Ready to accept connections.*"),
      startupTimeout = startupTimeout,
    )

  def start(): Running[Valkey] =
    ContainerService(name, spec)(container => Valkey(container.host, container.port(ValkeyContainer.port))).start()

object ValkeyContainer:

  val image: String = "valkey/valkey:8.1.13-alpine"
  val port: Int     = 6379

  val default: ValkeyContainer = ValkeyContainer()
