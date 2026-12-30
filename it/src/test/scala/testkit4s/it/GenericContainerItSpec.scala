package testkit4s.it

import scala.concurrent.duration.*

import org.scalatest.wordspec.AnyWordSpec
import org.scalatest.matchers.should.Matchers

import testkit4s.{Lifetime, Services, ServiceUnavailable}
import testkit4s.testcontainers.{ContainerService, ContainerSpec, Readiness, Valkey, ValkeyContainer}

final class GenericContainerItSpec extends AnyWordSpec, Matchers:

  "A container described by hand" should {

    "wait until a command inside it succeeds, and hand over what prepare reads from it" in {
      val spec    = ContainerSpec(ValkeyContainer.image, ports = List(6379), readiness = Readiness.Command("valkey-cli ping | grep -q PONG"))
      val service = ContainerService("valkey by hand", spec) { container =>
        val version = container.exec("valkey-server", "--version")
        version.succeeded shouldBe true
        (Valkey(container.host, container.port(6379)), version.stdout)
      }

      val lease = Services.acquire(service, Lifetime.Suite)
      try
        Probes.ping(lease.value._1) shouldBe "+PONG"
        lease.value._2 should include("Valkey")
      finally lease.close()

      Services.running should not contain service.key
    }

    "start a Postgres once its log says twice that it is ready, and say what it logged when it exits without a password" in {
      val spec     = ContainerSpec("postgres:18-alpine", ports = List(5432), readiness = Readiness.LogLine("database system is ready to accept connections", times = 2))
      val postgres = ContainerService("orders-db", spec.withEnv("POSTGRES_PASSWORD" -> "orders")) { container =>
        s"jdbc:postgresql://${container.host}:${container.port(5432)}/postgres"
      }

      val lease = Services.acquire(postgres, Lifetime.Suite)
      try lease.value should startWith("jdbc:postgresql://")
      finally lease.close()

      val failure = the[ServiceUnavailable] thrownBy Services.acquire(ContainerService("orders-db", spec)(_ => ()), Lifetime.Suite)

      failure.getMessage should startWith("orders-db is unavailable: postgres:18-alpine did not start: ")
      failure.getMessage should include("exited with code 1")
      failure.getMessage should include("\nThe container's last lines:\n  Error: Database is uninitialized and superuser password is not specified.")
    }

    "take a pattern as a part of a line, also one that was written to match the whole line, and count the lines it asks for" in {
      def valkey(name: String, readiness: Readiness) =
        ContainerService(name, ContainerSpec(ValkeyContainer.image, ports = List(6379), readiness = readiness, startupTimeout = 5.seconds))(_.port(6379))

      valkey("part of a line", Readiness.LogLine("Ready to accept")).acquire(Lifetime.Suite).close()
      valkey("whole line", Readiness.LogLine("(?s).*Ready to accept connections.*")).acquire(Lifetime.Suite).close()
      valkey("one of two", Readiness.LogLine("Ready to accept connections tcp|no such line")).acquire(Lifetime.Suite).close()
      val failure = the[ServiceUnavailable] thrownBy valkey("twice", Readiness.LogLine("Ready to accept connections tcp", times = 2)).acquire(Lifetime.Suite)

      failure.getMessage should startWith(
        s"twice is unavailable: ${ValkeyContainer.image} did not start: fewer than 2 lines of its log matched 'Ready to accept connections tcp' within 5 seconds\n"
      )
    }
  }
