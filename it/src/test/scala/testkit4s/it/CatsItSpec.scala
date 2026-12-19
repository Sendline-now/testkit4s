package testkit4s.it

import scala.concurrent.duration.*

import cats.effect.IO
import org.scalatest.wordspec.AsyncWordSpec
import org.scalatest.matchers.should.Matchers
import cats.effect.testing.scalatest.AsyncIOSpec

import testkit4s.{Lifetime, Services}
import testkit4s.runtime.cats.{lease, resource}
import testkit4s.testcontainers.{MongoContainer, ValkeyContainer}

final class CatsItSpec extends AsyncWordSpec, AsyncIOSpec, Matchers:

  "A cats-effect resource" should {

    "hand over a running service and keep it for the run" in {
      ValkeyContainer.default.resource[IO]().use(valkey => IO.blocking(Probes.ping(valkey))).asserting(_ shouldBe "+PONG")
    }

    "stop a suite-lifetime container once the resource is released" in {
      val suiteMongo = MongoContainer(startupTimeout = 3.minutes)
      for
        during <- suiteMongo.lease[IO](Lifetime.Suite).use(held => IO.blocking(Probes.roundTrip(held.value, "cats")).map(_ -> Services.running))
        after  <- IO(Services.running)
      yield
        during._1 shouldBe "cats"
        during._2 should contain(suiteMongo.key)
        after should not contain suiteMongo.key
    }
  }
