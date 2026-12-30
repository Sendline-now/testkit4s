package testkit4s.it

import java.io.{ByteArrayOutputStream, PrintStream}

import org.scalatest.wordspec.AnyWordSpec
import org.scalatest.matchers.should.Matchers

import testkit4s.{Lifetime, Services}
import testkit4s.testcontainers.{ContainerService, Valkey, ValkeyContainer}

final class ContainerLifeItSpec extends AnyWordSpec, Matchers:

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
