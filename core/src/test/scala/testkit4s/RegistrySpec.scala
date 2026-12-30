package testkit4s

import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.{CountDownLatch, Executors, TimeUnit}

import scala.concurrent.duration.*
import scala.collection.mutable.ListBuffer
import scala.concurrent.{Await, ExecutionContext, Future}

import org.scalatest.wordspec.AnyWordSpec
import org.scalatest.matchers.should.Matchers

import testkit4s.internal.Registry

final class RegistrySpec extends AnyWordSpec, Matchers:

  import RegistrySpec.*

  "A registry" should {

    "start a service once however many holders ask for it" in {
      val registry = Registry(NoExit)
      val service  = Counting("mongo")

      val leases = List.fill(3)(registry.acquire(service, Lifetime.Suite))

      leases.map(_.value) shouldBe List(1, 1, 1)
      service.starts.get shouldBe 1
      registry.holders(service.key) shouldBe 3
    }

    "stop a suite service when its last holder lets go, and start it afresh for the next one" in {
      val registry = Registry(NoExit)
      val service  = Counting("valkey")

      val first  = registry.acquire(service, Lifetime.Suite)
      val second = registry.acquire(service, Lifetime.Suite)
      first.close()
      service.stops.get shouldBe 0
      second.close()
      service.stops.get shouldBe 1
      registry.running shouldBe empty

      registry.acquire(service, Lifetime.Suite).value shouldBe 2
    }

    "keep a run service after every holder lets go, and stop it at exit" in {
      val exit     = RecordingExit()
      val registry = Registry(exit)
      val service  = Counting("clickhouse")

      registry.acquire(service, Lifetime.Run).close()
      registry.acquire(service, Lifetime.Run).close()

      service.starts.get shouldBe 1
      service.stops.get shouldBe 0
      exit.actions should have size 1

      exit.run()
      service.stops.get shouldBe 1
      registry.running shouldBe empty
    }

    "keep a service for the run once any holder asked for the run, whatever the others asked" in {
      val registry = Registry(NoExit)
      val service  = Counting("mongo")

      val suite = registry.acquire(service, Lifetime.Suite)
      registry.acquire(service, Lifetime.Run).close()
      suite.close()

      service.stops.get shouldBe 0
      registry.running shouldBe Set(service.key)
    }

    "start a service once when many threads ask for it at the same moment" in {
      val registry = Registry(NoExit)
      val service  = Counting("mongo", startTakes = 50.millis)
      val pool     = Executors.newFixedThreadPool(16)

      given ExecutionContext = ExecutionContext.fromExecutor(pool)

      try
        val leases = Await.result(Future.sequence(List.fill(16)(Future(registry.acquire(service, Lifetime.Suite)))), 10.seconds)
        service.starts.get shouldBe 1
        leases.map(_.value).toSet shouldBe Set(1)
      finally pool.shutdownNow(): Unit
    }

    "start a second service while the first one is still starting" in {
      val registry = Registry(NoExit)
      val release  = CountDownLatch(1)
      val slow     = Service("slow", "slow")(Running { release.await(10, TimeUnit.SECONDS); "slow" }(()))
      val pool     = Executors.newSingleThreadExecutor()

      given ExecutionContext = ExecutionContext.fromExecutor(pool)

      try
        val pending = Future(registry.acquire(slow, Lifetime.Suite))
        registry.acquire(Counting("fast"), Lifetime.Suite).value shouldBe 1
        pending.isCompleted shouldBe false
        release.countDown()
        Await.result(pending, 10.seconds).value shouldBe "slow"
      finally pool.shutdownNow(): Unit
    }

    "fail with the service's name and the reason when it cannot start, rather than skip" in {
      val registry = Registry(NoExit)
      val broken   = Service[Int]("mongo", "mongo")(throw IllegalStateException("Could not find a valid Docker environment"))

      val failure = the[ServiceUnavailable] thrownBy registry.acquire(broken, Lifetime.Run)

      failure.service shouldBe "mongo"
      failure.getMessage shouldBe "mongo is unavailable: Could not find a valid Docker environment"
      failure.getCause shouldBe a[IllegalStateException]
      registry.holders(broken.key) shouldBe 0
    }

    "remember a start that failed, and fail the next request at once with the first reason" in {
      val registry = Registry(NoExit)
      val attempts = AtomicInteger(0)
      val broken   = Service[Int]("mongo", "mongo") {
        attempts.incrementAndGet(): Unit
        throw IllegalStateException("pull timed out")
      }

      val first  = the[ServiceUnavailable] thrownBy registry.acquire(broken, Lifetime.Suite)
      val second = the[ServiceUnavailable] thrownBy registry.acquire(broken, Lifetime.Run)

      first.getMessage shouldBe "mongo is unavailable: pull timed out"
      second.getMessage shouldBe "mongo is unavailable: it failed to start earlier in this run: pull timed out"
      second.getCause shouldBe first.getCause
      attempts.get shouldBe 1
      registry.holders(broken.key) shouldBe 0
      registry.running shouldBe empty
    }

    "start a service once when many threads ask for it and it cannot start" in {
      val registry           = Registry(NoExit)
      val attempts           = AtomicInteger(0)
      val broken             = Service[Int]("mongo", "mongo") {
        attempts.incrementAndGet(): Unit
        Thread.sleep(100)
        throw IllegalStateException("pull timed out")
      }
      val pool               = Executors.newFixedThreadPool(8)
      given ExecutionContext = ExecutionContext.fromExecutor(pool)

      val outcomes =
        try Await.result(Future.sequence(List.fill(8)(Future(registry.acquire(broken, Lifetime.Run)).failed)), 30.seconds)
        finally pool.shutdown()

      attempts.get shouldBe 1
      outcomes.map(_.getMessage).distinct.sorted shouldBe List(
        "mongo is unavailable: it failed to start earlier in this run: pull timed out",
        "mongo is unavailable: pull timed out",
      )
    }

    "forget a failed start when every service is stopped" in {
      val registry = Registry(NoExit)
      val attempts = AtomicInteger(0)
      val flaky    = Service("mongo", "mongo") {
        if attempts.incrementAndGet() == 1
        then throw IllegalStateException("pull timed out")
        else Running(attempts.get)(())
      }

      a[ServiceUnavailable] should be thrownBy registry.acquire(flaky, Lifetime.Suite)
      registry.stopAll()

      registry.acquire(flaky, Lifetime.Suite).value shouldBe 2
    }

    "share one container between a service and what is mapped from it" in {
      val registry = Registry(NoExit)
      val service  = Counting("mongo")

      val raw = registry.acquire(service, Lifetime.Suite)
      val uri = registry.acquire(service.map(count => s"mongodb://localhost/$count"), Lifetime.Suite)

      uri.value shouldBe "mongodb://localhost/1"
      service.starts.get shouldBe 1
      raw.close()
      uri.close()
      service.stops.get shouldBe 1
    }

    "let go of the service when what is mapped from it fails" in {
      val registry = Registry(NoExit)
      val service  = Counting("mongo")

      an[IllegalArgumentException] should be thrownBy registry.acquire(service.map(_ => throw IllegalArgumentException("no")), Lifetime.Suite)

      registry.holders(service.key) shouldBe 0
      service.stops.get shouldBe 1
    }

    "close a lease once however many times it is closed" in {
      val registry = Registry(NoExit)
      val service  = Counting("mongo")

      val first = registry.acquire(service, Lifetime.Suite)
      registry.acquire(service, Lifetime.Suite): Unit
      first.close()
      first.close()

      first.isClosed shouldBe true
      registry.holders(service.key) shouldBe 1
      service.stops.get shouldBe 0
    }

    "stop every service in the reverse order of starting, and report every stop that failed" in {
      val registry                              = Registry(NoExit)
      val stopped                               = ListBuffer.empty[String]
      def service(name: String, fails: Boolean) =
        Service(name, name)(Running(name) {
          stopped += name
          if fails
          then throw IllegalStateException(s"$name would not stop")
        })

      List(service("first", fails = true), service("second", fails = false), service("third", fails = true)).foreach(registry.acquire(_, Lifetime.Run))

      val failure = the[IllegalStateException] thrownBy registry.stopAll()

      stopped.toList shouldBe List("third", "second", "first")
      failure.getMessage shouldBe "third would not stop"
      failure.getSuppressed.map(_.getMessage).toList shouldBe List("first would not stop")
      registry.running shouldBe empty
    }
  }

  "An external service" should {

    "use the address from the environment and start nothing" in {
      val registry = Registry(NoExit)
      val service  = Counting("mongo").map(_.toString).orExternal("MONGO_URI", Environment.of("MONGO_URI" -> "mongodb://ci:27017"))(identity)

      val lease = registry.acquire(service, Lifetime.Run)

      lease.value shouldBe "mongodb://ci:27017"
      registry.running shouldBe empty
      lease.close()
    }

    "read the address without the blanks and the line end that a file or a CI secret leaves around it" in {
      val registry = Registry(NoExit)
      val service  = Counting("clickhouse").orExternal("CLICKHOUSE_PORT", Environment.of("CLICKHOUSE_PORT" -> " 9000\n"))(_.toInt)

      registry.acquire(service, Lifetime.Run).value shouldBe 9000
    }

    "start the container when the variable is unset or blank" in {
      val registry = Registry(NoExit)
      val counting = Counting("mongo")
      val service  = counting.map(_.toString).orExternal("MONGO_URI", Environment.of("MONGO_URI" -> "  "))(identity)

      registry.acquire(service, Lifetime.Suite).value shouldBe "1"
      counting.starts.get shouldBe 1
    }

    "name the variable when its value cannot be read" in {
      val registry = Registry(NoExit)
      val service  = Counting("clickhouse").orExternal("CLICKHOUSE_PORT", Environment.of("CLICKHOUSE_PORT" -> "nine"))(_.toInt)

      val failure = the[ServiceUnavailable] thrownBy registry.acquire(service, Lifetime.Run)

      failure.getMessage should startWith("clickhouse is unavailable: CLICKHOUSE_PORT does not name a usable clickhouse")
    }

    "suggest the variable when the container cannot start" in {
      val registry = Registry(NoExit)
      val broken   = Service[String]("valkey", "valkey")(throw IllegalStateException("Could not find a valid Docker environment"))
      val service  = broken.orExternal("VALKEY_URI", Environment.of())(identity)

      val failure = the[ServiceUnavailable] thrownBy registry.acquire(service, Lifetime.Run)

      failure.getMessage shouldBe "valkey is unavailable: Could not find a valid Docker environment\nOr set VALKEY_URI to use one that is already running."
    }

    "put the variable right under the reason, above what the container logged" in {
      val registry = Registry(NoExit)
      val broken   = Service[String]("valkey", "valkey") {
        throw ServiceUnavailable("valkey", "valkey:8 did not start: Timed out\nThe container's last lines:\n  Loading\n  Still loading")
      }
      val service  = broken.orExternal("VALKEY_URI", Environment.of())(identity)

      val failure = the[ServiceUnavailable] thrownBy registry.acquire(service, Lifetime.Run)

      failure.reason shouldBe
        "valkey:8 did not start: Timed out\nOr set VALKEY_URI to use one that is already running.\nThe container's last lines:\n  Loading\n  Still loading"
    }

    "keep what the container failed with as the cause, not the same sentence a second time" in {
      val registry = Registry(NoExit)
      val broken   = Service[String]("valkey", "valkey")(throw IllegalStateException("Could not find a valid Docker environment"))
      val service  = broken.orExternal("VALKEY_URI", Environment.of())(identity)

      val failure = the[ServiceUnavailable] thrownBy registry.acquire(service, Lifetime.Run)

      failure.getCause shouldBe an[IllegalStateException]
      failure.getCause.getMessage shouldBe "Could not find a valid Docker environment"
    }
  }

object RegistrySpec:

  object NoExit extends Registry.Exit:
    def watch(registry: Registry): Registry.Exit.Watch = () => ()

  final class RecordingExit extends Registry.Exit:
    val actions  = ListBuffer.empty[() => Unit]
    var canceled = 0

    def watch(registry: Registry): Registry.Exit.Watch =
      actions += (() => registry.shutdown()): Unit
      () => canceled += 1

    def run(): Unit = actions.foreach(_())

  final class Counting(val name: String, startTakes: FiniteDuration = Duration.Zero) extends Service[Int]:
    val starts = AtomicInteger(0)
    val stops  = AtomicInteger(0)

    def start(): Running[Int] =
      Thread.sleep(startTakes.toMillis)
      Running(starts.incrementAndGet())(stops.incrementAndGet(): Unit)
