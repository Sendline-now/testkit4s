package testkit4s.it

import zio.ZIO
import zio.test.*

import testkit4s.runtime.zio.layer
import testkit4s.testcontainers.{Mongo, MongoContainer, Valkey, ValkeyContainer}

object ZioLayersItSpec extends ZIOSpecDefault:

  def spec =
    suite("A zio-test spec that provides its services as layers")(
      test("reaches both of them") {
        for
          mongo  <- ZIO.service[Mongo]
          valkey <- ZIO.service[Valkey]
          kept   <- ZIO.attemptBlocking(Probes.roundTrip(mongo, "zio-layers"))
          reply  <- ZIO.attemptBlocking(Probes.ping(valkey))
        yield assertTrue(kept == "zio-layers", reply == "+PONG")
      }
    ).provideLayerShared(MongoContainer.default.layer() ++ ValkeyContainer.default.layer())
