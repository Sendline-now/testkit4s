package testkit4s.it

import scala.concurrent.duration.*
import scala.collection.mutable.ListBuffer

import zio.ZIO
import sbt.testing.*
import cats.effect.IO
import munit.FunSuite
import zio.test.{assertTrue, ZIOSpecDefault}
import org.scalatest.DoNotDiscover
import org.scalatest.wordspec.AnyWordSpec
import org.scalatest.matchers.should.Matchers

import testkit4s.runtime.zio.layer
import testkit4s.framework.ziotest.ServiceSpec
import testkit4s.framework.munit.ServiceFixture
import testkit4s.framework.weaver.ServiceIOSuite
import testkit4s.framework.scalatest.ServiceSuite
import testkit4s.{Lifetime, Services, ServiceUnavailable}
import testkit4s.testcontainers.{ContainerService, ContainerSpec, Mongo, MongoContainer, Readiness, ValkeyContainer}

final class FailsRatherThanSkipsItSpec extends AnyWordSpec, Matchers:

  import FailsRatherThanSkipsItSpec.*

  "A suite whose service cannot start" should {

    "be reported by scalatest as an error, with none of its tests canceled, skipped or passed" in {
      val events = outcome(org.scalatest.tools.Framework(), classOf[NeedsMissingImage].getName, "org.scalatest.Suite")

      events.map(_.status).distinct shouldBe List(Status.Error)
      events.flatMap(event => Option.when(event.throwable.isDefined)(event.throwable.get.getMessage)).head should startWith(
        "mongo is unavailable: sendline/testkit4s-no-such-image:0 did not start: Status 404: "
      )
    }

    "be reported by munit as a failure, with none of its tests skipped or passed" in {
      val statuses = outcome(munit.Framework(), classOf[MunitNeedsMissingImage].getName, "munit.Suite").map(_.status).toSet

      statuses should not be empty
      statuses.subsetOf(Set(Status.Error, Status.Failure)) shouldBe true
    }

    "be reported by weaver as an error that carries the reason, with none of its tests skipped or passed" in {
      val events = outcome(weaver.framework.CatsEffect(), classOf[WeaverNeedsMissingImage.type].getName.stripSuffix("$"), "weaver.BaseCatsSuite", module = true)

      events.map(_.status) shouldBe List(Status.Error)
      events.head.throwable.get.getMessage should startWith("mongo is unavailable: ")
    }

    "stop a zio-test run with the reason, because zio-test builds every bootstrap layer before the first spec" in {
      val failure = the[Throwable] thrownBy outcome(
        zio.test.sbt.ZTestFramework(),
        classOf[ZioNeedsMissingImage.type].getName.stripSuffix("$"),
        "zio.test.ZIOSpecAbstract",
        module = true
      )

      failure.getMessage should startWith("mongo is unavailable: ")
    }

    "fail only its own zio-test spec when the spec provides the layer itself" in {
      val events = outcome(zio.test.sbt.ZTestFramework(), classOf[ZioProvidesMissingImage.type].getName.stripSuffix("$"), "zio.test.ZIOSpecAbstract", module = true)

      events.map(_.status) shouldBe List(Status.Failure)
      events.head.throwable.get.getMessage should include("mongo is unavailable: ")
    }

    "fail only the scalatest test that reads a lazy service, and run the rest of the suite" in {
      val events = outcome(org.scalatest.tools.Framework(), classOf[OneTestNeedsMissingImage].getName, "org.scalatest.Suite")

      events.map(_.status).sortBy(_.name) shouldBe List(Status.Failure, Status.Success)
      events.flatMap(event => Option.when(event.throwable.isDefined)(event.throwable.get.getMessage)).head should startWith("mongo is unavailable: ")
    }

    "fail only the munit test that reads a lazy fixture, and run the rest of the suite" in {
      val events = outcome(munit.Framework(), classOf[MunitOneTestNeedsMissingImage].getName, "munit.Suite")

      events.map(_.status).sortBy(_.name) shouldBe List(Status.Failure, Status.Success)
    }

    "fail at once the second time, with the reason of the first, instead of waiting for the container again" in {
      val waiting = ContainerSpec(ValkeyContainer.image, readiness = Readiness.LogLine(".*never printed.*"), startupTimeout = 5.seconds)
      val service = ContainerService("slow to fail", waiting)(_ => ())
      val first   = the[ServiceUnavailable] thrownBy service.acquire(Lifetime.Suite).close()
      val started = System.nanoTime

      val second = the[ServiceUnavailable] thrownBy service.acquire(Lifetime.Suite).close()

      (System.nanoTime - started).nanos should be < 1.second
      second.getMessage shouldBe s"slow to fail is unavailable: it failed to start earlier in this run: ${first.reason}"
      Probes.runningContainers("slow to fail") shouldBe 0
    }

    "let go of the services it had already started before the one that failed" in {
      outcome(org.scalatest.tools.Framework(), classOf[NeedsMissingImage].getName, "org.scalatest.Suite"): Unit

      Services.running should not contain started.key
    }

    "say what the container waited for and show its last lines, when it starts but never gets ready" in {
      val waiting = ContainerSpec(ValkeyContainer.image, readiness = Readiness.LogLine(".*no such line.*"), startupTimeout = 5.seconds)
      val service = ContainerService("never ready", waiting)(_ => ())

      val failure = the[ServiceUnavailable] thrownBy service.acquire(Lifetime.Suite).close()

      failure.getMessage should startWith(
        s"never ready is unavailable: ${ValkeyContainer.image} did not start: Timed out waiting for log output matching '.*no such line.*'"
      )
      failure.getMessage should include("\nThe container's last lines:\n")
      failure.getMessage should include("Ready to accept connections")
      Probes.runningContainers("never ready") shouldBe 0
    }

    "notice at once that a container exited, and show its exit code and what it said" in {
      val exiting = ContainerSpec(ValkeyContainer.image, command = List("sh", "-c", "echo the disk is full; exit 3"), readiness = Readiness.LogLine(".*no such line.*"))
      val service = ContainerService("exits at once", exiting)(_ => ())
      val started = System.nanoTime

      val failure = the[ServiceUnavailable] thrownBy service.acquire(Lifetime.Suite).close()

      failure.getMessage should startWith(s"exits at once is unavailable: ${ValkeyContainer.image} did not start: ")
      failure.getMessage should (include("xited with code 3") or include("Container did not start correctly."))
      failure.getMessage should endWith("\nThe container's last lines:\n  the disk is full")
      (System.nanoTime - started).nanos should be < exiting.startupTimeout / 4
    }

    "suggest the variable under the reason and above the container's last lines, when the container ran" in {
      val waiting = ContainerSpec(ValkeyContainer.image, readiness = Readiness.LogLine(".*not a line of valkey.*"), startupTimeout = 5.seconds)
      val service = ContainerService("hinted", waiting)(_ => "").orExternal("TESTKIT4S_PROBE_HINTED_URI")(identity)

      val failure = the[ServiceUnavailable] thrownBy service.acquire(Lifetime.Suite).close()

      failure.reason.linesIterator.take(3).toList shouldBe List(
        s"${ValkeyContainer.image} did not start: Timed out waiting for log output matching '.*not a line of valkey.*'",
        "Or set TESTKIT4S_PROBE_HINTED_URI to use one that is already running.",
        "The container's last lines:",
      )
    }

    "suggest the variable that would point it at a service that is already running" in {
      val failure = the[ServiceUnavailable] thrownBy missing.orExternal("TESTKIT4S_PROBE_MONGO_URI")(Mongo(_)).acquire().close()

      failure.getMessage should endWith("\nOr set TESTKIT4S_PROBE_MONGO_URI to use one that is already running.")
    }
  }

object FailsRatherThanSkipsItSpec:

  val started: ValkeyContainer = ValkeyContainer(startupTimeout = 61.seconds)
  val missing: MongoContainer  = MongoContainer.default.withImage("sendline/testkit4s-no-such-image:0")

  def outcome(framework: Framework, suite: String, superclass: String, module: Boolean = false): List[Event] =
    val events                            = ListBuffer.empty[Event]
    val handler                           = new EventHandler:
      def handle(event: Event): Unit = events += event: Unit
    val fingerprint                       = new SubclassFingerprint:
      def isModule: Boolean                = module
      def superclassName: String           = superclass
      def requireNoArgConstructor: Boolean = true
    val runner                            = framework.runner(Array.empty, Array.empty, getClass.getClassLoader)
    def execute(tasks: Array[Task]): Unit = tasks.foreach(task => execute(task.execute(handler, Array.empty)))
    execute(runner.tasks(Array(TaskDef(suite, fingerprint, true, Array(SuiteSelector())))))
    runner.done(): Unit
    events.toList

  @DoNotDiscover
  final class NeedsMissingImage extends AnyWordSpec, ServiceSuite:

    private val valkey = service(started, Lifetime.Suite)
    private val mongo  = service(missing)

    "A suite that needs a service which cannot start" should {
      "never run its test" in {
        assert(valkey().uri.nonEmpty && mongo().uri.nonEmpty)
      }
    }

  @DoNotDiscover
  final class OneTestNeedsMissingImage extends AnyWordSpec, ServiceSuite:

    private val mongo = lazyService(missing)

    "A suite in which one test needs a service that cannot start" should {
      "fail that test" in {
        assert(mongo().uri.nonEmpty)
      }
      "run the tests that never read it" in {
        assert(1 + 1 == 2)
      }
    }

  final class MunitOneTestNeedsMissingImage extends FunSuite:

    private val mongo = ServiceFixture.lazily(missing)

    override def munitFixtures: Seq[munit.AnyFixture[?]] = List(mongo)

    test("fails without its mongo") {
      assert(mongo().uri.nonEmpty)
    }

    test("runs without reading it") {
      assertEquals(1 + 1, 2)
    }

  final class MunitNeedsMissingImage extends FunSuite:

    private val mongo = ServiceFixture(missing)

    override def munitFixtures: Seq[munit.AnyFixture[?]] = List(mongo)

    test("never runs without its mongo") {
      assert(mongo().uri.nonEmpty)
    }

  object WeaverNeedsMissingImage extends ServiceIOSuite[Mongo](missing):

    test("never runs without its mongo") { mongo =>
      IO(expect(mongo.uri.nonEmpty))
    }

  object ZioNeedsMissingImage extends ServiceSpec[Mongo](missing):

    def spec =
      test("never runs without its mongo") {
        ZIO.service[Mongo].map(mongo => assertTrue(mongo.uri.nonEmpty))
      }

  object ZioProvidesMissingImage extends ZIOSpecDefault:

    def spec =
      test("never runs without its mongo") {
        ZIO.service[Mongo].map(mongo => assertTrue(mongo.uri.nonEmpty))
      }.provideLayerShared(missing.layer())
