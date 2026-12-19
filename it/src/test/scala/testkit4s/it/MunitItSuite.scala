package testkit4s.it

import munit.{AnyFixture, FunSuite}

import testkit4s.framework.munit.ServiceFixture
import testkit4s.testcontainers.{MongoContainer, ValkeyContainer}

final class MunitItSuite extends FunSuite:

  private val mongo  = ServiceFixture(MongoContainer.default)
  private val valkey = ServiceFixture(ValkeyContainer.default)

  override def munitFixtures: Seq[AnyFixture[?]] = List(mongo, valkey)

  test("a munit suite reaches a mongo that keeps what is written to it") {
    assertEquals(Probes.roundTrip(mongo(), "munit"), "munit")
  }

  test("a munit suite reaches a Valkey that answers a ping") {
    assertEquals(Probes.ping(valkey()), "+PONG")
  }

  test("a munit suite shares the one mongo container of the run") {
    assertEquals(Probes.runningContainers("mongo"), 1)
  }
