package testkit4s.testcontainers

import scala.concurrent.duration.*

import testkit4s.{Running, Service, ServiceKey, ServiceUnavailable}

final case class Mongo(uri: String)

final case class MongoContainer(
    image: String = MongoContainer.image,
    replicaSet: Option[String] = None,
    startupTimeout: FiniteDuration = 2.minutes,
    arguments: List[String] = Nil,
) extends Service[Mongo]:

  def name: String = replicaSet.fold("mongo")(set => s"mongo replica set $set")

  override def key: ServiceKey = ServiceKey(toString)

  def withImage(other: String): MongoContainer = copy(image = other)

  def asReplicaSet(set: String = MongoContainer.replicaSetName): MongoContainer = copy(replicaSet = Some(set))

  def withArguments(more: String*): MongoContainer = copy(arguments = arguments ++ more)

  def spec: ContainerSpec =
    ContainerSpec(
      image = image,
      ports = List(MongoContainer.port),
      command = replicaSet.fold(Nil)(set => List("--replSet", set, "--bind_ip_all")) ++ arguments,
      readiness = Readiness.LogLine("(?i)waiting for connections"),
      startupTimeout = startupTimeout,
    )

  def start(): Running[Mongo] = ContainerService(name, spec)(prepare).start()

  private def prepare(container: StartedContainer): Mongo =
    replicaSet.foreach(initiate(container, _))
    Mongo(s"mongodb://${container.host}:${container.port(MongoContainer.port)}/?directConnection=true")

  private def initiate(container: StartedContainer, set: String): Unit =
    val members  = s"""{_id: "$set", members: [{_id: 0, host: "localhost:${MongoContainer.port}"}]}"""
    val initiate = container.exec("mongosh", "--quiet", "--eval", s"rs.initiate($members).ok")
    if !initiate.succeeded
    then throw ServiceUnavailable(name, s"rs.initiate failed: ${initiate.stderr.trim}")
    val deadline = startupTimeout.fromNow
    while !container.exec("mongosh", "--quiet", "--eval", "db.hello().isWritablePrimary").stdout.trim.endsWith("true") do
      if deadline.isOverdue()
      then throw ServiceUnavailable(name, s"no primary was elected within $startupTimeout")
      Thread.sleep(200)
  end initiate

object MongoContainer:

  val image: String          = "mongo:8.2"
  val port: Int              = 27017
  val replicaSetName: String = "rs0"

  val default: MongoContainer = MongoContainer()

  val singleNodeReplicaSet: MongoContainer = MongoContainer().asReplicaSet()
