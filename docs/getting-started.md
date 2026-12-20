# Getting started

[← back to the guides](README.md)

Which modules to add, the first suite line by line, and what happens when it runs.

* [Add the modules](#add-the-modules)
* [The first suite](#the-first-suite)
* [What happens when it runs](#what-happens-when-it-runs)
* [The second suite](#the-second-suite)
* [Where to go next](#where-to-go-next)

## Add the modules

```scala
libraryDependencies ++= Seq(
  "now.sendline" %% "testkit4s-testcontainers" % "0.2.0" % Test,
  "now.sendline" %% "testkit4s-scalatest"      % "0.2.0" % Test,
)

Test / fork := true
```

`testkit4s-testcontainers` has the services. The second module is the one for your test framework:
`testkit4s-scalatest`, `testkit4s-munit`, `testkit4s-weaver` or `testkit4s-zio-test`. The last two bring the runtime
module they need. Add `testkit4s-cats`, `testkit4s-zio`, `testkit4s-kyo` or `testkit4s-rapid` yourself only when your
own code acquires a service, as [Runtimes](runtimes.md) shows.

`Test / fork := true` matters. A service on `Lifetime.Run` stops when its JVM exits. In a forked run that is the end
of `sbt test`. Without a fork the JVM is sbt itself: the containers stay until you leave sbt, and every `test` in the
session starts new ones, because sbt loads the tests in a new class loader each time.

Docker has to be running. [CI and running services](ci.md) covers a machine where it is somewhere else.

Testcontainers logs through `SLF4J`. Without a binding on the test classpath it prints a notice once and logs nothing.
Add one, such as `logback-classic`, to see image pulls and what Testcontainers does.

## The first suite

```scala
import scala.util.Using

import org.bson.Document
import com.mongodb.client.MongoClients
import org.scalatest.wordspec.AnyWordSpec
import org.scalatest.matchers.should.Matchers

import testkit4s.testcontainers.MongoContainer
import testkit4s.framework.scalatest.ServiceSuite

final class OrdersSpec extends AnyWordSpec, Matchers, ServiceSuite:

  private val mongo = service(MongoContainer.default)

  "Orders" should {
    "be kept" in {
      Using.resource(MongoClients.create(mongo().uri)) { client =>
        val orders = client.getDatabase("orders-spec").getCollection("orders")
        orders.insertOne(Document("number", 1))
        orders.countDocuments() shouldBe 1
      }
    }
  }
```

* `ServiceSuite` is a trait for any `scalatest` style. It holds services from `beforeAll` to `afterAll`.
* `service(MongoContainer.default)` says that the suite needs a `MongoDB`. Nothing starts on this line, so the suite
  can be built and listed without Docker.
* `mongo()` reads the running service inside a test. It is a `Mongo`, whose `uri` is a connection string such as
  `mongodb://localhost:32768/?directConnection=true`. The port is chosen by Docker and differs from run to run.
* `testkit4s` hands over an address and no client. Connect with the driver or the library that your code uses.
* The database is named after the suite, because the container is shared.
  [Lifetimes and sharing](sharing.md#shared-data) says more.

## What happens when it runs

1. `beforeAll` asks the registry for `MongoContainer.default`. No suite has asked yet, so the image is pulled if it
   is missing and the container starts.
2. The suite waits until `MongoDB` logs that it accepts connections. Only then do the tests run.
3. `afterAll` lets go of the service. On `Lifetime.Run`, the default, the container stays for the next suite.
4. When the test JVM exits, the container is stopped and removed.

If the container cannot start, the suite is aborted with the reason, and `sbt test` fails.
[Failures](failures.md) shows what that looks like.

## The second suite

```scala
import org.scalatest.wordspec.AnyWordSpec

import testkit4s.testcontainers.MongoContainer
import testkit4s.framework.scalatest.ServiceSuite

final class InvoicesSpec extends AnyWordSpec, ServiceSuite:

  private val mongo = service(MongoContainer.default)

  "Invoices" should {
    "reach the same MongoDB as OrdersSpec" in {
      assert(mongo().uri.startsWith("mongodb://"))
    }
  }
```

`MongoContainer.default` here is equal to the one in `OrdersSpec`, so this suite gets the container that is already
running and starts in milliseconds. That also holds when the two suites run at the same moment, and when one of them
is a `munit` or a `zio-test` suite.

## Where to go next

* [MongoDB, ClickHouse and Valkey](services.md) for a replica set, another image and the other services.
* [Your own container](containers.md) for an image that is not ready-made.
* [Test frameworks](frameworks.md) for `munit`, `weaver` and `zio-test`.
