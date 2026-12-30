package testkit4s

import java.util.concurrent.Executors
import java.util.concurrent.atomic.{AtomicBoolean, AtomicInteger}

import scala.concurrent.duration.*
import scala.concurrent.{Await, ExecutionContext, Future}

import org.scalatest.wordspec.AnyWordSpec
import org.scalatest.matchers.should.Matchers

import testkit4s.internal.Registry

final class RegistryLifeSpec extends AnyWordSpec, Matchers:

  import RegistrySpec.*
  import RegistryLifeSpec.*

  "A service that died after it had started" should {

    "be stopped and started again for the next suite that asks, not handed over dead" in {
      val registry = Registry(NoExit)
      val service  = Mortal("mongo")

      val first  = registry.acquire(service, Lifetime.Run)
      service.die()
      val second = registry.acquire(service, Lifetime.Run)

      first.value shouldBe 1
      second.value shouldBe 2
      service.stops.get shouldBe 1
      registry.holders(service.key) shouldBe 2
    }

    "be started once when many suites find it dead at the same moment" in {
      val registry           = Registry(NoExit)
      val service            = Mortal("mongo", startTakes = 50.millis)
      val pool               = Executors.newFixedThreadPool(8)
      given ExecutionContext = ExecutionContext.fromExecutor(pool)

      registry.acquire(service, Lifetime.Run).close()
      service.die()
      val leases =
        try Await.result(Future.sequence(List.fill(8)(Future(registry.acquire(service, Lifetime.Suite)))), 10.seconds)
        finally pool.shutdown()

      leases.map(_.value).distinct shouldBe List(2)
      service.starts.get shouldBe 2
    }

    "be found dead through a service that is mapped from it" in {
      val registry = Registry(NoExit)
      val service  = Mortal("mongo")

      registry.acquire(service.map(_.toString), Lifetime.Run).close()
      service.die()

      registry.acquire(service.map(_.toString), Lifetime.Run).value shouldBe "2"
    }

    "fail the suite with the reason when it cannot be started again, and be remembered as failed" in {
      val registry = Registry(NoExit)
      val service  = Mortal("mongo", startsAtMost = 1)

      registry.acquire(service, Lifetime.Run).close()
      service.die()
      val failure = the[ServiceUnavailable] thrownBy registry.acquire(service, Lifetime.Run)

      failure.getMessage shouldBe "mongo is unavailable: no second start"
      (the[ServiceUnavailable] thrownBy registry.acquire(service, Lifetime.Run)).reason should startWith("it failed to start earlier in this run: ")
    }
  }

object RegistryLifeSpec:

  final class Mortal(val name: String, startTakes: FiniteDuration = Duration.Zero, startsAtMost: Int = Int.MaxValue) extends Service[Int]:
    val starts = AtomicInteger(0)
    val stops  = AtomicInteger(0)

    @volatile private var current = AtomicBoolean(true)

    def die(): Unit = current.set(false)

    def start(): Running[Int] =
      Thread.sleep(startTakes.toMillis)
      if starts.get >= startsAtMost
      then throw IllegalStateException("no second start")
      val breathing = AtomicBoolean(true)
      current = breathing
      val started   = starts.incrementAndGet()
      new Running[Int]:
        val value: Int              = started
        def stop(): Unit            = stops.incrementAndGet(): Unit
        override def alive: Boolean = breathing.get
