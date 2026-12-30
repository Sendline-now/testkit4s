package testkit4s

import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.{CountDownLatch, TimeUnit}

import scala.util.{Failure, Success, Try}
import scala.concurrent.duration.*
import scala.concurrent.{Await, ExecutionContext, Future, Promise}

import org.scalatest.wordspec.AnyWordSpec
import org.scalatest.matchers.should.Matchers

import testkit4s.internal.Registry

final class RegistryCancellationSpec extends AnyWordSpec, Matchers:

  import RegistrySpec.*
  import RegistryCancellationSpec.*

  "A start that is interrupted" should {

    "let go of its holder and not be remembered as a failure, so the next request starts the service" in {
      val registry = Registry(NoExit)
      val attempts = AtomicInteger(0)
      val service  = Service("mongo", "mongo") {
        if attempts.incrementAndGet() == 1
        then throw InterruptedException("the suite was canceled")
        else Running(attempts.get)(())
      }

      an[InterruptedException] should be thrownBy registry.acquire(service, Lifetime.Suite)
      Thread.interrupted(): Unit

      registry.holders(service.key) shouldBe 0
      registry.acquire(service, Lifetime.Suite).value shouldBe 2
    }

    "be told from a failure when Testcontainers reports the interrupt inside its own exceptions" in {
      val registry = Registry(NoExit)
      val attempts = AtomicInteger(0)
      val service  = Service("mongo", "mongo") {
        if attempts.incrementAndGet() == 1
        then throw RuntimeException("Container startup failed for image mongo:8.2", RuntimeException("Could not create/start container", InterruptedException()))
        else Running(attempts.get)(())
      }

      an[InterruptedException] should be thrownBy registry.acquire(service, Lifetime.Suite)
      Thread.interrupted(): Unit

      registry.holders(service.key) shouldBe 0
      registry.acquire(service, Lifetime.Suite).value shouldBe 2
    }

    "hand the start over to a suite that was waiting for it" in {
      val registry = Registry(NoExit)
      val entered  = CountDownLatch(1)
      val attempts = AtomicInteger(0)
      val service  = Service("mongo", "mongo") {
        if attempts.incrementAndGet() == 1
        then
          entered.countDown()
          CountDownLatch(1).await()
        Running(attempts.get)(())
      }
      val first    = inThread(registry.acquire(service, Lifetime.Suite))
      entered.await(10, TimeUnit.SECONDS) shouldBe true
      val second   = inThread(registry.acquire(service, Lifetime.Suite))
      eventually(registry.holders(service.key) shouldBe 2)

      first.thread.interrupt()

      Await.result(first.outcome, 5.seconds).failed.get shouldBe an[InterruptedException]
      Await.result(second.outcome, 5.seconds).get.value shouldBe 2
      registry.holders(service.key) shouldBe 1
    }
  }

  "A start that ends with an error that is not an exception" should {

    "let go of its holder and be tried again, as when a class of the service cannot be linked" in {
      val registry = Registry(NoExit)
      val attempts = AtomicInteger(0)
      val service  = Service("mongo", "mongo") {
        if attempts.incrementAndGet() == 1
        then throw NoClassDefFoundError("org/testcontainers/containers/GenericContainer")
        else Running(attempts.get)(())
      }

      a[NoClassDefFoundError] should be thrownBy registry.acquire(service, Lifetime.Suite)

      registry.holders(service.key) shouldBe 0
      registry.acquire(service, Lifetime.Suite).value shouldBe 2
    }
  }

  "A suite that waits for a service another suite is starting" should {

    "stop waiting when its thread is interrupted, and leave the start to the suite that began it" in {
      val registry = Registry(NoExit)
      val entered  = CountDownLatch(1)
      val release  = CountDownLatch(1)
      val slow     = Service("slow", "slow") {
        entered.countDown()
        awaitUninterrupted(release)
        Running("up")(())
      }
      val starter  = inThread(registry.acquire(slow, Lifetime.Suite))
      entered.await(10, TimeUnit.SECONDS) shouldBe true
      val waiter   = inThread(registry.acquire(slow, Lifetime.Suite))
      eventually(registry.holders(slow.key) shouldBe 2)

      try
        waiter.thread.interrupt()

        Await.result(waiter.outcome, 5.seconds).failed.get shouldBe an[InterruptedException]
        registry.holders(slow.key) shouldBe 1
      finally release.countDown()
      Await.result(starter.outcome, 10.seconds).get.value shouldBe "up"
    }
  }

  "A registry at the end of the JVM" should {

    "stop a suite service that is still held, not only the services kept for the run" in {
      val exit     = RecordingExit()
      val registry = Registry(exit)
      val service  = Counting("valkey")

      registry.acquire(service, Lifetime.Suite): Unit
      exit.run()

      service.stops.get shouldBe 1
    }

    "start nothing once it has stopped its services, because nothing would stop that again" in {
      val exit     = RecordingExit()
      val registry = Registry(exit)
      val late     = Counting("clickhouse")

      registry.acquire(Counting("mongo"), Lifetime.Run).close()
      exit.run()
      val failure = the[ServiceUnavailable] thrownBy registry.acquire(late, Lifetime.Run)

      failure.getMessage shouldBe "clickhouse is unavailable: the JVM is exiting, and nothing would stop a service that starts now"
      late.starts.get shouldBe 0
    }

    "not wait for a service that is still starting; it interrupts the start and the starting suite learns why" in {
      val exit     = RecordingExit()
      val registry = Registry(exit)
      val entered  = CountDownLatch(1)
      val slow     = Service[String]("slow", "slow") {
        entered.countDown()
        CountDownLatch(1).await()
        Running("up")(())
      }
      val starter  = inThread(registry.acquire(slow, Lifetime.Run))
      entered.await(10, TimeUnit.SECONDS) shouldBe true

      val stopped = Future(exit.run())(using ExecutionContext.global)

      Try(Await.result(stopped, 5.seconds)).isSuccess shouldBe true
      Await.result(starter.outcome, 5.seconds).failed.get.getMessage shouldBe "slow is unavailable: it was stopped while it was starting"
      registry.running shouldBe empty
    }

    "stop a service whose start ignored the interrupt, as soon as that start returns" in {
      val exit     = RecordingExit()
      val registry = Registry(exit, patience = 100.millis)
      val entered  = CountDownLatch(1)
      val release  = CountDownLatch(1)
      val stops    = AtomicInteger(0)
      val deaf     = Service[String]("deaf", "deaf") {
        entered.countDown()
        awaitUninterrupted(release)
        Running("up")(stops.incrementAndGet(): Unit)
      }
      val starter  = inThread(registry.acquire(deaf, Lifetime.Run))
      entered.await(10, TimeUnit.SECONDS) shouldBe true

      exit.run()
      stops.get shouldBe 0
      release.countDown()

      Await.result(starter.outcome, 5.seconds).failed.get shouldBe a[ServiceUnavailable]
      stops.get shouldBe 1
    }
  }

object RegistryCancellationSpec:

  final case class Asked(thread: Thread, outcome: Future[Try[Lease[Any]]])

  def inThread(acquire: => Lease[Any]): Asked =
    val outcome = Promise[Try[Lease[Any]]]()
    val thread  = Thread { () =>
      val result =
        try Success(acquire)
        catch case failure: Throwable => Failure(failure)
      outcome.success(result): Unit
    }
    thread.setDaemon(true)
    thread.start()
    Asked(thread, outcome.future)

  def awaitUninterrupted(latch: CountDownLatch): Unit =
    var interrupted = false
    var done        = false
    while !done do
      try done = latch.await(30, TimeUnit.SECONDS) || true
      catch case _: InterruptedException => interrupted = true
    if interrupted
    then Thread.currentThread.interrupt()

  def eventually(check: => Any): Unit =
    val deadline = 5.seconds.fromNow
    var passed   = false
    while !passed do
      try
        check: Unit
        passed = true
      catch
        case failure: Throwable =>
          if deadline.isOverdue()
          then throw failure
          Thread.sleep(10)
