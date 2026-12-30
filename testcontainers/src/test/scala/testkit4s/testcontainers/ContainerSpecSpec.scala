package testkit4s.testcontainers

import scala.concurrent.duration.*

import org.scalatest.wordspec.AnyWordSpec
import org.scalatest.matchers.should.Matchers

import testkit4s.testcontainers.internal.Containers

import scala.jdk.CollectionConverters.given

final class ContainerSpecSpec extends AnyWordSpec, Matchers:

  "A container" should {

    "carry the ports, environment, command and a label naming its service" in {
      val spec = ContainerSpec("nginx:1.29").withPorts(80, 443).withEnv("MODE" -> "test").withCommand("nginx", "-g", "daemon off;")
      val box  = Containers.configured("web", spec)

      box.getExposedPorts.asScala.toList.map(_.intValue) shouldBe List(80, 443)
      box.getEnvMap.asScala.toMap shouldBe Map("MODE" -> "test")
      box.getCommandParts.toList shouldBe List("nginx", "-g", "daemon off;")
      box.getLabels.asScala.get("testkit4s.service") shouldBe Some("web")
    }

    "fail with the service's name and a way out when Testcontainers finds no Docker" in {
      val found   = IllegalStateException("Could not find a valid Docker environment. Please see logs and check configuration")
      val failure = the[testkit4s.ServiceUnavailable] thrownBy Containers.requireDocker("mongo", Some(found))

      failure.getMessage shouldBe "mongo is unavailable: Docker is not reachable; start it, or set DOCKER_HOST to the address it listens on"
      failure.getCause shouldBe found
      noException should be thrownBy Containers.requireDocker("mongo", None)
    }

    "say what went wrong when Docker is there and Testcontainers still cannot use it" in {
      val denied  = RuntimeException("Status 404: pull access denied for testcontainers/ryuk\n")
      val failure =
        the[testkit4s.ServiceUnavailable] thrownBy Containers.requireDocker("mongo", Some(RuntimeException("Can't get Docker image: RemoteDockerImage(ryuk)", denied)))

      failure.getMessage shouldBe "mongo is unavailable: Testcontainers could not use Docker: Status 404: pull access denied for testcontainers/ryuk"
    }

    "take what the suite sets on the Testcontainers container itself, after what the spec says" in {
      val box = Containers.configured("web", ContainerSpec("nginx:1.29").withEnv("MODE" -> "test"), _.withNetworkAliases("web").withEnv("MODE", "configured"))

      box.getNetworkAliases.asScala should contain("web")
      box.getEnvMap.asScala.toMap shouldBe Map("MODE" -> "configured")
    }

    "keep the image's own command when the spec names none" in {
      Containers.configured("web", ContainerSpec("nginx:1.29")).getCommandParts shouldBe empty
    }
  }

  "A container that did not start" should {

    "say what Testcontainers found, not the wrappers it reports it in" in {
      val found   = IllegalStateException("Timed out waiting for log output matching '.*ready.*'")
      val wrapped = RuntimeException(
        "Container startup failed for image mongo:8.2",
        RuntimeException("Retry limit hit with exception", RuntimeException("Could not create/start container", found))
      )

      Containers.reason("mongo:8.2", wrapped, None) shouldBe "mongo:8.2 did not start: Timed out waiting for log output matching '.*ready.*'"
    }

    "say why an image could not be pulled, without the line end Docker adds to its answer" in {
      val denied  = RuntimeException("Status 404: pull access denied for acme/orders\n")
      val wrapped = RuntimeException(
        "Container startup failed for image acme/orders:1",
        RuntimeException("Can't get Docker image: RemoteDockerImage(imageName=acme/orders:1)", denied)
      )

      Containers.reason("acme/orders:1", wrapped, None) shouldBe "acme/orders:1 did not start: Status 404: pull access denied for acme/orders"
    }

    "show the container's last lines, which Testcontainers only logs" in {
      val logs = (1 to 30).map(line => s"line $line").mkString("\n", "\n\n", "\n")

      val reason = Containers.reason("mongo:8.2", IllegalStateException("Container did not start correctly."), Some(logs))

      reason should startWith("mongo:8.2 did not start: Container did not start correctly.\nThe container's last lines:\n  line 11\n  line 12\n")
      reason should endWith("\n  line 30")
      reason.linesIterator.size shouldBe 22
    }

    "say so when the container logged nothing" in {
      Containers.reason("mongo:8.2", IllegalStateException("Container did not start correctly."), Some("\n")) shouldBe
        "mongo:8.2 did not start: Container did not start correctly.\nThe container logged nothing."
    }

    "fall back to the kind of failure when nothing in it has a message" in {
      Containers.reason("mongo:8.2", IllegalStateException(), None) shouldBe "mongo:8.2 did not start: java.lang.IllegalStateException"
    }

    "fall back to the innermost wrapper when every message is a wrapper" in {
      val wrapped = RuntimeException("Container startup failed for image mongo:8.2", RuntimeException("Could not create/start container"))

      Containers.reason("mongo:8.2", wrapped, None) shouldBe "mongo:8.2 did not start: Could not create/start container"
    }
  }

  "A ready-made service" should {

    "start mongo as a replica set only when asked, with the set's name on the command line" in {
      MongoContainer.default.spec.command shouldBe empty
      MongoContainer.singleNodeReplicaSet.spec.command shouldBe List("--replSet", "rs0", "--bind_ip_all")
      MongoContainer.default.name shouldBe "mongo"
      MongoContainer.singleNodeReplicaSet.name shouldBe "mongo replica set rs0"
    }

    "pass further arguments to mongod, after those of the replica set" in {
      val testCommands = List("--setParameter", "enableTestCommands=1")

      MongoContainer.default.withArguments(testCommands*).spec.command shouldBe testCommands
      MongoContainer.singleNodeReplicaSet.withArguments(testCommands*).spec.command shouldBe List("--replSet", "rs0", "--bind_ip_all") ++ testCommands
      MongoContainer.default.withArguments(testCommands*).key should not be MongoContainer.default.key
    }

    "share a container only between services described the same way" in {
      MongoContainer.default.key shouldBe MongoContainer().key
      MongoContainer.default.key should not be MongoContainer.singleNodeReplicaSet.key
      MongoContainer.default.key should not be MongoContainer.default.withImage("mongo:7.0").key
      ValkeyContainer.default.key should not be ValkeyContainer(startupTimeout = 5.minutes).key
    }

    "skip ClickHouse's user setup, so the default user connects from outside without a password" in {
      ClickHouseContainer.default.spec.env shouldBe Map("CLICKHOUSE_SKIP_USER_SETUP" -> "1")
      ClickHouseContainer.default.spec.readiness shouldBe Readiness.Http(8123, "/ping")
    }

    "let the image set up ClickHouse's user when the suite asks for a user or a password of its own" in {
      val secured = ClickHouseContainer.default.withCredentials("default", "test")

      secured.spec.env shouldBe Map("CLICKHOUSE_USER" -> "default", "CLICKHOUSE_PASSWORD" -> "test")
      ClickHouseContainer.default.withCredentials("reader", "").spec.env shouldBe Map("CLICKHOUSE_USER" -> "reader", "CLICKHOUSE_PASSWORD" -> "")
      secured.key should not be ClickHouseContainer.default.key
    }
  }

  "A Valkey address" should {

    "be read from a redis URI, with the default port when the URI names none" in {
      Valkey.fromUri("redis://localhost:16379") shouldBe Valkey("localhost", 16379)
      Valkey.fromUri("redis://cache.internal").port shouldBe 6379
      Valkey("localhost", 16379).uri shouldBe "redis://localhost:16379"
    }

    "keep the URI as it was given, with its password, its TLS scheme and its database" in {
      val secured = Valkey.fromUri("rediss://:s3cret@cache.internal:6380/2")

      secured.uri shouldBe "rediss://:s3cret@cache.internal:6380/2"
      (secured.host, secured.port) shouldBe (("cache.internal", 6380))
    }

    "refuse a URI that names no host" in {
      an[IllegalArgumentException] should be thrownBy Valkey.fromUri("localhost:6379")
    }
  }

  "A ClickHouse address" should {

    "be read from a native URI, with the standard HTTP port beside it" in {
      ClickHouse.fromUri("clickhouse://localhost:19000") shouldBe ClickHouse("localhost", 19000, 8123, "default", "")
      ClickHouse.fromUri("tcp://analytics.internal") shouldBe ClickHouse("analytics.internal", 9000, 8123, "default", "")
    }

    "be read from an HTTP URI, with the standard native port beside it" in {
      ClickHouse.fromUri("http://localhost:18123") shouldBe ClickHouse("localhost", 9000, 18123, "default", "")
      ClickHouse.fromUri("http://localhost:18123").httpUrl shouldBe "http://localhost:18123"
    }

    "take the user and the password from the URI when it names them" in {
      ClickHouse.fromUri("clickhouse://reader:s3cret@localhost:19000") shouldBe ClickHouse("localhost", 19000, 8123, "reader", "s3cret")
      ClickHouse.fromUri("clickhouse://reader@localhost") shouldBe ClickHouse("localhost", 9000, 8123, "reader", "")
    }

    "refuse a URI that names no host, or one that is neither a native nor an HTTP address" in {
      (the[IllegalArgumentException] thrownBy ClickHouse.fromUri("localhost:9000")).getMessage should include("localhost:9000")
      (the[IllegalArgumentException] thrownBy ClickHouse.fromUri("jdbc://localhost:9000")).getMessage shouldBe
        "jdbc://localhost:9000 is neither a clickhouse:// nor an http:// address"
    }
  }
