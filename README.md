<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="logos/testkit4s-dark.svg">
    <img src="logos/testkit4s-light.svg" alt="testkit4s" height="96">
  </picture>
</p>

# testkit4s

Real services for `Scala 3` tests. A suite asks for `MongoDB`, `ClickHouse`, `Valkey`, `OpenSearch`, `SurrealDB` or
any image you describe, and gets one that is running. Every suite in the run shares it, under `cats-effect`, `ZIO`,
`Kyo`, `rapid` or `ox`, and in `scalatest`, `munit`, `weaver` or `zio-test`. When a service cannot start, the suite
fails and says why. It never quietly skips.

[![CI](https://github.com/sendline-now/testkit4s/actions/workflows/ci.yml/badge.svg)](https://github.com/sendline-now/testkit4s/actions/workflows/ci.yml)
[![Maven Central](https://img.shields.io/maven-central/v/now.sendline/testkit4s-core_3?color=blue)](https://central.sonatype.com/search?q=testkit4s)
[![Scala 3](https://img.shields.io/badge/Scala-3-blue)](https://www.scala-lang.org/)
[![License](https://img.shields.io/badge/License-Apache%202.0-blue.svg)](https://www.apache.org/licenses/LICENSE-2.0)

If testkit4s saves you time, a ⭐ on GitHub helps other Scala developers find it.

* [Why](#why)
* [What you get](#what-you-get)
* [Modules](#modules)
* [Quick start](#quick-start)
* [When a service cannot start](#when-a-service-cannot-start)
* [Test frameworks](#test-frameworks)
* [Runtimes](#runtimes)
* [Lifetimes and sharing](#lifetimes-and-sharing)
* [A service that is already running](#a-service-that-is-already-running)
* [Your own container](#your-own-container)
* [Docker](#docker)
* [Documentation](#documentation)
* [Requirements](#requirements)
* [Limitations](#limitations)
* [How it compares](#how-it-compares)
* [Adopters](#adopters)
* [Contributing](#contributing)
* [License](#license)

## Why

Integration tests against real services tend to go wrong in the same few ways:

* **Every suite starts its own container.** Forty suites that need `MongoDB` start forty of them, and the run is
  slow for no reason.
* **A suite that cannot reach its service cancels itself.** A canceled test looks green at a glance. A whole group of
  tests can stop running for months without anyone noticing.
* **Every project writes the same setup again.** Someone calls `rs.initiate` and waits for a primary by hand,
  someone else skips `ClickHouse`'s user setup, and every project has its own `beforeAll` with its own leaks.

`testkit4s` keeps one registry of running services for the whole test JVM. A service starts the first time a suite
asks for it, and every later suite gets the same instance, whatever framework and runtime it uses.

## What you get

* **One container per run.** Started on first use and stopped when the JVM exits (`Lifetime.Run`). Or started and
  stopped with the suites that hold it (`Lifetime.Suite`). Concurrent suites asking at the same moment still start one.
* **Failures, never skips.** A service that cannot start raises `ServiceUnavailable`, and `sbt test` exits non-zero
  in every framework. The message names the service and the real reason: Docker is not reachable, the image cannot
  be pulled, the container exited, or it never got ready. For the last two it shows the container's last log lines.
  [When a service cannot start](#when-a-service-cannot-start) has an example.
* **A service that died is started again.** A container that was killed or ran out of memory is not handed to the
  next suite. The run says how it ended and starts a new one.
* **Ready-made services.** `MongoContainer` standalone, or as a single-node replica set whose primary is elected
  before your first test, so transactions and change streams work. `ClickHouseContainer`, whose default user connects
  from outside without a password. `ValkeyContainer`, `OpenSearchContainer` and `SurrealContainer`.
* **Any image.** `ContainerSpec` names the image, ports, environment, command and when the container counts as ready
  (a log line, an HTTP status, a command that succeeds, or open ports). `ContainerService` turns it into a service
  that is shared like the others.
* **Services that are already running.** `orExternal("MONGO_URI")` uses the address in that variable when it is set,
  and starts a container when it is not. One test suite then runs on a laptop with Docker and in a CI job that
  provides its own databases.
* **Five runtimes and four test frameworks, each its own module.** The core depends on neither.

## Modules

| module | what it adds | depends on |
| --- | --- | --- |
| `testkit4s-core` | `Service`, `Lifetime`, `Lease`, the shared registry, `orExternal` | nothing |
| `testkit4s-testcontainers` | `MongoContainer`, `ClickHouseContainer`, `ValkeyContainer`, `OpenSearchContainer`, `SurrealContainer`, `ContainerSpec` | `testcontainers` 2 |
| `testkit4s-cats` | `service.resource[F]()`: a `Resource[F, A]` | `cats-effect-kernel` 3 |
| `testkit4s-zio` | `service.scoped()` and `service.layer()` | `zio` 2 |
| `testkit4s-kyo` | `service.scoped()`: `A < (Scope & Sync & Abort[ServiceUnavailable])` | `kyo-core` 1.0 |
| `testkit4s-rapid` | `service.use()(f)` and `service.lease()` | `rapid-core` 2 |
| `testkit4s-ox` | `service.scoped()` and `service.lease()` inside a scope | `ox` 1.1 |
| `testkit4s-scalatest` | `ServiceSuite`: services held from `beforeAll` to `afterAll` | `scalatest` 3.2 |
| `testkit4s-munit` | `ServiceFixture`: a suite-local fixture | `munit` 1 |
| `testkit4s-weaver` | `ServiceIOSuite[A]`: the service as the suite's shared resource | `weaver-cats` |
| `testkit4s-zio-test` | `ServiceSpec[A]`: the service as the spec's bootstrap layer | `zio-test` 2 |

Add the containers and the module for your test framework. A runtime module is needed only when you use a service from
your own effect code.

```scala
libraryDependencies ++= Seq(
  "now.sendline" %% "testkit4s-testcontainers" % "0.2.1" % Test,
  "now.sendline" %% "testkit4s-scalatest"      % "0.2.1" % Test,
)

Test / fork := true
```

Fork the tests. Services on `Lifetime.Run` stop when their JVM exits. Without a fork that JVM is sbt itself, and the
containers of a run stay until the next run starts or you leave sbt.

## Quick start

```scala
import org.scalatest.matchers.should.Matchers
import org.scalatest.wordspec.AnyWordSpec

import testkit4s.framework.scalatest.ServiceSuite
import testkit4s.testcontainers.{ClickHouseContainer, MongoContainer, ValkeyContainer}

final class OrdersSpec extends AnyWordSpec, Matchers, ServiceSuite:

  private val mongo      = service(MongoContainer.singleNodeReplicaSet)
  private val clickHouse = service(ClickHouseContainer.default)
  private val valkey     = service(ValkeyContainer.default)

  "Orders" should {
    "be kept in a transaction" in {
      val uri = mongo().uri // mongodb://localhost:32768/?directConnection=true
      // ...
    }
  }
```

`service(...)` only registers what the suite needs. The services start in `beforeAll`, and reading one before then
fails with a message that says so. If a later service cannot start, the ones that already started are released
before the suite aborts.

## When a service cannot start

The suite fails with a `ServiceUnavailable`. This is a `postgres` that was given no password:

```text
orders-db is unavailable: postgres:18-alpine did not start: Wait strategy failed. Container exited with code 1
The container's last lines:
  Error: Database is uninitialized and superuser password is not specified.
         You must specify POSTGRES_PASSWORD to a non-empty value for the
         superuser. For example, "-e POSTGRES_PASSWORD=password" on "docker run".
```

A container that exits is reported as soon as it exits, not when its startup timeout ends. One that stays up and
never gets ready fails when the timeout ends, with what it waited for and its last lines. Without Docker, the message says
to start Docker or set `DOCKER_HOST`.

A container that dies later, in the middle of the run, is started again for the next suite that asks, and its exit
code and last lines go to the error stream.

| framework | a suite whose service cannot start |
| --- | --- |
| `scalatest` | is aborted; none of its tests is canceled or passed |
| `munit` | fails in `beforeAll`; none of its tests runs |
| `weaver` | reports one error with the reason |
| `zio-test` with `ServiceSpec` | stops the `zio-test` run with the reason, because `zio-test` builds the bootstrap layers of all specs before it runs any |
| `zio-test` with `provideLayerShared(service.layer())` | fails the tests of that spec only |

A failed start is remembered for the run. The next suite that asks fails at once with the first reason, and does not
wait for the same container again.

All of a suite's tests fail with it, also the ones that never touch the service. When only some tests need it, use
`lazyService(...)` in `scalatest` or `ServiceFixture.lazily(...)` in `munit`: the service starts when a test first
reads it, and only the tests that read it fail. [Failures](docs/failures.md) has every message.

## Test frameworks

### munit

```scala
import munit.{AnyFixture, FunSuite}

import testkit4s.framework.munit.ServiceFixture
import testkit4s.testcontainers.MongoContainer

final class OrdersSuite extends FunSuite:

  private val mongo = ServiceFixture(MongoContainer.default)

  override def munitFixtures: Seq[AnyFixture[?]] = List(mongo)

  test("orders are kept") {
    val uri = mongo().uri
    // ...
  }
```

### weaver

```scala
import cats.effect.IO

import testkit4s.framework.weaver.ServiceIOSuite
import testkit4s.testcontainers.{ClickHouse, ClickHouseContainer}

object VisitsSuite extends ServiceIOSuite[ClickHouse](ClickHouseContainer.default):

  test("visits are counted") { clickHouse =>
    IO(expect(clickHouse.nativePort > 0)) // clickHouse.host, .nativePort, .httpPort, .httpUrl
  }
```

### zio-test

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

## Runtimes

Each runtime module adds extensions to `Service`, so a service can be used from your own effect code as well as from a
test framework module.

```scala
import testkit4s.runtime.cats.resource       // ValkeyContainer.default.resource[IO]().use(valkey => ...)
import testkit4s.runtime.zio.{layer, scoped} // MongoContainer.default.layer(), ZIO.scoped(MongoContainer.default.scoped())
import testkit4s.runtime.kyo.scoped          // Scope.run(ClickHouseContainer.default.scoped().map(clickHouse => ...))
import testkit4s.runtime.rapid.use           // MongoContainer.default.use()(mongo => Task(...))
import testkit4s.runtime.ox.scoped           // supervised { val mongo = MongoContainer.default.scoped(); ... }
```

A failure to start arrives as `ServiceUnavailable`: as an error raised in `F` on `cats-effect`, in the typed error
channel on `ZIO`, as `Abort[ServiceUnavailable]` on `Kyo`, as a failed `Task` on `rapid`, and thrown on `ox`.

## Lifetimes and sharing

| lifetime | starts | stops |
| --- | --- | --- |
| `Lifetime.Run` (default) | the first time any suite asks | when the JVM exits |
| `Lifetime.Suite` | the first time any suite asks | when the last suite holding it lets go |

Two suites share a service when they describe it the same way: `MongoContainer.default` in one suite and
`MongoContainer()` in another are one container, while `MongoContainer.default.withImage("mongo:7.0")` is a second.
Once any holder asks for `Lifetime.Run`, the service stays for the run.

Services on `Lifetime.Run` are also removed by Testcontainers' own cleanup container if the JVM is killed.

Suites that share a container share its data. Give each suite a database, a collection, a table or a key prefix of
its own, as you would against a shared staging server: `Names.unique("orders")` makes such a name. A suite that needs
a server to itself asks for `MongoContainer.default.instance("migrations")`.

`service.map(f)` gives another view of the same container: `ClickHouseContainer.default.map(_.httpUrl)` starts nothing
new. `f` runs every time the service is acquired, so keep it to a projection or a cheap client.
[Lifetimes and sharing](docs/sharing.md) explains what makes two services the same.

## A service that is already running

```scala
import testkit4s.testcontainers.{Mongo, MongoContainer}

val mongo = MongoContainer.singleNodeReplicaSet.orExternal("ORDERS_MONGO_URI")(Mongo(_))
```

With `ORDERS_MONGO_URI` set (and not blank), the suite uses that address and starts nothing. Without it, the suite
starts the container, and if Docker is not there the failure names `ORDERS_MONGO_URI` as the way out. A value that
cannot be read fails with the variable's name, rather than being ignored.

## Your own container

```scala
import testkit4s.testcontainers.{ContainerService, ContainerSpec, Readiness}

val ordersDb =
  ContainerService("orders-db", ContainerSpec(
    image = "postgres:18-alpine",
    ports = List(5432),
    env = Map("POSTGRES_PASSWORD" -> "orders"),
    readiness = Readiness.LogLine("database system is ready to accept connections", times = 2),
  )) { container =>
    s"jdbc:postgresql://${container.host}:${container.port(5432)}/postgres"
  }
```

The function receives the started container. It can run commands in it (`container.exec(...)`) before handing over
the value. If it throws, the container is stopped and the suite fails with the reason. Define such a service once, in
an object the suites share: two definitions with the same name and `ContainerSpec` are one container, whatever their
functions return. [Your own container](docs/containers.md) covers every option, and how to reach a Testcontainers
setting that `ContainerSpec` does not have.

## Docker

Testcontainers finds Docker on its own: the local socket on Linux and macOS, Docker Desktop on Windows, or
`DOCKER_HOST` when it is set. When Docker runs inside WSL and the tests run on Windows, either run the tests in WSL
too, or point the suites at services started there with `orExternal`.

## Documentation

| Guide | Read it when you want to |
| --- | --- |
| [Getting started](docs/getting-started.md) | add the modules and write the first suite |
| [Ready-made services](docs/services.md) | know what `MongoDB`, `ClickHouse`, `Valkey`, `OpenSearch` and `SurrealDB` start and hand over |
| [Your own container](docs/containers.md) | describe any image, and say when it is ready |
| [Lifetimes and sharing](docs/sharing.md) | know when a container starts and stops, and which suites share it |
| [Test frameworks](docs/frameworks.md) | use `scalatest`, `munit`, `weaver` or `zio-test`, with one service or several |
| [Runtimes](docs/runtimes.md) | use a service from `cats-effect`, `ZIO`, `Kyo`, `rapid` or `ox` code |
| [Coming from testcontainers-scala](docs/coming-from-testcontainers-scala.md) | move suites one at a time, or share a `testcontainers-scala` container |
| [Failures](docs/failures.md) | read a failure and know how each framework reports it |
| [CI and running services](docs/ci.md) | run the same suites where the databases already run, or where Docker is elsewhere |

[COMPATIBILITY.md](COMPATIBILITY.md) lists the supported versions, and [CHANGELOG.md](CHANGELOG.md) the changes per
release.

## Requirements

`Scala 3.9` or newer and Docker. The artifacts run on `Java 17` or newer, except `testkit4s-rapid` and
`testkit4s-ox`, which need `Java 21` because `rapid` and `ox` do, and `testkit4s-kyo`, which needs `Java 25` because
`Kyo` does.

## Limitations

* **Containers only start through Testcontainers.** There is no Docker Compose and no Kubernetes.
* **One JVM, one registry.** Suites share a service inside one test JVM. With `Test / fork := true` that is one
  container per subproject, not one per build.
* **Five ready-made services.** Everything else is a `ContainerSpec` of a few lines, like the `postgres` above.
* **No data isolation.** Suites that share a container see each other's data unless they keep to names of their own.
* **A container is not kept between runs.** Every run starts its containers. For a quick loop on a laptop, start the
  services once yourself and point the suites at them with `orExternal`.

## How it compares

`testkit4s` is built on [Testcontainers for Java](https://java.testcontainers.org) and starts every container through
it. What it adds is the layer between a container and a Scala test run. The table follows each project's own
documentation as of December 2026.

| | `testkit4s` | [`testcontainers-scala`](https://github.com/testcontainers/testcontainers-scala) | Testcontainers for Java, by hand |
| --- | --- | --- | --- |
| **One container for every suite of a run** | built in: a registry per test JVM | a container lives for one suite or one test; its guide describes no sharing between suites | the singleton pattern: a static field in a base class, with "no special support" |
| **Test frameworks** | `scalatest`, `munit`, `weaver`, `zio-test` | `ScalaTest`, `MUnit` | `JUnit` and `Spock`; from Scala, your own `beforeAll` |
| **Effect runtimes** | `cats-effect`, `ZIO`, `Kyo`, `rapid`, `ox` | none in its guide; [`testcontainers-for-zio`](https://github.com/scottweaver/testcontainers-for-zio) adds layers for five containers | none |
| **Ready-made containers** | `MongoDB`, `ClickHouse`, `Valkey`, `OpenSearch`, `SurrealDB` | many more, among them `MongoDB`, `ClickHouse`, `Redis`, `PostgreSQL` and `Kafka` | the Java modules |
| **A service that already runs** | `orExternal` | yours to write | yours to write |
| **A container that did not start** | the reason and the container's last lines in the failure | Testcontainers' exception | Testcontainers' exception; the container's output goes to the log |

Choose `testcontainers-scala` when you need one of its many modules and a container per suite is fine. Choose
`testkit4s` when many suites need the same few services, when the suites are written for several frameworks or
runtimes, or when the same suites also have to run against databases that a pipeline provides. The two can be used in
one build: `ContainerSpec` describes any image, and `Service` wraps anything that starts and stops.
[Coming from testcontainers-scala](docs/coming-from-testcontainers-scala.md) shows how.

## Adopters

* [Sendline](https://sendline.now)

Do your tests run on testkit4s? Open a pull request adding your company to this list.

## Contributing

Bug reports and pull requests are welcome. See [CONTRIBUTING.md](CONTRIBUTING.md). This project follows the
[Contributor Covenant](CODE_OF_CONDUCT.md). Report security issues as [SECURITY.md](SECURITY.md) says, not in a public
issue.

## License

Apache 2.0 — see [LICENSE](LICENSE).
