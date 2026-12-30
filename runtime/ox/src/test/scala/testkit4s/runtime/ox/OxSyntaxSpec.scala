package testkit4s.runtime.ox

import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.{CountDownLatch, TimeUnit, TimeoutException}

import scala.concurrent.duration.*

import ox.{fork, supervised, timeout}
import org.scalatest.wordspec.AnyWordSpec
import org.scalatest.matchers.should.Matchers

import testkit4s.{Lifetime, Running, Service, ServiceUnavailable, Services}

final class OxSyntaxSpec extends AnyWordSpec, Matchers:

  import OxSyntaxSpec.*

  "A service in a scope" should {

    "start when the scope asks for it and stop when the scope ends, if it lives for the suite" in {
      val service = Counting("ox-suite")

      supervised((service.scoped(Lifetime.Suite), service.stops.get)) shouldBe ((1, 0))
      service.stops.get shouldBe 1
    }

    "stop when the scope fails" in {
      val service = Counting("ox-failing")

      an[IllegalArgumentException] should be thrownBy supervised {
        service.scoped(Lifetime.Suite): Unit
        throw IllegalArgumentException("test failed")
      }
      service.stops.get shouldBe 1
    }

    "stop when a fork of the scope fails and the scope is interrupted for it" in {
      val service = Counting("ox-fork-failing")
      val started = CountDownLatch(1)

      an[IllegalArgumentException] should be thrownBy supervised {
        service.scoped(Lifetime.Suite): Unit
        fork {
          started.await()
          throw IllegalArgumentException("fork failed")
        }: Unit
        started.countDown()
        Thread.sleep(60000)
      }
      service.stops.get shouldBe 1
    }

    "be one running service for two scopes that hold it at the same time, and stop when the second lets go" in {
      val service     = Counting("ox-shared")
      val bothHold    = CountDownLatch(2)
      val firstMayEnd = CountDownLatch(1)
      val firstEnded  = CountDownLatch(1)
      val lastMayEnd  = CountDownLatch(1)

      val values = supervised {
        val first = fork {
          val value = supervised {
            val held = service.scoped(Lifetime.Suite)
            bothHold.countDown()
            firstMayEnd.await()
            held
          }
          firstEnded.countDown()
          value
        }
        val last  = fork {
          supervised {
            val held = service.scoped(Lifetime.Suite)
            bothHold.countDown()
            lastMayEnd.await()
            (held, service.stops.get)
          }
        }
        bothHold.await(10, TimeUnit.SECONDS) shouldBe true
        firstMayEnd.countDown()
        firstEnded.await(10, TimeUnit.SECONDS) shouldBe true
        lastMayEnd.countDown()
        (first.join(), last.join())
      }

      values shouldBe ((1, (1, 0)))
      service.starts.get shouldBe 1
      service.stops.get shouldBe 1
    }

    "stay for the run after the scope ends, unless it is asked for the suite" in {
      val service = Counting("ox-run")

      supervised(service.scoped()) shouldBe 1
      supervised(service.scoped()) shouldBe 1

      service.stops.get shouldBe 0
      Services.running should contain(service.key)
    }

    "hand over the lease, which a scope may close before it ends" in {
      val service = Counting("ox-lease")

      supervised {
        val held = service.lease(Lifetime.Suite)
        held.close()
        service.stops.get
      } shouldBe 1
      service.stops.get shouldBe 1
    }

    "fail with the reason when it cannot start" in {
      val broken = Service[String]("ox-broken")(throw IllegalStateException("no docker"))

      the[ServiceUnavailable] thrownBy supervised(broken.scoped()) should have message "ox-broken is unavailable: no docker"
    }

    "end a start that a timeout interrupts, and start the service for the next scope that asks" in {
      val attempts = AtomicInteger(0)
      val slow     = Service("ox-slow") {
        if attempts.incrementAndGet() == 1
        then Thread.sleep(60000)
        Running(attempts.get)(())
      }

      a[TimeoutException] should be thrownBy timeout(200.millis)(supervised(slow.scoped(Lifetime.Suite)))
      supervised(slow.scoped(Lifetime.Suite)) shouldBe 2
    }
  }

object OxSyntaxSpec:

  final class Counting(val name: String) extends Service[Int]:
    val starts = AtomicInteger(0)
    val stops  = AtomicInteger(0)

    def start(): Running[Int] = Running(starts.incrementAndGet())(stops.incrementAndGet(): Unit)
