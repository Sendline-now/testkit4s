package testkit4s

import java.util.concurrent.atomic.AtomicInteger

import org.scalatest.wordspec.AnyWordSpec
import org.scalatest.matchers.should.Matchers

import testkit4s.internal.Registry

final class ServiceSpec extends AnyWordSpec, Matchers:

  import RegistrySpec.*

  "A service made from a name" should {

    "be shared by that name" in {
      val registry = Registry(NoExit)
      val starts   = AtomicInteger(0)

      def stub = Service("mail stub")(Running(starts.incrementAndGet())(()))

      stub.key shouldBe ServiceKey("mail stub")
      registry.acquire(stub, Lifetime.Run).value shouldBe 1
      registry.acquire(stub, Lifetime.Run).value shouldBe 1
    }
  }

  "Another instance of a service" should {

    "start beside the one that the run shares, and stop when its own suite lets go" in {
      val registry = Registry(NoExit)
      val mongo    = Counting("mongo")
      val own      = mongo.instance("migrations")

      val shared = registry.acquire(mongo, Lifetime.Run)
      val mine   = registry.acquire(own, Lifetime.Suite)

      (shared.value, mine.value) shouldBe ((1, 2))
      own.name shouldBe "mongo (migrations)"
      registry.running shouldBe Set(mongo.key, own.key)

      mine.close()

      mongo.stops.get shouldBe 1
      registry.running shouldBe Set(mongo.key)
    }

    "be one instance for every suite that asks for it under the same label" in {
      val registry = Registry(NoExit)
      val mongo    = Counting("mongo")

      registry.acquire(mongo.instance("migrations"), Lifetime.Run).value shouldBe 1
      registry.acquire(mongo.instance("migrations"), Lifetime.Run).value shouldBe 1
      registry.acquire(mongo.instance("reports"), Lifetime.Run).value shouldBe 2
    }

    "start nothing when the service it is made from has its address in the environment" in {
      val registry = Registry(NoExit)
      val mongo    = Counting("mongo")
      val external = mongo.map(_.toString).orExternal("MONGO_URI", Environment.of("MONGO_URI" -> "mongodb://ci:27017"))(identity)

      registry.acquire(external.instance("migrations"), Lifetime.Suite).value shouldBe "mongodb://ci:27017"
      mongo.starts.get shouldBe 0
    }
  }
