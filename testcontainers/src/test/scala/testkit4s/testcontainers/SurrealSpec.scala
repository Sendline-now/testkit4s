package testkit4s.testcontainers

import org.scalatest.wordspec.AnyWordSpec
import org.scalatest.matchers.should.Matchers

final class SurrealSpec extends AnyWordSpec, Matchers:

  "The ready-made SurrealDB" should {

    "start in memory with the root user, and wait until its health check answers" in {
      val spec = SurrealContainer.default.spec

      spec.command shouldBe List("start", "--user", "root", "--pass", "root", "--bind", "0.0.0.0:8000", "memory")
      spec.readiness shouldBe Readiness.Http(8000, "/health")
    }
  }

  "A SurrealDB address" should {

    "give the HTTP and the WebSocket form of one server" in {
      val surreal = Surreal("localhost", 18000, "root", "root")

      surreal.httpUrl shouldBe "http://localhost:18000"
      surreal.wsUrl shouldBe "ws://localhost:18000/rpc"
    }

    "be read from a ws or an http URI, with the root user and port 8000 when the URI names none" in {
      Surreal.fromUri("ws://db.internal:18000/rpc") shouldBe Surreal("db.internal", 18000, "root", "root")
      Surreal.fromUri("http://db.internal") shouldBe Surreal("db.internal", 8000, "root", "root")
      Surreal.fromUri("ws://admin:s3cret@db.internal") shouldBe Surreal("db.internal", 8000, "admin", "s3cret")
    }

    "refuse a URI that names no host, or one that is neither a ws nor an http address" in {
      an[IllegalArgumentException] should be thrownBy Surreal.fromUri("db.internal:8000")
      (the[IllegalArgumentException] thrownBy Surreal.fromUri("wss://db.internal")).getMessage shouldBe "wss://db.internal is neither a ws:// nor an http:// address"
    }
  }
