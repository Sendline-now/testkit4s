package testkit4s.it

import scala.concurrent.duration.*

import org.scalatest.wordspec.AnyWordSpec
import org.scalatest.matchers.should.Matchers

import testkit4s.{Lifetime, Services}
import testkit4s.framework.scalatest.ServiceSuite
import testkit4s.testcontainers.{ClickHouseContainer, MongoContainer, ValkeyContainer}

final class ScalatestItSpec extends AnyWordSpec, Matchers, ServiceSuite:

  private val mongo      = service(MongoContainer.default)
  private val replicaSet = service(MongoContainer.singleNodeReplicaSet)
  private val clickHouse = service(ClickHouseContainer.default)
  private val valkey     = service(ValkeyContainer.default)
  private val httpUrl    = service(ClickHouseContainer.default.map(_.httpUrl))
  private val onDemand   = lazyService(ScalatestItSpec.unshared, Lifetime.Suite)

  "A scalatest suite" should {

    "reach a mongo that keeps what is written to it" in {
      Probes.roundTrip(mongo(), "scalatest") shouldBe "scalatest"
    }

    "reach a replica set whose primary is elected before the first test, so a transaction commits" in {
      Probes.commitTransaction(replicaSet(), "scalatest") shouldBe 1
    }

    "reach a ClickHouse that answers a query over HTTP as the default user" in {
      Probes.selectOne(clickHouse()) shouldBe "1"
    }

    "reach a Valkey that answers a ping" in {
      Probes.ping(valkey()) shouldBe "+PONG"
    }

    "share the ClickHouse container with a service that is mapped from it" in {
      httpUrl() shouldBe clickHouse().httpUrl
      Probes.runningContainers("clickhouse") shouldBe 1
    }

    "share one mongo container with every other suite of the run" in {
      Probes.runningContainers("mongo") shouldBe 1
    }

    "start a lazy service only when a test first reads it" in {
      Services.running should not contain onDemand.service.key

      Probes.ping(onDemand()) shouldBe "+PONG"

      Services.running should contain(onDemand.service.key)
    }
  }

object ScalatestItSpec:

  val unshared: ValkeyContainer = ValkeyContainer(startupTimeout = 62.seconds)
