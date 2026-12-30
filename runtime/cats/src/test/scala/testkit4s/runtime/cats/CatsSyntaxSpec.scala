package testkit4s.runtime.cats

import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicInteger

import scala.concurrent.duration.*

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

    "let a start finish that a timeout gave up on, and let go of the service then, so that nothing stays held" in {
      val starts = AtomicInteger(0)
      val stops  = AtomicInteger(0)
      val slow   = Service("cats-slow") {
        starts.incrementAndGet()
        Thread.sleep(500)
        Running("up")(stops.incrementAndGet(): Unit)
      }

      slow.resource[IO](Lifetime.Suite).use(IO.pure).timeout(100.millis).attempt.map { outcome =>
        outcome.left.map(_.getClass) shouldBe Left(classOf[TimeoutException])
        starts.get shouldBe 1
        stops.get shouldBe 1
      }
    }
  }
