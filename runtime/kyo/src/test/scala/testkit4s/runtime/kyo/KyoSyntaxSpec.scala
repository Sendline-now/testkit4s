package testkit4s.runtime.kyo

import java.util.concurrent.atomic.AtomicInteger

import scala.concurrent.duration.*

import org.scalatest.wordspec.AnyWordSpec
import org.scalatest.matchers.should.Matchers
import kyo.{Abort, AllowUnsafe, Duration, KyoApp, Result, Scope, Sync}

import testkit4s.{Lifetime, Running, Service, ServiceUnavailable}

final class KyoSyntaxSpec extends AnyWordSpec, Matchers:

  private given AllowUnsafe = AllowUnsafe.embrace.danger

  "A scoped service" should {

    "stop when the scope closes, if it lives for the suite" in {
      val stops   = AtomicInteger(0)
      val service = Service("kyo-suite", "kyo-suite")(Running("up")(stops.incrementAndGet(): Unit))
      val inside  = Scope.run(service.scoped(Lifetime.Suite).map(value => Sync.defer((value, stops.get))))

      Sync.Unsafe.evalOrThrow(KyoApp.runAndBlock(Duration.fromScala(10.seconds))(inside)) shouldBe (("up", 0))
      stops.get shouldBe 1
    }

    "abort with the reason when it cannot start" in {
      val broken  = Service[String]("kyo-broken", "kyo-broken")(throw IllegalStateException("no docker"))
      val outcome = Abort.run[ServiceUnavailable](Scope.run(broken.scoped())).map {
        case Result.Failure(failure) => failure.getMessage
        case other                   => s"unexpected $other"
      }

      Sync.Unsafe.evalOrThrow(KyoApp.runAndBlock(Duration.fromScala(10.seconds))(outcome)) shouldBe "kyo-broken is unavailable: no docker"
    }
  }
