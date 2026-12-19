package testkit4s.it

import zio.ZIO
import zio.test.*

import testkit4s.runtime.zio.scoped
import testkit4s.framework.ziotest.ServiceSpec
import testkit4s.testcontainers.{Mongo, MongoContainer, ValkeyContainer}

object ZioTestItSpec extends ServiceSpec[Mongo](MongoContainer.default):

  def spec =
    suite("A zio-test spec")(
      test("reaches the mongo its bootstrap layer started") {
        for
          mongo <- ZIO.service[Mongo]
          value <- ZIO.attemptBlocking(Probes.roundTrip(mongo, "zio"))
        yield assertTrue(value == "zio")
      },
      test("scopes another service for one test") {
        ZIO.scoped(ValkeyContainer.default.scoped().flatMap(valkey => ZIO.attemptBlocking(Probes.ping(valkey)))).map(reply => assertTrue(reply == "+PONG"))
      },
    )
