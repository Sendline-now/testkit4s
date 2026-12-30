package testkit4s.it

import org.scalatest.wordspec.AnyWordSpec
import org.scalatest.matchers.should.Matchers

import testkit4s.Lifetime
import testkit4s.framework.scalatest.ServiceSuite
import testkit4s.testcontainers.{ClickHouseContainer, MongoContainer, ValkeyContainer}

final class ReadyMadeItSpec extends AnyWordSpec, Matchers, ServiceSuite:

  private val plainMongo   = service(MongoContainer.default)
  private val testCommands = service(MongoContainer.default.withArguments("--setParameter", "enableTestCommands=1"), Lifetime.Suite)
  private val secured      = service(ClickHouseContainer.default.withCredentials("default", "test"), Lifetime.Suite)
  private val redis        = service(ValkeyContainer.default.withImage("redis:8.2.3-alpine"), Lifetime.Suite)

  "A ready-made service" should {

    "start mongod with the arguments the suite adds" in {
      Probes.enabledTestCommands(testCommands()) shouldBe true
      Probes.enabledTestCommands(plainMongo()) shouldBe false
    }

    "start a ClickHouse that asks for the password the suite chose, and hand that password over" in {
      secured().password shouldBe "test"
      Probes.selectOne(secured()) shouldBe "1"
      Probes.selectOne(secured().copy(password = "wrong")) should not be "1"
    }

    "start a Redis from its image, because Redis says that it is ready in the words of Valkey" in {
      Probes.ping(redis()) shouldBe "+PONG"
    }
  }
