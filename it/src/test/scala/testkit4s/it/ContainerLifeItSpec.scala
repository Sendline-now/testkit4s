package testkit4s.it

import java.io.{ByteArrayOutputStream, PrintStream}

import scala.concurrent.duration.*
import scala.util.{Failure, Success, Try}
import scala.concurrent.{Await, Future, Promise}

import org.scalatest.wordspec.AnyWordSpec
import org.scalatest.matchers.should.Matchers

import testkit4s.{Lease, Lifetime, Services}
import testkit4s.testcontainers.{ContainerService, ContainerSpec, Readiness, Valkey, ValkeyContainer}

final class ContainerLifeItSpec extends AnyWordSpec, Matchers:

  import ContainerLifeItSpec.*

  "A container that died after it had started" should {

    "be replaced by a new one for the next suite that asks, and say on the error stream how it ended" in {
      val service = ContainerService("mortal valkey", ValkeyContainer.default.spec) { container =>
        (container.id, Valkey(container.host, container.port(ValkeyContainer.port)))
      }
      val said    = ByteArrayOutputStream()
      val first   = Services.acquire(service, Lifetime.Suite)

      Probes.kill(first.value._1)
      val second = Console.withErr(PrintStream(said))(Services.acquire(service, Lifetime.Suite))

      try
        second.value._1 should not be first.value._1
        Probes.ping(second.value._2) shouldBe "+PONG"
        Probes.runningContainers("mortal valkey") shouldBe 1
        said.toString should startWith(
          s"testkit4s: mortal valkey stopped by itself during the run: ${ValkeyContainer.image} exited with code 137\nThe container's last lines:\n"
        )
      finally
        first.close()
        second.close()
      Probes.runningContainers("mortal valkey") shouldBe 0
    }
  }

  "A start that is interrupted" should {

    "end with the interrupt, remove its container and its readiness thread, and start anew for the next suite" in {
      val spec    = ContainerSpec(ValkeyContainer.image, ports = List(6379), readiness = Readiness.LogLine(".*no such line.*"), startupTimeout = 1.minute)
      val service = ContainerService("never ready", spec)(_ => ())

      for _ <- 1 to 2 do
        val asked = inThread(Services.acquire(service, Lifetime.Suite))
        Probes.eventually(Probes.runningContainers("never ready") shouldBe 1)
        Thread.sleep(500)

        asked.thread.interrupt()

        Await.result(asked.outcome, 20.seconds).failed.get shouldBe an[InterruptedException]
        Probes.runningContainers("never ready") shouldBe 0
        Probes.eventually(Probes.threads("testkit4s-readiness") shouldBe 0)
        Services.running should not contain service.key
    }
  }

object ContainerLifeItSpec:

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
