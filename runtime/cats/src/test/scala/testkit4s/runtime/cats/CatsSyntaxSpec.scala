package testkit4s.runtime.cats

import java.util.concurrent.atomic.AtomicInteger

import cats.effect.IO
import org.scalatest.wordspec.AsyncWordSpec
import org.scalatest.matchers.should.Matchers
import cats.effect.testing.scalatest.AsyncIOSpec

import testkit4s.{Lifetime, Running, Service, ServiceUnavailable}

final class CatsSyntaxSpec extends AsyncWordSpec, AsyncIOSpec, Matchers:

  "A service as a resource" should {

    "start on acquire and stop on release when it lives for the suite" in {
      val stops   = AtomicInteger(0)
      val service = Service("cats-suite", "cats-suite")(Running("up")(stops.incrementAndGet(): Unit))

      service.resource[IO](Lifetime.Suite).use(value => IO((value, stops.get))).map { case (value, during) =>
        value shouldBe "up"
        during shouldBe 0
        stops.get shouldBe 1
      }
    }

    "raise the reason a service could not start" in {
      val broken = Service[String]("cats-broken", "cats-broken")(throw IllegalStateException("no docker"))

      broken.resource[IO]().use(IO.pure).attempt.map {
        case Left(failure: ServiceUnavailable) => failure.getMessage shouldBe "cats-broken is unavailable: no docker"
        case other                             => fail(s"expected ServiceUnavailable, got $other")
      }
    }
  }
