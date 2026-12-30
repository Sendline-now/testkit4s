package testkit4s.it

import scala.util.Try
import scala.concurrent.duration.*
import scala.collection.mutable.ListBuffer

import org.scalatest.DoNotDiscover
import com.mongodb.ConnectionString
import org.scalatest.wordspec.AnyWordSpec
import org.scalatest.funsuite.AnyFunSuite
import org.scalatest.matchers.should.Matchers
import org.testcontainers.DockerClientFactory
import org.testcontainers.utility.DockerImageName
import org.testcontainers.containers.wait.strategy.{Wait, WaitStrategy}
import sbt.testing.{Event, Status}
import com.dimafeng.testcontainers.lifecycle.and
import com.dimafeng.testcontainers.{ContainerDef, GenericContainer, MongoDBContainer}
import com.dimafeng.testcontainers.scalatest.{TestContainerForAll, TestContainerForEach, TestContainersForAll}

import testkit4s.framework.scalatest.ServiceSuite
import testkit4s.{Lifetime, Running, Service, Services, ServiceUnavailable}
import testkit4s.testcontainers.{ContainerService, ContainerSpec, Mongo, MongoContainer, Readiness, StartedContainer, ValkeyContainer}

import scala.jdk.CollectionConverters.given

final class ComingFromTestcontainersScalaBehaviorSpec extends AnyWordSpec, Matchers:

  import ComingFromTestcontainersScalaBehaviorSpec.*

  "testcontainers-scala" should {

    "start a container for every suite and stop it after the suite" in {
      val ids = seenBy(classOf[FirstForAll], classOf[SecondForAll])

      ids.distinct should have size 2
      ids.filter(running) shouldBe empty
    }

    "start a container for every test of a ForEach suite" in {
      seenBy(classOf[TwoTestsForEach]).distinct should have size 2
    }

    "run afterContainersStart once per suite, against a container that is new each time" in {
      seenBy(classOf[FirstSetup], classOf[SecondSetup]) shouldBe List("CREATE TABLE", "CREATE TABLE")
    }

    "refuse withContainers while the suite is built" in {
      val events = outcomeOf(classOf[ReadsTooEarly])

      messages(events).mkString should include("'withContainers' method can't be used before all containers are started")
    }

    "abort the suite when the container cannot start, and try the container again for the next suite" in {
      starts = 0

      val events = outcomeOf(classOf[FirstBroken]) ++ outcomeOf(classOf[SecondBroken])

      events.map(_.status).distinct shouldBe List(Status.Error)
      messages(events).head should not include "the disk is full"
      starts shouldBe 2
    }

    "leave the first container running when the second cannot start" in {
      val ids = seenBy(classOf[SecondContainerBroken])

      ids should have size 1
      ids.filter(running) shouldBe ids
      ids.foreach(remove)
    }

    "wait for the whole startup timeout when the container has exited and a log line is awaited" in {
      val exiting = GenericContainer.Def(
        valkeyImage,
        command = Seq("sh", "-c", "sleep 1; exit 3"),
        waitStrategy = Wait.forLogMessage(".*never.*", 1).withStartupTimeout(java.time.Duration.ofSeconds(8))
      )

      timed(Try(exiting.start())) should be >= 8.seconds
    }

    "start a MongoDB that refuses a transaction, unless the container is told to be a replica set" in {
      val standalone = MongoDBContainer(mongoImage)
      val replicaSet = MongoDBContainer(mongoImage).configure(container => container.withReplicaSet(): Unit)
      try
        standalone.start()
        replicaSet.start()

        Try(Probes.commitTransaction(Mongo(standalone.replicaSetUrl), "x")).isFailure shouldBe true
        Probes.commitTransaction(Mongo(replicaSet.replicaSetUrl), "x") shouldBe 1
        ConnectionString(standalone.replicaSetUrl).getDatabase shouldBe "test"
      finally
        standalone.stop()
        replicaSet.stop()
    }
  }

  "testkit4s" should {

    "start one container for the suites that ask for the same service, and keep it after them" in {
      val ids = seenBy(classOf[FirstShared], classOf[SecondShared])

      ids should have size 2
      ids.distinct should have size 1
      ids.distinct.filter(running) shouldBe ids.distinct
    }

    "run a suite's own setup against the container the suite before it has used" in {
      seenBy(classOf[FirstSharedSetup], classOf[SecondSharedSetup]) shouldBe List("CREATE TABLE", """ERROR:  relation "orders" already exists""")
    }

    "run the function of a ContainerService once, however many suites use it" in {
      prepared = 0

      seenBy(classOf[FirstPrepared], classOf[SecondPrepared]) shouldBe List("orders", "orders")
      prepared shouldBe 1
    }

    "refuse a service that is read while the suite is built" in {
      messages(outcomeOf(classOf[ReadsServiceTooEarly])).mkString should include("is read before the suite started it")
    }

    "abort the suite when a service cannot start, with the container's last lines, and not start it again" in {
      starts = 0

      val first  = outcomeOf(classOf[FirstBrokenService])
      val second = outcomeOf(classOf[SecondBrokenService])

      (first ++ second).map(_.status).distinct shouldBe List(Status.Error)
      messages(first).head should endWith("The container's last lines:\n  the disk is full")
      messages(second).head should startWith("broken is unavailable: it failed to start earlier in this run: ")
    }

    "start a new container for each lease in turn, on Lifetime.Suite and under a name of its own" in {
      val service = ContainerService("one per test", ValkeyContainer.default.spec)(_.id)
      val ids     = List.fill(2) {
        val lease = Services.acquire(service, Lifetime.Suite)
        try lease.value
        finally lease.close()
      }

      ids.distinct should have size 2
      ids.filter(running) shouldBe empty
    }

    "give Lifetime.Suite no container of its own while the same service is held for the run" in {
      val run   = Services.acquire(MongoContainer.default)
      val suite = Services.acquire(MongoContainer.default, Lifetime.Suite)

      suite.value shouldBe run.value
      suite.close()
      run.close()
    }

    "start a MongoDB whose transactions work only as a replica set, and one of its own for another set name" in {
      val standalone = Services.acquire(MongoContainer.default)
      val shared     = Services.acquire(MongoContainer.singleNodeReplicaSet)
      val own        = Services.acquire(MongoContainer.default.asReplicaSet("payments"), Lifetime.Suite)
      try
        Try(Probes.commitTransaction(standalone.value, "x")).isFailure shouldBe true
        Probes.commitTransaction(own.value, "x") shouldBe 1
        own.value should not be shared.value
        Option(ConnectionString(standalone.value.uri).getDatabase) shouldBe None
      finally List(standalone, shared, own).foreach(_.close())
    }
  }

  "a testcontainers-scala container in a Service" should {

    "be shared like any other service" in {
      starts = 0

      val ids = seenBy(classOf[FirstWrapped], classOf[SecondWrapped])

      ids.distinct should have size 1
      starts shouldBe 1
    }

    "fail with the message of Testcontainers, without the container's last lines" in {
      val broken  = Service("wrapped", "wrapped and broken") {
        val container = brokenDef.start()
        Running(container)(container.stop())
      }
      val failure = the[ServiceUnavailable] thrownBy Services.acquire(broken, Lifetime.Suite)

      failure.getMessage should startWith("wrapped is unavailable: Container startup failed for image ")
      failure.getMessage should not include "the disk is full"
    }
  }

  private def seenBy(suites: Class[?]*): List[String] =
    seen.clear()
    suites.foreach { suite =>
      val events = outcomeOf(suite)
      if events.exists(_.status != Status.Success)
      then info(s"${suite.getSimpleName}: ${messages(events).mkString.linesIterator.nextOption().getOrElse("")}")
    }
    seen.toList

object ComingFromTestcontainersScalaBehaviorSpec extends Matchers:

  val seen: ListBuffer[String] = ListBuffer.empty
  @volatile var starts: Int    = 0
  @volatile var prepared: Int  = 0

  val valkeyImage: String         = ValkeyContainer.image
  val mongoImage: DockerImageName = DockerImageName.parse(MongoContainer.image)
  val exits: List[String]         = List("sh", "-c", "echo the disk is full; exit 3")

  def outcomeOf(suite: Class[?]): List[Event] = FailsRatherThanSkipsItSpec.outcome(org.scalatest.tools.Framework(), suite.getName, "org.scalatest.Suite")

  def messages(events: List[Event]): List[String] = events.flatMap(event => Option.when(event.throwable.isDefined)(event.throwable.get.getMessage))

  def timed(action: => Any): FiniteDuration =
    val started = System.nanoTime
    action: Unit
    (System.nanoTime - started).nanos

  def running(id: String): Boolean =
    DockerClientFactory.instance().client().listContainersCmd().withIdFilter(List(id).asJava).exec().asScala.nonEmpty

  def remove(id: String): Unit = DockerClientFactory.instance().client().removeContainerCmd(id).withForce(true).exec(): Unit

  final class Counted(command: Seq[String] = Nil, waiting: WaitStrategy = Wait.forListeningPort()) extends ContainerDef:

    override type Container = GenericContainer

    override protected def createContainer(): GenericContainer =
      starts += 1
      GenericContainer(valkeyImage, exposedPorts = Seq(6379), command = command, waitStrategy = waiting)

  val valkeyDef: Counted = Counted()
  val brokenDef: Counted = Counted(exits, Wait.forLogMessage(".*never.*", 1).withStartupTimeout(java.time.Duration.ofSeconds(3)))

  val postgresDef: GenericContainer.Def[GenericContainer] =
    GenericContainer.Def(
      "postgres:18-alpine",
      exposedPorts = Seq(5432),
      env = Map("POSTGRES_PASSWORD" -> "orders"),
      waitStrategy = Wait.forLogMessage(".*ready to accept connections.*", 2),
    )

  val postgresSpec: ContainerSpec =
    ContainerSpec(
      "postgres:18-alpine",
      ports = List(5432),
      env = Map("POSTGRES_PASSWORD" -> "orders"),
      readiness = Readiness.LogLine(".*ready to accept connections.*", times = 2),
    )

  val createTable: List[String] = List("psql", "-h", "localhost", "-U", "postgres", "-c", "CREATE TABLE orders (id INT)")

  val sharedPostgres: Service[StartedContainer] = ContainerService("postgres of suites with a setup", postgresSpec)(identity)

  val preparedPostgres: Service[String] =
    ContainerService("postgres with a table", postgresSpec) { container =>
      prepared += 1
      container.exec(createTable*).succeeded shouldBe true
      "orders"
    }

  val sharedValkey: Service[String] = ContainerService("valkey of two suites", ValkeyContainer.default.spec)(_.id)

  val brokenService: Service[Unit] = ContainerService("broken", ContainerSpec(valkeyImage, ports = List(6379), command = exits))(_ => ())

  val wrapped: Service[GenericContainer] =
    Service("wrapped", "wrapped") {
      val container = valkeyDef.start()
      Running(container)(container.stop())
    }

  sealed abstract class ForAll(definition: Counted) extends AnyFunSuite, TestContainerForAll:
    override val containerDef: Counted = definition
    test("one")(withContainers(container => seen += container.containerId))

  @DoNotDiscover final class FirstForAll  extends ForAll(valkeyDef)
  @DoNotDiscover final class SecondForAll extends ForAll(valkeyDef)
  @DoNotDiscover final class FirstBroken  extends ForAll(brokenDef)
  @DoNotDiscover final class SecondBroken extends ForAll(brokenDef)

  @DoNotDiscover
  final class TwoTestsForEach extends AnyFunSuite, TestContainerForEach:
    override val containerDef: Counted = valkeyDef
    test("one")(withContainers(container => seen += container.containerId))
    test("two")(withContainers(container => seen += container.containerId))

  sealed abstract class Setup extends AnyFunSuite, TestContainerForAll:
    override val containerDef: GenericContainer.Def[GenericContainer]    = postgresDef
    override def afterContainersStart(container: GenericContainer): Unit = seen += container.execInContainer(createTable*).getStdout.trim: Unit
    test("one")(assert(seen.nonEmpty))

  @DoNotDiscover final class FirstSetup  extends Setup
  @DoNotDiscover final class SecondSetup extends Setup

  @DoNotDiscover
  final class ReadsTooEarly extends AnyFunSuite, TestContainerForAll:
    override val containerDef: Counted = valkeyDef
    val id: String                     = withContainers(_.containerId)
    test("one")(assert(id.nonEmpty))

  @DoNotDiscover
  final class SecondContainerBroken extends AnyFunSuite, TestContainersForAll:
    override type Containers = GenericContainer and GenericContainer
    override def startContainers(): Containers =
      val first = valkeyDef.start()
      seen += first.containerId
      first and brokenDef.start()
    test("one")(assert(seen.isEmpty))

  sealed abstract class Holds(wanted: Service[String]) extends AnyFunSuite, ServiceSuite:
    private val held = service(wanted)
    test("one")(seen += held())

  @DoNotDiscover final class FirstShared    extends Holds(sharedValkey)
  @DoNotDiscover final class SecondShared   extends Holds(sharedValkey)
  @DoNotDiscover final class FirstPrepared  extends Holds(preparedPostgres)
  @DoNotDiscover final class SecondPrepared extends Holds(preparedPostgres)
  @DoNotDiscover final class FirstWrapped   extends Holds(wrapped.map(_.containerId))
  @DoNotDiscover final class SecondWrapped  extends Holds(wrapped.map(_.containerId))

  sealed abstract class SharedSetup extends AnyFunSuite, ServiceSuite:
    private val postgres = service(sharedPostgres)

    override protected def beforeAll(): Unit =
      super.beforeAll()
      val created = postgres().exec(createTable*)
      seen += (if created.succeeded then created.stdout.trim else created.stderr.trim): Unit

    test("one")(assert(seen.nonEmpty))

  @DoNotDiscover final class FirstSharedSetup  extends SharedSetup
  @DoNotDiscover final class SecondSharedSetup extends SharedSetup

  @DoNotDiscover
  final class ReadsServiceTooEarly extends AnyFunSuite, ServiceSuite:
    private val valkey = service(ValkeyContainer.default)
    val port: Int      = valkey().port
    test("one")(assert(port > 0))

  sealed abstract class NeedsBroken extends AnyFunSuite, ServiceSuite:
    private val broken = service(brokenService)
    test("one")(broken())

  @DoNotDiscover final class FirstBrokenService  extends NeedsBroken
  @DoNotDiscover final class SecondBrokenService extends NeedsBroken

end ComingFromTestcontainersScalaBehaviorSpec
