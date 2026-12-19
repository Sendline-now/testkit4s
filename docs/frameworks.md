# Test frameworks

[← back to the guides](README.md)

One module per framework. Each holds services for a suite and lets go of them when the suite ends.

* [scalatest](#scalatest)
* [munit](#munit)
* [weaver](#weaver)
* [zio-test](#zio-test)
* [Suites of different frameworks](#suites-of-different-frameworks)

## scalatest

`testkit4s-scalatest` has `ServiceSuite`, a trait for any style.

```scala
import org.scalatest.wordspec.AnyWordSpec
import org.scalatest.matchers.should.Matchers

import testkit4s.framework.scalatest.ServiceSuite
import testkit4s.testcontainers.{ClickHouseContainer, MongoContainer, ValkeyContainer}

final class CheckoutSpec extends AnyWordSpec, Matchers, ServiceSuite:

  private val mongo      = service(MongoContainer.singleNodeReplicaSet)
  private val clickHouse = service(ClickHouseContainer.default)
  private val valkey     = service(ValkeyContainer.default)

  "Checkout" should {
    "reach all three" in {
      mongo().uri should startWith("mongodb://")
      clickHouse().httpUrl should startWith("http://")
      valkey().uri should startWith("redis://")
    }
  }
```

* `service(s)` registers a service and returns a handle. `service(s, Lifetime.Suite)` chooses the other lifetime.
* The handle's `apply()` and `value` give the running service inside a test.
* Services start in `beforeAll` in the order they were declared, and are released in `afterAll` in reverse.
* A suite with a `beforeAll` of its own calls `super.beforeAll()` first. After that call its services are running.

## munit

`testkit4s-munit` has `ServiceFixture`, a suite-local fixture.

```scala
import munit.{AnyFixture, FunSuite}

import testkit4s.framework.munit.ServiceFixture
import testkit4s.testcontainers.{MongoContainer, ValkeyContainer}

final class CheckoutSuite extends FunSuite:

  private val mongo  = ServiceFixture(MongoContainer.default)
  private val valkey = ServiceFixture(ValkeyContainer.default)

  override def munitFixtures: Seq[AnyFixture[?]] = List(mongo, valkey)

  test("checkout reaches both") {
    assert(mongo().uri.startsWith("mongodb://"))
    assert(valkey().port > 0)
  }
```

A fixture that is not listed in `munitFixtures` is never started, and reading it says so.
`ServiceFixture(s, Lifetime.Suite)` chooses the other lifetime.

## weaver

`testkit4s-weaver` has `ServiceIOSuite[A]`, whose shared resource is the service.

```scala
import cats.effect.IO

import testkit4s.framework.weaver.ServiceIOSuite
import testkit4s.testcontainers.{ClickHouse, ClickHouseContainer}

object VisitsSuite extends ServiceIOSuite[ClickHouse](ClickHouseContainer.default):

  test("visits are counted") { clickHouse =>
    IO(expect(clickHouse.nativePort > 0))
  }
```

For several services, put their resources together in a plain `IOSuite`. `resource` comes from `testkit4s-cats`,
which `testkit4s-weaver` brings:

```scala
import weaver.IOSuite
import cats.syntax.all.*
import cats.effect.{IO, Resource}

import testkit4s.runtime.cats.resource
import testkit4s.testcontainers.{Mongo, MongoContainer, Valkey, ValkeyContainer}

object CheckoutSuite extends IOSuite:

  type Res = (Mongo, Valkey)

  def sharedResource: Resource[IO, Res] = (MongoContainer.default.resource[IO](), ValkeyContainer.default.resource[IO]()).tupled

  test("checkout reaches both") { services =>
    val (mongo, valkey) = services
    IO(expect(mongo.uri.nonEmpty) and expect(valkey.port > 0))
  }
```

## zio-test

`testkit4s-zio-test` has `ServiceSpec[A]`, whose bootstrap layer is the service.

```scala
import zio.ZIO
import zio.test.*

import testkit4s.framework.ziotest.ServiceSpec
import testkit4s.testcontainers.{Mongo, MongoContainer}

object OrdersSpec extends ServiceSpec[Mongo](MongoContainer.default):

  def spec =
    test("orders are kept") {
      for mongo <- ZIO.service[Mongo]
      yield assertTrue(mongo.uri.nonEmpty)
    }
```

For several services, provide their layers to the spec. `layer` comes from `testkit4s-zio`, which
`testkit4s-zio-test` brings:

```scala
import zio.ZIO
import zio.test.*

import testkit4s.runtime.zio.layer
import testkit4s.testcontainers.{Mongo, MongoContainer, Valkey, ValkeyContainer}

object CheckoutSpec extends ZIOSpecDefault:

  def spec =
    suite("Checkout")(
      test("reaches both") {
        for
          mongo  <- ZIO.service[Mongo]
          valkey <- ZIO.service[Valkey]
        yield assertTrue(mongo.uri.nonEmpty, valkey.port > 0)
      }
    ).provideLayerShared(MongoContainer.default.layer() ++ ValkeyContainer.default.layer())
```

The two ways differ in how a service that cannot start is reported.
[Failures](failures.md#how-each-framework-reports-it) explains it.

## Suites of different frameworks

A build may mix frameworks. A `scalatest` suite, a `munit` suite and a `zio-test` spec that ask for
`MongoContainer.default` in one test JVM share one container, because they all ask the same registry.
