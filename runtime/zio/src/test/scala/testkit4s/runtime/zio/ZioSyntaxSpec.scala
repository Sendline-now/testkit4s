package testkit4s.runtime.zio

import java.util.concurrent.atomic.AtomicInteger

import zio.{Duration, Exit, Runtime, Unsafe, ZIO}
import org.scalatest.wordspec.AnyWordSpec
import org.scalatest.matchers.should.Matchers

import testkit4s.{Lifetime, Running, Service, ServiceUnavailable}

final class ZioSyntaxSpec extends AnyWordSpec, Matchers:

  private def run[E, A](effect: ZIO[Any, E, A]): Exit[E, A] = Unsafe.unsafe(unsafe ?=> Runtime.default.unsafe.run(effect))

  "A scoped service" should {

    "stop when the scope closes, if it lives for the suite" in {
      val stops   = AtomicInteger(0)
      val service = Service("zio-suite", "zio-suite")(Running("up")(stops.incrementAndGet(): Unit))

      run(ZIO.scoped(service.scoped(Lifetime.Suite).map(value => (value, stops.get)))) shouldBe Exit.succeed(("up", 0))
      stops.get shouldBe 1
    }

    "fail in the typed error channel when it cannot start" in {
      val broken = Service[String]("zio-broken", "zio-broken")(throw IllegalStateException("no docker"))

      run(ZIO.scoped(broken.scoped()).flip.map(_.getMessage)) shouldBe Exit.succeed("zio-broken is unavailable: no docker")
    }

    "build a layer that holds the service for as long as the layer lives" in {
      val stops   = AtomicInteger(0)
      val service = Service("zio-layer", "zio-layer")(Running(42)(stops.incrementAndGet(): Unit))

      run(ZIO.service[Int].provideLayer(service.layer(Lifetime.Suite))) shouldBe Exit.succeed(42)
      stops.get shouldBe 1
    }

    "let a start finish that a timeout gave up on, and let go of the service then, so that nothing stays held" in {
      val starts = AtomicInteger(0)
      val stops  = AtomicInteger(0)
      val slow   = Service("zio-slow") {
        starts.incrementAndGet()
        Thread.sleep(500)
        Running("up")(stops.incrementAndGet(): Unit)
      }

      run(ZIO.scoped(slow.scoped(Lifetime.Suite)).timeout(Duration.fromMillis(100))) shouldBe Exit.succeed(None)
      starts.get shouldBe 1
      stops.get shouldBe 1
    }
  }

  "A service that cannot start" should {
    "keep its reason when it fails a layer" in {
      val broken = Service[Int]("zio-layer-broken", "zio-layer-broken")(throw IllegalStateException("no docker"))

      run(ZIO.service[Int].provideLayer(broken.layer()).flip).map(_.isInstanceOf[ServiceUnavailable]) shouldBe Exit.succeed(true)
    }
  }
