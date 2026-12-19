package testkit4s.it

import org.scalatest.wordspec.AnyWordSpec
import org.scalatest.matchers.should.Matchers

import testkit4s.{Environment, Services}
import testkit4s.framework.scalatest.ServiceSuite
import testkit4s.testcontainers.{Valkey, ValkeyContainer}

final class ExternalItSpec extends AnyWordSpec, Matchers, ServiceSuite:

  private val running = service(ValkeyContainer.default)

  "A service with an address in the environment" should {

    "use the Valkey at that address and start no container of its own" in {
      val unpullable = ValkeyContainer.default.withImage("sendline/testkit4s-no-such-image:0")
      val external   = unpullable.orExternal("CACHE_URI", Environment.of("CACHE_URI" -> running().uri))(Valkey.fromUri)

      val lease = external.acquire()
      try Probes.ping(lease.value) shouldBe "+PONG"
      finally lease.close()

      Services.running should not contain unpullable.key
      Probes.runningContainers("valkey") shouldBe 1
    }
  }
