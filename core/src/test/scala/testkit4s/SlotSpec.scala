package testkit4s

import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

import scala.concurrent.duration.*
import scala.concurrent.{Await, ExecutionContext, Future}

import org.scalatest.wordspec.AnyWordSpec
import org.scalatest.matchers.should.Matchers

import testkit4s.internal.Slot

final class SlotSpec extends AnyWordSpec, Matchers:

  import SlotSpec.*

  "A service that a suite starts with itself" should {

    "be started when the suite begins and let go when it ends" in {
      val service = Counting("slot at once")
      val slot    = Slot(service, Lifetime.Suite, onFirstRead = false, "read it inside a test")

      slot.begin()
      service.starts.get shouldBe 1
      slot.read() shouldBe 1
      slot.end()

      service.stops.get shouldBe 1
    }

    "refuse to be read before the suite began" in {
      val slot = Slot(Counting("slot too early"), Lifetime.Suite, onFirstRead = false, "read it inside a test")

      val failure = the[IllegalStateException] thrownBy slot.read()

      failure.getMessage shouldBe "slot too early is read before the suite started it; read it inside a test"
    }
  }

  "A service that starts when it is first read" should {

    "start nothing when no test reads it" in {
      val service = Counting("slot unread")
      val slot    = Slot(service, Lifetime.Suite, onFirstRead = true, "read it inside a test")

      slot.begin()
      slot.end()

      service.starts.get shouldBe 0
    }

    "start once however many tests read it at the same moment, and stop when the suite ends" in {
      val service            = Counting("slot read by many")
      val slot               = Slot(service, Lifetime.Suite, onFirstRead = true, "read it inside a test")
      val pool               = Executors.newFixedThreadPool(8)
      given ExecutionContext = ExecutionContext.fromExecutor(pool)

      slot.begin()
      val read =
        try Await.result(Future.sequence(List.fill(8)(Future(slot.read()))), 30.seconds)
        finally pool.shutdown()
      slot.end()

      read.distinct shouldBe List(1)
      service.starts.get shouldBe 1
      service.stops.get shouldBe 1
    }

    "fail the read, not the suite, when it cannot start" in {
      val broken = Service[Int]("slot broken", "slot broken")(throw IllegalStateException("pull timed out"))
      val slot   = Slot(broken, Lifetime.Suite, onFirstRead = true, "read it inside a test")

      noException should be thrownBy slot.begin()
      val failure = the[ServiceUnavailable] thrownBy slot.read()
      slot.end()

      failure.getMessage shouldBe "slot broken is unavailable: pull timed out"
    }

    "refuse to be read before the suite began and after it ended" in {
      val service = Counting("slot outside")
      val slot    = Slot(service, Lifetime.Suite, onFirstRead = true, "read it inside a test")

      an[IllegalStateException] should be thrownBy slot.read()
      slot.begin()
      slot.end()
      an[IllegalStateException] should be thrownBy slot.read()
      service.starts.get shouldBe 0
    }
  }

object SlotSpec:

  final class Counting(val name: String) extends Service[Int]:
    val starts = AtomicInteger(0)
    val stops  = AtomicInteger(0)

    def start(): Running[Int] = Running(starts.incrementAndGet())(stops.incrementAndGet(): Unit)
