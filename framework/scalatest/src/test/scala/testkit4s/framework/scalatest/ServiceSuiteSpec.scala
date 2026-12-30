package testkit4s.framework.scalatest

import java.util.concurrent.atomic.AtomicInteger

import scala.collection.mutable.ListBuffer

import org.scalatest.wordspec.AnyWordSpec
import org.scalatest.funsuite.AnyFunSuite
import org.scalatest.matchers.should.Matchers
import org.scalatest.events.{Event, SuiteAborted, TestFailed, TestSucceeded}
import org.scalatest.{Args, DoNotDiscover, OneInstancePerTest, ParallelTestExecution, Reporter, Suite}

import testkit4s.{Lifetime, Running, Service}

final class ServiceSuiteSpec extends AnyWordSpec, Matchers:

  import ServiceSuiteSpec.*

  "A suite with services" should {

    "start them before its first test and let go of them after its last" in {
      val events = eventsOf(Plain())

      events.collect { case passed: TestSucceeded => passed.testName } shouldBe List("reads both", "reads both again")
      (plainFirst.starts.get, plainFirst.stops.get) shouldBe ((1, 1))
      (plainSecond.starts.get, plainSecond.stops.get) shouldBe ((1, 1))
    }

    "let go of every service when it ends, also when one of them fails to stop" in {
      val failure = the[IllegalStateException] thrownBy eventsOf(OneWillNotStop())

      failure.getMessage shouldBe "stubborn would not stop"
      stopsBeforeStubborn.stops.get shouldBe 1
    }

    "say that a service is read too early, when it is read while the suite is built" in {
      val failure = the[IllegalStateException] thrownBy ReadsTooEarly()

      failure.getMessage shouldBe "too early is read before the suite started it; read it inside a test, not while the suite is built"
    }
  }

  "A suite that runs every test in an instance of its own" should {

    "hand each test the services the suite started, with OneInstancePerTest" in {
      val events = eventsOf(InstancePerTest())

      events.collect { case failed: TestFailed => failed.message } shouldBe empty
      events.collect { case passed: TestSucceeded => passed.testName } shouldBe List("reads the service", "reads it and the lazy one")
      (perTest.starts.get, perTest.stops.get) shouldBe ((1, 1))
      perTestLazy.starts.get shouldBe perTestLazy.stops.get
    }

    "hand each test the services the suite started, with ParallelTestExecution" in {
      val events = eventsOf(InParallel())

      events.collect { case failed: TestFailed => failed.message } shouldBe empty
      events.collect { case passed: TestSucceeded => passed.testName }.sorted shouldBe List("reads the service", "reads the service again")
      (parallel.starts.get, parallel.stops.get) shouldBe ((1, 1))
    }
  }

object ServiceSuiteSpec:

  final class Counting(val name: String, stopFails: Boolean = false) extends Service[Int]:
    val starts = AtomicInteger(0)
    val stops  = AtomicInteger(0)

    def start(): Running[Int] =
      Running(starts.incrementAndGet()) {
        stops.incrementAndGet(): Unit
        if stopFails
        then throw IllegalStateException(s"$name would not stop")
      }

  val plainFirst          = Counting("plain first")
  val plainSecond         = Counting("plain second")
  val stopsBeforeStubborn = Counting("declared before stubborn")
  val stubborn            = Counting("stubborn", stopFails = true)
  val tooEarly            = Counting("too early")
  val perTest             = Counting("per test")
  val perTestLazy         = Counting("per test, lazy")
  val parallel            = Counting("parallel")

  def eventsOf(suite: Suite): List[Event] =
    val events   = ListBuffer.empty[Event]
    val reporter = new Reporter:
      def apply(event: Event): Unit = events.synchronized(events += event: Unit)
    suite.run(None, Args(reporter)).waitUntilCompleted()
    events.toList.filter {
      case _: TestSucceeded | _: TestFailed | _: SuiteAborted => true
      case _                                                  => false
    }

  @DoNotDiscover
  final class Plain extends AnyFunSuite, ServiceSuite:
    private val first  = service(plainFirst, Lifetime.Suite)
    private val second = service(plainSecond, Lifetime.Suite)
    test("reads both")(assert(first() == 1 && second() == 1))
    test("reads both again")(assert(first.value == 1 && second.value == 1))

  @DoNotDiscover
  final class OneWillNotStop extends AnyFunSuite, ServiceSuite:
    private val first  = service(stopsBeforeStubborn, Lifetime.Suite)
    private val second = service(stubborn, Lifetime.Suite)
    test("reads both")(assert(first() == 1 && second() == 1))

  @DoNotDiscover
  final class ReadsTooEarly extends AnyFunSuite, ServiceSuite:
    private val early = service(tooEarly, Lifetime.Suite)
    val read: Int     = early()
    test("never runs")(assert(read == 1))

  @DoNotDiscover
  final class InstancePerTest extends AnyFunSuite, ServiceSuite, OneInstancePerTest:
    private val held = service(perTest, Lifetime.Suite)
    private val late = lazyService(perTestLazy, Lifetime.Suite)
    test("reads the service")(assert(held() == 1))
    test("reads it and the lazy one")(assert(held() == 1 && late() > 0))

  @DoNotDiscover
  final class InParallel extends AnyFunSuite, ServiceSuite, ParallelTestExecution:
    private val held = service(parallel, Lifetime.Suite)
    test("reads the service")(assert(held() == 1))
    test("reads the service again")(assert(held() == 1))
