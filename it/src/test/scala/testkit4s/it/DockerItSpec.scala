package testkit4s.it

import org.scalatest.wordspec.AnyWordSpec
import org.scalatest.matchers.should.Matchers

import testkit4s.{Lifetime, Services, ServiceUnavailable}
import testkit4s.testcontainers.ValkeyContainer

final class DockerItSpec extends AnyWordSpec, Matchers:

  "A run in which Docker answers but Testcontainers cannot prepare it" should {

    "say what Testcontainers could not do, and not that Docker is unreachable" in {
      val said = Probes.inAnotherJvm("testkit4s.it.AcquiresValkey", "TESTCONTAINERS_RYUK_CONTAINER_IMAGE" -> "sendline/testkit4s-no-such-image:0")

      said should include("valkey is unavailable: Testcontainers could not use Docker: Status 404: ")
      said should include("sendline/testkit4s-no-such-image")
      said should not include "Docker is not reachable"
    }
  }

object AcquiresValkey:

  def main(arguments: Array[String]): Unit =
    try println(Services.acquire(ValkeyContainer.default, Lifetime.Suite).value)
    catch case unavailable: ServiceUnavailable => println(unavailable.getMessage)
