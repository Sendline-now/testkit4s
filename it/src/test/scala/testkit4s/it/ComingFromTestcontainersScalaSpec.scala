package testkit4s.it

import java.nio.file.{Files, Path}

import org.scalatest.DoNotDiscover
import org.scalatest.wordspec.AnyWordSpec
import org.scalatest.matchers.should.Matchers

// format: off
object ComingFromTestcontainersScalaSpec:

  object Before:
    import munit.FunSuite
    import org.scalatest.funsuite.AnyFunSuite
    import org.testcontainers.utility.DockerImageName
    import org.testcontainers.containers.wait.strategy.Wait

    import com.dimafeng.testcontainers.lifecycle.and
    import com.dimafeng.testcontainers.munit.fixtures.TestContainersFixtures
    import com.dimafeng.testcontainers.{ForAllTestContainer, GenericContainer, MongoDBContainer, MultipleContainers}
    import com.dimafeng.testcontainers.scalatest.{TestContainerForAll, TestContainerForEach, TestContainersForAll}

    val mongoImage: DockerImageName = DockerImageName.parse("mongo:8.2")

    @DoNotDiscover
    final class OrdersSpec
        extends AnyFunSuite, TestContainerForAll:

      override val containerDef: MongoDBContainer.Def =
        MongoDBContainer.Def(mongoImage)

      test("an order is kept") {
        withContainers { mongo =>
          val orders = Orders(mongo.replicaSetUrl)

          orders.add(7, "ann")
          assert(orders.customer(7) == "ann")
        }
      }

    val valkeyDef = GenericContainer.Def(
      "valkey/valkey:8.1.13-alpine",
      exposedPorts = Seq(6379),
    )

    @DoNotDiscover
    final class CheckoutSpec
        extends AnyFunSuite, TestContainersForAll:

      override type Containers =
        MongoDBContainer and GenericContainer

      override def startContainers(): Containers =
        val mongo  = MongoDBContainer.Def(mongoImage).start()
        val valkey = valkeyDef.start()

        mongo and valkey

      test("checkout reaches both") {
        withContainers { case mongo and valkey =>
          assert(mongo.mappedPort(27017) > 0)
          assert(valkey.mappedPort(6379) > 0)
        }
      }

    val ordersDb = GenericContainer.Def(
      "postgres:18-alpine",
      exposedPorts = Seq(5432),
      env = Map("POSTGRES_PASSWORD" -> "orders"),
      waitStrategy = Wait.forLogMessage(
        ".*ready to accept connections.*", 2
      ),
    )

    def address(db: GenericContainer): String =
      s"${db.host}:${db.mappedPort(5432)}"

    @DoNotDiscover
    final class EmptySpec
        extends AnyFunSuite, TestContainerForEach:

      override val containerDef: MongoDBContainer.Def =
        MongoDBContainer.Def(mongoImage)

      test("there are no orders at first") {
        withContainers { mongo =>
          assert(Orders(mongo.replicaSetUrl).count == 0)
        }
      }

    final class OrdersSuite
        extends FunSuite, TestContainersFixtures:

      private val mongo = ForAllContainerFixture(
        MongoDBContainer(mongoImage)
      )

      override def munitFixtures = List(mongo)

      test("an order is kept") {
        val orders = Orders(mongo().replicaSetUrl)

        orders.add(7, "ann")
        assertEquals(orders.customer(7), "ann")
      }

    @DoNotDiscover
    final class LegacySpec extends AnyFunSuite, ForAllTestContainer:

      private lazy val mongo  = MongoDBContainer(mongoImage)
      private lazy val valkey = GenericContainer("valkey/valkey:8.1.13-alpine", exposedPorts = Seq(6379))

      override val container: MultipleContainers = MultipleContainers(mongo, valkey)

      test("both are reached") {
        assert(mongo.mappedPort(27017) > 0 && valkey.mappedPort(6379) > 0)
      }
  end Before

  object After:
    import munit.FunSuite
    import org.scalatest.funsuite.AnyFunSuite

    import testkit4s.{Lifetime, Services}
    import testkit4s.framework.munit.ServiceFixture
    import testkit4s.framework.scalatest.ServiceSuite
    import testkit4s.testcontainers.{ContainerService, ContainerSpec, MongoContainer, Readiness, ValkeyContainer}

    @DoNotDiscover
    final class OrdersSpec
        extends AnyFunSuite, ServiceSuite:

      private val mongo =
        service(MongoContainer.default)

      test("an order is kept") {
        val orders = Orders(mongo().uri, "orders_spec")

        orders.add(7, "ann")
        assert(orders.customer(7) == "ann")
      }

    @DoNotDiscover
    final class CheckoutSpec
        extends AnyFunSuite, ServiceSuite:

      private val mongo  = service(MongoContainer.default)
      private val valkey = service(ValkeyContainer.default)

      test("checkout reaches both") {
        assert(mongo().uri.nonEmpty)
        assert(valkey().port > 0)
      }

    val ordersDb = ContainerService(
      "orders-db",
      ContainerSpec(
        "postgres:18-alpine",
        ports = List(5432),
        env = Map("POSTGRES_PASSWORD" -> "orders"),
        readiness = Readiness.LogLine(
          ".*ready to accept connections.*", times = 2
        ),
      ),
    ) { db => s"${db.host}:${db.port(5432)}" }

    val emptyMongo = ContainerService(
      "mongo for one test",
      MongoContainer.default.spec,
    ) { mongo =>
      s"mongodb://${mongo.host}:${mongo.port(27017)}"
    }

    @DoNotDiscover
    final class EmptySpec extends AnyFunSuite:

      test("there are no orders at first") {
        val mongo =
          Services.acquire(emptyMongo, Lifetime.Suite)

        try assert(Orders(mongo.value).count == 0)
        finally mongo.close()
      }

    final class OrdersSuite extends FunSuite:

      private val mongo =
        ServiceFixture(MongoContainer.default)

      override def munitFixtures = List(mongo)

      test("an order is kept") {
        val orders = Orders(mongo().uri, "orders_suite")

        orders.add(7, "ann")
        assertEquals(orders.customer(7), "ann")
      }
  end After

  object Together:
    import org.scalatest.funsuite.AnyFunSuite
    import org.testcontainers.utility.DockerImageName

    import com.dimafeng.testcontainers.PostgreSQLContainer
    import com.dimafeng.testcontainers.scalatest.TestContainerForAll

    import testkit4s.testcontainers.MongoContainer
    import testkit4s.framework.scalatest.ServiceSuite

    @DoNotDiscover
    final class ReportsSpec extends AnyFunSuite, TestContainerForAll, ServiceSuite:

      override val containerDef: PostgreSQLContainer.Def = PostgreSQLContainer.Def(DockerImageName.parse("postgres:18-alpine"))

      private val mongo = service(MongoContainer.default)

      test("a report reads both") {
        withContainers { postgres =>
          assert(postgres.jdbcUrl.startsWith("jdbc:postgresql://"))
          assert(mongo().uri.startsWith("mongodb://"))
        }
      }
  end Together

  object Kept:
    import org.scalatest.funsuite.AnyFunSuite
    import org.testcontainers.utility.DockerImageName

    import com.dimafeng.testcontainers.{ContainerDef, PostgreSQLContainer}

    import testkit4s.{Running, Service}
    import testkit4s.framework.scalatest.ServiceSuite

    object TestServices:

      val postgres: Service[PostgreSQLContainer] =
        shared("postgres", PostgreSQLContainer.Def(DockerImageName.parse("postgres:18-alpine")))

      private def shared(name: String, definition: ContainerDef): Service[definition.Container] =
        Service(name, name) {
          val container = definition.start()
          Running(container)(container.stop())
        }

    @DoNotDiscover
    final class InvoicesSpec extends AnyFunSuite, ServiceSuite:

      private val postgres = service(TestServices.postgres)

      test("invoices reach postgres") {
        assert(postgres().jdbcUrl.startsWith("jdbc:postgresql://"))
      }
  end Kept
  // format: on

  private val root: Path =
    Iterator.iterate(Path.of("").toAbsolutePath)(_.getParent).find(directory => Files.exists(directory.resolve("docs/coming-from-testcontainers-scala.md"))).get

  private val spec  = root.resolve("it/src/test/scala/testkit4s/it/ComingFromTestcontainersScalaSpec.scala")
  private val guide = root.resolve("docs/coming-from-testcontainers-scala.md")

  private def lines(text: String): List[String] = text.linesIterator.map(_.trim).filter(_.nonEmpty).toList

  private def program(name: String): List[String] =
    lines(Files.readString(spec)).dropWhile(_ != s"object $name:").takeWhile(_ != s"end $name")

  def examples(tag: String): List[String] =
    raw"(?s)```$tag\r?\n(.*?)```".r.findAllMatchIn(Files.readString(guide)).map(_.group(1)).toList

  def missing(tag: String, name: String): List[String] =
    examples(tag).flatMap(_.split(raw"\r?\n\r?\n")).filterNot(part => program(name).containsSlice(lines(part)))

end ComingFromTestcontainersScalaSpec

final class ComingFromTestcontainersScalaSpec extends AnyWordSpec, Matchers:

  import ComingFromTestcontainersScalaSpec.*
  import FailsRatherThanSkipsItSpec.outcome

  "the guide's examples" should {

    "come in pairs" in {
      examples("scala testcontainers-scala") should not be empty
      examples("scala testcontainers-scala") should have size examples("scala testkit4s").size
    }

    "be the testcontainers-scala code compiled here" in {
      missing("scala testcontainers-scala", "Before") shouldBe empty
    }

    "be the testkit4s code compiled here" in {
      missing("scala testkit4s", "After") shouldBe empty
    }

    "be the code of both compiled here" in {
      examples("scala together") should not be empty
      missing("scala together", "Together") shouldBe empty
    }

    "be the wrapped containers compiled here" in {
      examples("scala kept") should not be empty
      missing("scala kept", "Kept") shouldBe empty
    }

    "pass as scalatest suites, in both libraries" in {
      val suites = List(
        classOf[Before.OrdersSpec],
        classOf[Before.CheckoutSpec],
        classOf[Before.EmptySpec],
        classOf[Before.LegacySpec],
        classOf[After.OrdersSpec],
        classOf[After.CheckoutSpec],
        classOf[After.EmptySpec],
        classOf[Together.ReportsSpec],
        classOf[Kept.InvoicesSpec],
      )

      suites.map(suite => suite.getName -> passed(org.scalatest.tools.Framework(), suite, "org.scalatest.Suite")) shouldBe suites.map(_.getName -> true)
    }

    "pass as munit suites, in both libraries" in {
      passed(munit.Framework(), classOf[Before.OrdersSuite], "munit.Suite") shouldBe true
      passed(munit.Framework(), classOf[After.OrdersSuite], "munit.Suite") shouldBe true
    }
  }

  private def passed(framework: sbt.testing.Framework, suite: Class[?], superclass: String): Boolean =
    outcome(framework, suite.getName, superclass).map(_.status) == List(sbt.testing.Status.Success)
