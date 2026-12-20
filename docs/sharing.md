# Lifetimes and sharing

[← back to the guides](README.md)

When a service starts and stops, which suites share it, and what sharing asks of the tests.

* [One registry per JVM](#one-registry-per-jvm)
* [What makes two services the same](#what-makes-two-services-the-same)
* [Lifetimes](#lifetimes)
* [Shared data](#shared-data)
* [Another view of a service](#another-view-of-a-service)
* [Forked and unforked tests](#forked-and-unforked-tests)
* [Leases](#leases)

## One registry per JVM

Every way of asking for a service ends in `Services.acquire`: `ServiceSuite`, `ServiceFixture`, `ServiceIOSuite`,
`ServiceSpec`, and the `resource`, `scoped`, `layer` and `use` of the runtime modules. `Services` keeps one registry
for the JVM. The first request for a service starts it, and every later request gets the same running instance.

Suites that ask at the same moment still start one: the second waits for the first one's start and gets its result.
Different services start side by side.

If the start fails, every waiting suite fails with the reason, and the failure is remembered for the run. A suite
that asks later fails at once with `it failed to start earlier in this run:` and the first reason. It does not start
the container again, so one broken image costs one startup timeout, not one per suite. `Services.stopAll()` forgets
the failure together with everything that runs.

## What makes two services the same

Two services are the same when their keys are equal.

| service | key |
| --- | --- |
| `MongoContainer`, `ClickHouseContainer`, `ValkeyContainer` | the image, the startup timeout and, for `MongoDB`, the replica set |
| `ContainerService(name, spec)(f)` | the name and the whole `ContainerSpec` |
| `Service(name, key)(...)` | the key you give |
| `service.map(f)`, `service.orExternal(...)` | the key of `service` |

So `MongoContainer.default` and `MongoContainer()` are one container. `MongoContainer.default.withImage("mongo:7.0")`
is a second, and `MongoContainer.singleNodeReplicaSet` a third.

## Lifetimes

| lifetime | starts | stops |
| --- | --- | --- |
| `Lifetime.Run` (default) | the first time any suite asks | when the JVM exits |
| `Lifetime.Suite` | the first time any suite asks | when the last suite holding it lets go |

```scala
import org.scalatest.wordspec.AnyWordSpec

import testkit4s.Lifetime
import testkit4s.testcontainers.ClickHouseContainer
import testkit4s.framework.scalatest.ServiceSuite

final class ReportsSpec extends AnyWordSpec, ServiceSuite:

  private val clickHouse = service(ClickHouseContainer.default, Lifetime.Suite)

  "Reports" should {
    "be counted" in {
      assert(clickHouse().httpPort > 0)
    }
  }
```

`Lifetime.Run` is the default because it is what makes a run fast. `Lifetime.Suite` is for a service that few suites
need and that is heavy to keep, or for a suite that must leave nothing behind.

`Lifetime.Suite` still shares. Two suites that hold the service at the same time have one container, and it stops
when both have let go. If they run one after the other, the second starts a new one.

The two can be mixed. As soon as one holder asks for `Lifetime.Run`, the service stays until the JVM exits, whatever
the others asked for.

At the end of the run the services stop in the reverse order of starting. If the JVM is killed, Testcontainers' own
cleanup container removes them.

## Shared data

A shared container means shared data. A suite that counts every document in `orders` sees the documents of every
other suite that wrote there. Keep each suite to names of its own:

* a database or a collection named after the suite in `MongoDB`,
* a database or a table per suite in `ClickHouse`,
* a key prefix per suite in `Valkey`.

A suite that needs an empty server can ask for one that nobody shares:

```scala
import testkit4s.testcontainers.{ContainerService, MongoContainer}

val ownMongo = ContainerService("mongo for the migration suite", MongoContainer.default.spec)(container =>
  s"mongodb://${container.host}:${container.port(MongoContainer.port)}"
)
```

Its name is its own, so its key is too.

## Another view of a service

```scala
import testkit4s.Service
import testkit4s.testcontainers.ClickHouseContainer

val httpUrl: Service[String] = ClickHouseContainer.default.map(_.httpUrl)
```

`map` keeps the key, so `httpUrl` and `ClickHouseContainer.default` are one container. The function runs every time
the mapped service is acquired, once per suite and not once per run. Keep it to a projection. A client built there
is built for every suite and is not closed by `testkit4s`.

## Forked and unforked tests

A service on `Lifetime.Run` stops when its JVM exits.

* With `Test / fork := true`, that JVM is the forked one. The containers are gone when `sbt test` returns. sbt forks
  one JVM per subproject, so each subproject has its own containers.
* Without a fork, the JVM is sbt. The containers stay until sbt exits. Every `test` in that session loads the tests
  in a new class loader with a new registry, so every run adds containers.

Fork the tests that use containers.

## Leases

Under every module is a `Lease`:

```scala
import testkit4s.{Lifetime, Services}
import testkit4s.testcontainers.ValkeyContainer

val lease = Services.acquire(ValkeyContainer.default, Lifetime.Suite)
try println(lease.value.uri)
finally lease.close()
```

`close` lets go once, however often it is called. `Services.running` lists the keys of the services that are
running, and `Services.stopAll()` stops them all. Neither is needed in a normal suite.
