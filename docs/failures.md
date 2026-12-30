# Failures

[← back to the guides](README.md)

What a service that cannot start looks like, and how each test framework reports it.

* [Never a skip](#never-a-skip)
* [Reading the message](#reading-the-message)
* [How each framework reports it](#how-each-framework-reports-it)
* [Catching it in your own code](#catching-it-in-your-own-code)
* [A start that is interrupted](#a-start-that-is-interrupted)
* [A value read too early](#a-value-read-too-early)
* [A value read too late](#a-value-read-too-late)

## Never a skip

A suite that cannot get its service fails. It is not canceled, ignored or assumed away, and `sbt test` exits
non-zero. A canceled test looks fine in a summary line, and a group of them can stop running for months before
anyone counts.

## Reading the message

Every failure to start is a `ServiceUnavailable`. Its message is `<service> is unavailable: <reason>`, and
`service` and `reason` are fields.

**Docker is not there.**

```text
mongo is unavailable: Docker is not reachable; start it, or set DOCKER_HOST to the address it listens on
```

**Docker is there, and Testcontainers cannot use it.** The reason is what Testcontainers failed with, here its own
cleanup container that could not be pulled.

```text
mongo is unavailable: Testcontainers could not use Docker: Status 404: {"message":"pull access denied for mirror.internal/ryuk, repository does not exist or may require 'docker login'"}
```

**The image cannot be pulled.** The reason is the registry's answer.

```text
mongo is unavailable: mongo:8.22 did not start: Status 404: {"message":"failed to resolve reference \"docker.io/library/mongo:8.22\": docker.io/library/mongo:8.22: not found"}
```

**The container exited.** The reason has the exit code, and the container's last lines follow. This is reported as
soon as the container is gone, not when the startup timeout ends.

```text
orders-db is unavailable: postgres:18-alpine did not start: Wait strategy failed. Container exited with code 1
The container's last lines:
  Error: Database is uninitialized and superuser password is not specified.
         You must specify POSTGRES_PASSWORD to a non-empty value for the
         superuser. For example, "-e POSTGRES_PASSWORD=password" on "docker run".
```

**The container never got ready.** The reason says what was waited for. The last lines usually show how far the
service got. A pattern that the service never logs is the common cause.

```text
cache is unavailable: valkey/valkey:8.1.13-alpine did not start: no line of its log matched 'Ready to accept connection\.' within 1 minute
The container's last lines:
  7:M 19 Dec 2026 14:18:09.063 * Running mode=standalone, port=6379.
  7:M 19 Dec 2026 14:18:09.063 * Server initialized
  7:M 19 Dec 2026 14:18:09.063 * Ready to accept connections tcp
```

At most the last 20 lines are shown. A container that logged nothing says so.

**The service's own setup failed.** `MongoContainer.singleNodeReplicaSet` reports `rs.initiate failed: ...` or
`no primary was elected within 2 minutes`. What the function of a `ContainerService` throws is the reason, as
[Your own container](containers.md#preparing-the-value) says.

**An address from the environment cannot be read.**

```text
valkey is unavailable: CACHE_URI does not name a usable valkey: requirement failed: cache.internal names no host
```

When the service was built with `orExternal`, the way out follows the reason:

```text
mongo is unavailable: Docker is not reachable; start it, or set DOCKER_HOST to the address it listens on
Or set ORDERS_MONGO_URI to use one that is already running.
```

When the container ran, its last lines come after that line, so the way out stays next to the reason.

**The service already failed in this run.** A start that failed is not tried again. Every later request for the
same service fails at once, with the reason of the first:

```text
mongo is unavailable: it failed to start earlier in this run: mongo:8.22 did not start: Status 404: {"message":"failed to resolve reference \"docker.io/library/mongo:8.22\": docker.io/library/mongo:8.22: not found"}
```

**The run is ending.** A suite that asks while the JVM exits gets no service, because nothing would stop it. A
suite whose service was stopped under it while it was starting, by the exit or by `Services.stopAll()`, fails the
same way:

```text
mongo is unavailable: the JVM is exiting, and nothing would stop a service that starts now
mongo is unavailable: it was stopped while it was starting
```

The exception that Testcontainers threw is the cause of the `ServiceUnavailable`, with its whole chain, also when
the message carries the `orExternal` hint or comes from an earlier failure. A container that failed to start is
removed. Nothing is left running.

A container that started and died later is not a failure to start.
[Lifetimes and sharing](sharing.md#a-service-that-died) says what happens then.

## How each framework reports it

| framework | a suite whose service cannot start |
| --- | --- |
| `scalatest` | is aborted. None of its tests is canceled, ignored or passed |
| `munit` | has one failure, in `beforeAll`. None of its tests runs |
| `weaver` | reports one error with the reason |
| `zio-test` with `ServiceSpec` | stops the `zio-test` run with the reason |
| `zio-test` with `provideLayerShared` | fails the tests of that spec |

All of them make `sbt test` fail.

That is every test of the suite, also the ones that never read the service. With `lazyService(...)` in `scalatest`
and `ServiceFixture.lazily(...)` in `munit` the service starts when a test first reads it, and then only the tests
that read it fail. [Test frameworks](frameworks.md#when-only-some-tests-need-a-service) shows both, and what to do
in `weaver` and `zio-test`.

`zio-test` differs because of how it runs. Its sbt runner builds the bootstrap layer of every spec before it runs
the first test, so a bootstrap layer that fails is an error of the run and not of one spec. `ServiceSpec` puts the
service in the bootstrap layer. If one broken service should fail only its own spec, provide the layer inside the
spec instead:

```scala
import zio.ZIO
import zio.test.*

import testkit4s.runtime.zio.layer
import testkit4s.testcontainers.{Mongo, MongoContainer}

object OrdersSpec extends ZIOSpecDefault:

  def spec =
    test("orders are kept") {
      ZIO.service[Mongo].map(mongo => assertTrue(mongo.uri.nonEmpty))
    }.provideLayerShared(MongoContainer.default.layer())
```

The container is shared either way. The registry does that, not the layer.

In `ServiceSuite`, services start in the order they were declared. When one fails, the ones before it are released
before the suite aborts. When one cannot be stopped at the end, the others are still released, and the suite fails
with the first failure.

## Catching it in your own code

In the runtime modules the failure arrives where that runtime keeps errors:

| runtime | where `ServiceUnavailable` arrives |
| --- | --- |
| `cats-effect` | raised in `F` |
| `ZIO` | the typed error of `ZIO[Scope, ServiceUnavailable, A]` |
| `Kyo` | `Abort[ServiceUnavailable]` |
| `rapid` | a failed `Task` |
| `ox` | thrown where `scoped` or `lease` is called |

Catch it to add context. Do not catch it to cancel the test.

## A start that is interrupted

A thread that is interrupted while it starts a service, or while it waits for another suite's start, gets an
`InterruptedException`: `mongo was interrupted while it was starting`. The container that was starting is removed.
An interrupt is not a failed start, so it is not remembered, and the next suite that asks starts the service again.

That is what a time limit does when it interrupts the test's thread, as `ThreadSignaler` does in `scalatest`, and
what a timeout does on `Kyo`, `rapid` and `ox`. On `cats-effect` and `ZIO` a timeout waits for the start instead.
[Runtimes](runtimes.md#a-timeout-around-a-start) has the details.

## A value read too early

`ServiceSuite` and `ServiceFixture` start their services in `beforeAll`. Reading one while the suite is being built
is a mistake in the test, and fails with an `IllegalStateException`:

```text
mongo is read before the suite started it; read it inside a test, not while the suite is built
```

Read the value inside a test, or in a `lazy val`. A service from `lazyService` or `ServiceFixture.lazily` follows
the same rule: it starts on the first read inside a test, not on a read while the suite is built.

## A value read too late

A read after the suite has ended, for example from a `Future` that outlived its test, fails with an
`IllegalStateException` as well:

```text
mongo is read after the suite ended and let go of it
```
