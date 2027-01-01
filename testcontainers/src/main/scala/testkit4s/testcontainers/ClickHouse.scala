package testkit4s.testcontainers

import java.net.URI

import scala.concurrent.duration.*

import testkit4s.{Running, Service, ServiceKey}

final case class ClickHouse(host: String, nativePort: Int, httpPort: Int, user: String, password: String):
  def httpUrl: String = s"http://$host:$httpPort"

object ClickHouse:

  def fromUri(uri: String): ClickHouse =
    val parsed   = URI.create(uri)
    val host     = parsed.getHost
    val port     = Option.when(parsed.getPort != -1)(parsed.getPort)
    val login    = Option(parsed.getUserInfo).getOrElse(ClickHouseContainer.user)
    val colon    = login.indexOf(':')
    val user     = if colon == -1 then login else login.take(colon)
    val password = if colon == -1 then ClickHouseContainer.password else login.drop(colon + 1)
    require(host != null, s"$uri names no host")
    parsed.getScheme match
      case "clickhouse" | "tcp" => ClickHouse(host, port.getOrElse(ClickHouseContainer.nativePort), ClickHouseContainer.httpPort, user, password)
      case "http"               => ClickHouse(host, ClickHouseContainer.nativePort, port.getOrElse(ClickHouseContainer.httpPort), user, password)
      case _                    => throw IllegalArgumentException(s"$uri is neither a clickhouse:// nor an http:// address")

final case class ClickHouseContainer(
    image: String = ClickHouseContainer.image,
    startupTimeout: FiniteDuration = 2.minutes,
    user: String = ClickHouseContainer.user,
    password: String = ClickHouseContainer.password,
) extends Service[ClickHouse]:

  def name: String = "clickhouse"

  override def key: ServiceKey = ServiceKey(toString)

  def withImage(other: String): ClickHouseContainer = copy(image = other)

  def withCredentials(name: String, secret: String): ClickHouseContainer = copy(user = name, password = secret)

  def spec: ContainerSpec =
    ContainerSpec(
      image = image,
      ports = List(ClickHouseContainer.nativePort, ClickHouseContainer.httpPort),
      env = if openToAll then Map("CLICKHOUSE_SKIP_USER_SETUP" -> "1") else Map("CLICKHOUSE_USER" -> user, "CLICKHOUSE_PASSWORD" -> password),
      readiness = Readiness.Http(ClickHouseContainer.httpPort, "/ping"),
      startupTimeout = startupTimeout,
    )

  def start(): Running[ClickHouse] =
    ContainerService(name, spec) { container =>
      ClickHouse(
        container.host,
        container.port(ClickHouseContainer.nativePort),
        container.port(ClickHouseContainer.httpPort),
        user,
        password,
      )
    }.start()

  private def openToAll: Boolean = user == ClickHouseContainer.user && password == ClickHouseContainer.password

object ClickHouseContainer:

  val image: String    = "clickhouse/clickhouse-server:26.8.83.3"
  val nativePort: Int  = 9000
  val httpPort: Int    = 8123
  val user: String     = "default"
  val password: String = ""

  val default: ClickHouseContainer = ClickHouseContainer()
