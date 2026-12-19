package testkit4s.testcontainers

import scala.concurrent.duration.*

import testkit4s.{Running, Service, ServiceKey}

final case class ClickHouse(host: String, nativePort: Int, httpPort: Int, user: String, password: String):
  def httpUrl: String = s"http://$host:$httpPort"

final case class ClickHouseContainer(image: String = ClickHouseContainer.image, startupTimeout: FiniteDuration = 2.minutes) extends Service[ClickHouse]:

  def name: String = "clickhouse"

  override def key: ServiceKey = ServiceKey(toString)

  def withImage(other: String): ClickHouseContainer = copy(image = other)

  def spec: ContainerSpec =
    ContainerSpec(
      image = image,
      ports = List(ClickHouseContainer.nativePort, ClickHouseContainer.httpPort),
      env = Map("CLICKHOUSE_SKIP_USER_SETUP" -> "1"),
      readiness = Readiness.Http(ClickHouseContainer.httpPort, "/ping"),
      startupTimeout = startupTimeout,
    )

  def start(): Running[ClickHouse] =
    ContainerService(name, spec) { container =>
      ClickHouse(
        container.host,
        container.port(ClickHouseContainer.nativePort),
        container.port(ClickHouseContainer.httpPort),
        ClickHouseContainer.user,
        ClickHouseContainer.password,
      )
    }.start()

object ClickHouseContainer:

  val image: String    = "clickhouse/clickhouse-server:26.8.67.13"
  val nativePort: Int  = 9000
  val httpPort: Int    = 8123
  val user: String     = "default"
  val password: String = ""

  val default: ClickHouseContainer = ClickHouseContainer()
