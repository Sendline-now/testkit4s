package testkit4s.testcontainers

import java.net.URI

import scala.concurrent.duration.*

import testkit4s.{Running, Service, ServiceKey}

final case class Surreal(host: String, port: Int, user: String, password: String):
  def httpUrl: String = s"http://$host:$port"
  def wsUrl: String   = s"ws://$host:$port/rpc"

object Surreal:

  def fromUri(uri: String): Surreal =
    val parsed   = URI.create(uri)
    val login    = Option(parsed.getUserInfo).getOrElse(s"${SurrealContainer.user}:${SurrealContainer.password}")
    val colon    = login.indexOf(':')
    val user     = if colon == -1 then login else login.take(colon)
    val password = if colon == -1 then SurrealContainer.password else login.drop(colon + 1)
    require(parsed.getHost != null, s"$uri names no host")
    parsed.getScheme match
      case "ws" | "http" => Surreal(parsed.getHost, if parsed.getPort == -1 then SurrealContainer.port else parsed.getPort, user, password)
      case _             => throw IllegalArgumentException(s"$uri is neither a ws:// nor an http:// address")

final case class SurrealContainer(image: String = SurrealContainer.image, startupTimeout: FiniteDuration = 1.minute) extends Service[Surreal]:

  def name: String = "surrealdb"

  override def key: ServiceKey = ServiceKey(toString)

  def withImage(other: String): SurrealContainer = copy(image = other)

  def spec: ContainerSpec =
    ContainerSpec(
      image = image,
      ports = List(SurrealContainer.port),
      command = List("start", "--user", SurrealContainer.user, "--pass", SurrealContainer.password, "--bind", s"0.0.0.0:${SurrealContainer.port}", "memory"),
      readiness = Readiness.Http(SurrealContainer.port, "/health"),
      startupTimeout = startupTimeout,
    )

  def start(): Running[Surreal] =
    ContainerService(name, spec) { container =>
      Surreal(container.host, container.port(SurrealContainer.port), SurrealContainer.user, SurrealContainer.password)
    }.start()

object SurrealContainer:

  val image: String    = "surrealdb/surrealdb:v4.1.6"
  val port: Int        = 8000
  val user: String     = "root"
  val password: String = "root"

  val default: SurrealContainer = SurrealContainer()
