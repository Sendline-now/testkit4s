package testkit4s.testcontainers

import scala.concurrent.duration.*

import testkit4s.{Running, Service, ServiceKey}

final case class OpenSearch(url: String)

final case class OpenSearchContainer(image: String = OpenSearchContainer.image, startupTimeout: FiniteDuration = 3.minutes) extends Service[OpenSearch]:

  def name: String = "opensearch"

  override def key: ServiceKey = ServiceKey(toString)

  def withImage(other: String): OpenSearchContainer = copy(image = other)

  def spec: ContainerSpec =
    ContainerSpec(
      image = image,
      ports = List(OpenSearchContainer.port),
      env = Map(
        "discovery.type"              -> "single-node",
        "DISABLE_SECURITY_PLUGIN"     -> "true",
        "DISABLE_INSTALL_DEMO_CONFIG" -> "true",
        "OPENSEARCH_JAVA_OPTS"        -> "-Xms768m -Xmx768m",
      ),
      readiness = Readiness.Http(OpenSearchContainer.port, "/_cluster/health?wait_for_status=yellow&timeout=60s"),
      startupTimeout = startupTimeout,
    )

  def start(): Running[OpenSearch] =
    ContainerService(name, spec)(container => OpenSearch(s"http://${container.host}:${container.port(OpenSearchContainer.port)}")).start()

object OpenSearchContainer:

  val image: String = "opensearchproject/opensearch:3.10.1"
  val port: Int     = 9200

  val default: OpenSearchContainer = OpenSearchContainer()
