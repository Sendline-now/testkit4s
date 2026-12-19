package testkit4s.it

import scala.concurrent.duration.*

import rapid.{AsyncTaskSpec, Task}
import org.scalatest.wordspec.AsyncWordSpec
import org.scalatest.matchers.should.Matchers

import testkit4s.runtime.rapid.use
import testkit4s.testcontainers.MongoContainer

final class RapidItSpec extends AsyncWordSpec, AsyncTaskSpec, Matchers:

  override protected val testTimeout: FiniteDuration = 3.minutes

  "A rapid task" should {

    "hand over a running mongo for the length of the task" in {
      MongoContainer.default.use()(mongo => Task(Probes.roundTrip(mongo, "rapid"))).map(_ shouldBe "rapid")
    }
  }
