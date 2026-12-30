# Runtimes

[← back to the guides](README.md)

Acquiring a service from your own effect code. A test framework module is not needed for this.

* [When you need a runtime module](#when-you-need-a-runtime-module)
* [cats-effect](#cats-effect)
* [ZIO](#zio)
* [Kyo](#kyo)
* [rapid](#rapid)
* [ox](#ox)
* [A timeout around a start](#a-timeout-around-a-start)
* [Without a runtime](#without-a-runtime)

## When you need a runtime module

`ServiceSuite` and `ServiceFixture` need none. `testkit4s-weaver` and `testkit4s-zio-test` bring theirs. Add a
runtime module when a service is one part of a larger resource that your tests build, for example a `Resource` with
the client, the repositories and the application around it.

| module | import | what it adds to a `Service[A]` |
| --- | --- | --- |
| `testkit4s-cats` | `testkit4s.runtime.cats.*` | `resource[F]()`: `Resource[F, A]` and `lease[F]()`: `Resource[F, Lease[A]]` |
| `testkit4s-zio` | `testkit4s.runtime.zio.*` | `scoped()`: `ZIO[Scope, ServiceUnavailable, A]` and `layer()`: `ZLayer[Any, ServiceUnavailable, A]` |
| `testkit4s-kyo` | `testkit4s.runtime.kyo.*` | `scoped()`: `A < (Scope & Sync & Abort[ServiceUnavailable])` |
| `testkit4s-rapid` | `testkit4s.runtime.rapid.*` | `use()(f)`: `Task[B]` and `lease()`: `Task[Lease[A]]` |
| `testkit4s-ox` | `testkit4s.runtime.ox.*` | `scoped()`: `A` and `lease()`: `Lease[A]`, both inside a scope |

Every method takes the lifetime first, `Lifetime.Run` by default. Starting a container blocks a thread for seconds.
Each module runs it where its runtime runs blocking work.

Releasing lets go of the service. With `Lifetime.Run` the container stays for the next suite. With `Lifetime.Suite`
it stops when the last holder has released it.

## cats-effect

```scala
import cats.effect.{IO, Resource}

import testkit4s.runtime.cats.resource
import testkit4s.testcontainers.{Mongo, MongoContainer, Valkey, ValkeyContainer}

final case class Backends(mongo: Mongo, valkey: Valkey)

val backends: Resource[IO, Backends] =
  for
    mongo  <- MongoContainer.singleNodeReplicaSet.resource[IO]()
    valkey <- ValkeyContainer.default.resource[IO]()
  yield Backends(mongo, valkey)
```

`resource` needs a `Sync[F]`, so it works for any effect type with one, not only `IO`.

## ZIO

```scala
import zio.{ZIO, ZLayer}

import testkit4s.ServiceUnavailable
import testkit4s.runtime.zio.{layer, scoped}
import testkit4s.testcontainers.{ClickHouse, ClickHouseContainer, Mongo, MongoContainer}

val backends: ZLayer[Any, ServiceUnavailable, Mongo & ClickHouse] = MongoContainer.default.layer() ++ ClickHouseContainer.default.layer()

val httpUrl: ZIO[Any, ServiceUnavailable, String] = ZIO.scoped(ClickHouseContainer.default.scoped().map(_.httpUrl))
```

## Kyo

```scala
import kyo.*

import testkit4s.ServiceUnavailable
import testkit4s.runtime.kyo.scoped
import testkit4s.testcontainers.ValkeyContainer

val port: Int < (Async & Abort[ServiceUnavailable]) = Scope.run(ValkeyContainer.default.scoped().map(_.port))
```

`testkit4s-kyo` needs `Java 25`, as `Kyo` does.

## rapid

```scala
import rapid.Task

import testkit4s.runtime.rapid.use
import testkit4s.testcontainers.MongoContainer

val uri: Task[String] = MongoContainer.default.use()(mongo => Task(mongo.uri))
```

`use` releases the service when the task that `f` returns has finished, also when it failed. `testkit4s-rapid` needs
`Java 21`, as `rapid` does.

## ox

```scala
import ox.supervised

import testkit4s.runtime.ox.scoped
import testkit4s.testcontainers.MongoContainer

val uri: String =
  supervised {
    val mongo = MongoContainer.default.scoped()
    mongo.uri
  }
```

`scoped` needs an `Ox` scope, returns the running service, and gives it back when the scope ends, also when the scope
fails or is canceled. `lease` returns the `Lease` for code that lets go before the scope ends. `testkit4s-ox` needs
`Java 21`, as `ox` does.

## A timeout around a start

Starting a container takes seconds, and a test's time limit can end in the middle of it.

| runtime | a timeout that ends while the service starts |
| --- | --- |
| `cats-effect`, `ZIO` | waits until the start has ended, then lets go of the service |
| `Kyo`, `rapid`, `ox` | interrupts the start, and the container that was starting is removed |

On `cats-effect` and `ZIO` acquiring a resource cannot be canceled, so the timeout returns late, by up to the
service's startup timeout. With `Lifetime.Run` the container that finished starting stays for the next suite. On the
other three the next suite that asks starts the service again. In both cases nothing stays held.

## Without a runtime

`testkit4s-core` is enough when no effect type is involved:

```scala
import scala.util.Using

import testkit4s.Services
import testkit4s.testcontainers.MongoContainer

val uri: String = Using.resource(Services.acquire(MongoContainer.default))(_.value.uri)
```

`Services.acquire` blocks until the service runs and returns a `Lease`, which is `AutoCloseable`.
