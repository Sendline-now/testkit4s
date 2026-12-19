package testkit4s.it

import weaver.IOSuite
import cats.syntax.all.*
import cats.effect.{IO, Resource}

import testkit4s.runtime.cats.resource
import testkit4s.testcontainers.{Mongo, MongoContainer, Valkey, ValkeyContainer}

object WeaverTwoServicesItSuite extends IOSuite:

  type Res = (Mongo, Valkey)

  def sharedResource: Resource[IO, Res] = (MongoContainer.default.resource[IO](), ValkeyContainer.default.resource[IO]()).tupled

  test("a weaver suite reaches two services that it puts together as resources") { services =>
    val (mongo, valkey) = services
    (IO.blocking(Probes.roundTrip(mongo, "weaver")), IO.blocking(Probes.ping(valkey))).mapN { (kept, reply) =>
      expect(kept == "weaver") and expect(reply == "+PONG")
    }
  }
