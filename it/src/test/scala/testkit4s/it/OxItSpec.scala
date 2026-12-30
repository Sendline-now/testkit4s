package testkit4s.it

import java.util.concurrent.{CyclicBarrier, TimeUnit}

import ox.{par, supervised}
import org.scalatest.wordspec.AnyWordSpec
import org.scalatest.matchers.should.Matchers

import testkit4s.Lifetime
import testkit4s.runtime.ox.scoped
import testkit4s.testcontainers.{ContainerService, Valkey, ValkeyContainer}

final class OxItSpec extends AnyWordSpec, Matchers:

  private val own = ContainerService("ox valkey", ValkeyContainer.default.spec)(container => Valkey(container.host, container.port(ValkeyContainer.port)))

  "An ox scope" should {

    "hand over a running Valkey and keep it for the run" in {
      supervised(Probes.ping(ValkeyContainer.default.scoped())) shouldBe "+PONG"
      Probes.runningContainers("valkey") should be > 0
    }

    "share one container with a scope that runs beside it, and remove it when both have ended" in {
      val bothHold = CyclicBarrier(2)

      def scope(): (String, Int) =
        supervised {
          val valkey = own.scoped(Lifetime.Suite)
          bothHold.await(2, TimeUnit.MINUTES): Unit
          (Probes.ping(valkey), Probes.runningContainers("ox valkey"))
        }

      par(scope(), scope()) shouldBe ((("+PONG", 1), ("+PONG", 1)))
      Probes.runningContainers("ox valkey") shouldBe 0
    }

    "remove a suite-lifetime container when the scope fails" in {
      an[IllegalStateException] should be thrownBy supervised {
        Probes.ping(own.scoped(Lifetime.Suite)) shouldBe "+PONG"
        throw IllegalStateException("test failed")
      }
      Probes.runningContainers("ox valkey") shouldBe 0
    }
  }
