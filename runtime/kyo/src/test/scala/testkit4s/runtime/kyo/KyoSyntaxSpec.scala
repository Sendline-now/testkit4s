package testkit4s.runtime.kyo

import java.util.concurrent.atomic.AtomicInteger

import scala.concurrent.duration.*

import org.scalatest.wordspec.AnyWordSpec
import org.scalatest.matchers.should.Matchers
import kyo.{Abort, AllowUnsafe, Async, Duration, KyoApp, Result, Scope, Sync, Timeout}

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

    "end a start that a timeout interrupts, and start the service for the next scope that asks" in {
      val attempts = AtomicInteger(0)
      val slow     = Service("kyo-slow") {
        if attempts.incrementAndGet() == 1
        then Thread.sleep(60000)
        Running(attempts.get)(())
      }
      val timed    = Abort.run[Throwable](Async.timeout(Duration.fromScala(200.millis))(Scope.run(slow.scoped(Lifetime.Suite)))).map {
        case Result.Failure(_: Timeout) => "timed out"
        case other                      => s"unexpected $other"
      }

      Sync.Unsafe.evalOrThrow(KyoApp.runAndBlock(Duration.fromScala(10.seconds))(timed)) shouldBe "timed out"
      Sync.Unsafe.evalOrThrow(KyoApp.runAndBlock(Duration.fromScala(10.seconds))(Scope.run(slow.scoped(Lifetime.Suite)))) shouldBe 2
    }
  }
