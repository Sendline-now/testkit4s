package testkit4s.runtime.rapid

import java.util.concurrent.atomic.AtomicInteger

import rapid.Task
import org.scalatest.wordspec.AnyWordSpec
import org.scalatest.matchers.should.Matchers

import testkit4s.{Lifetime, Running, Service, ServiceUnavailable}

final class RapidSyntaxSpec extends AnyWordSpec, Matchers:

  "A service used by a task" should {

    "stop when the task ends, if it lives for the suite" in {
      val stops   = AtomicInteger(0)
      val service = Service("rapid-suite", "rapid-suite")(Running("up")(stops.incrementAndGet(): Unit))

      service.use(Lifetime.Suite)(value => Task((value, stops.get))).sync() shouldBe (("up", 0))
      stops.get shouldBe 1
    }

    "stop even when the task fails" in {
      val stops   = AtomicInteger(0)
      val service = Service("rapid-failing", "rapid-failing")(Running("up")(stops.incrementAndGet(): Unit))

      an[IllegalArgumentException] should be thrownBy service.use(Lifetime.Suite)(_ => Task[String](throw IllegalArgumentException("test failed"))).sync()
      stops.get shouldBe 1
    }

    "fail with the reason when it cannot start" in {
      val broken = Service[String]("rapid-broken", "rapid-broken")(throw IllegalStateException("no docker"))

      the[ServiceUnavailable] thrownBy broken.use()(Task.pure).sync() should have message "rapid-broken is unavailable: no docker"
    }
  }
