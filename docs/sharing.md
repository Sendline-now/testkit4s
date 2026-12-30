# Lifetimes and sharing

[← back to the guides](README.md)

When a service starts and stops, which suites share it, and what sharing asks of the tests.

* [One registry per JVM](#one-registry-per-jvm)
* [What makes two services the same](#what-makes-two-services-the-same)
* [Lifetimes](#lifetimes)
* [A service that died](#a-service-that-died)
* [Shared data](#shared-data)
* [A server of your own](#a-server-of-your-own)
* [Another view of a service](#another-view-of-a-service)
* [Forked and unforked tests](#forked-and-unforked-tests)
* [Leases](#leases)

## One registry per JVM

Every way of asking for a service ends in `Services.acquire`: `ServiceSuite`, `ServiceFixture`, `ServiceIOSuite`,
`ServiceSpec`, and the `resource`, `scoped`, `layer`, `use` and `lease` of the runtime modules. `Services` keeps one
registry for the JVM. The first request for a service starts it, and every later request gets the same running instance.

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
| a ready-made service | all its fields: the image and the startup timeout, the replica set and the arguments of `MongoDB`, the user and the password of `ClickHouse` |
| `ContainerService(name, spec)(f)` | the name and the whole `ContainerSpec` |
| `Service(name)(...)` | the name |
| `Service(name, key)(...)` | the key you give |
| `service.map(f)`, `service.orExternal(...)` | the key of `service` |
| `service.instance(label)` | the key of `service` and the label |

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

When the JVM exits, everything that still runs is stopped in the reverse order of starting, also a `Lifetime.Suite`
service that a suite never let go of. A service that is starting at that moment is interrupted and waited for, for
10 seconds at most. If the JVM is killed, Testcontainers' own cleanup container removes the containers.

## A service that died

A container can be killed in the middle of a run: by the kernel for its memory, by a test, by someone at the
keyboard. Every time a suite asks for a service that runs, the registry asks the service whether it is alive. For a
container that is one question to Docker. A dead one is stopped and started again, and the suites that ask at that
moment wait for the one new start. How the old one ended goes to the error stream, at the latest when the run ends:

```text
testkit4s: valkey stopped by itself during the run: valkey/valkey:8.1.13-alpine exited with code 137
```

The container's last lines follow, and a container that the kernel killed for its memory says so.

The check runs when a suite asks, not while its tests run. A suite that already holds the dead service keeps its
address, and its remaining tests fail with what their client reports. The new container is empty.

## Shared data

A shared container means shared data. A suite that counts every document in `orders` sees the documents of every
other suite that wrote there. Keep each suite to names of its own:

* a database or a collection per suite in `MongoDB`,
* a database or a table per suite in `ClickHouse`,
* an index per suite in `OpenSearch`, a namespace or a database in `SurrealDB`,
* a key prefix per suite in `Valkey`.

`Names.unique(prefix)` makes such a name: the prefix, an underscore and ten random characters of `a` to `z` and `0`
to `9`. With a prefix in lower case, every database above takes it as a name.

```scala
import testkit4s.Names

val database = Names.unique("orders") // orders_k3v09xq1ha
```

The name is new in every run, so it is also free on a server that outlives the run, as one behind
[`orExternal`](ci.md#a-service-that-is-already-running) does. Nothing drops what was written under it.

## A server of your own

A suite that restarts the server, changes its settings or fills it up should not share it:

```scala
import testkit4s.testcontainers.MongoContainer

val migrations = MongoContainer.default.instance("migrations")
```

`instance(label)` is the same service under another key: one more container with the same settings, named
`mongo (migrations)` in messages. Suites that ask for the same label share it, so put the suite's name there. With
`Lifetime.Suite` it stops when the suite ends.

Call `instance` before `map` and `orExternal`. With an address from the environment every instance is that one
server.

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

* With `Test / fork := true`, that JVM is the forked one. sbt does not wait for it to exit, so the last containers
  disappear a second or two after `sbt test` returns. sbt forks one JVM per subproject, so each subproject has its own
  containers.
* Without a fork, the JVM is sbt, and every `test` in that session loads the tests in a new class loader with a new
  registry. The first request of a run stops what the run before it left and no longer holds, so the containers of
  one run stay until the next run or until sbt exits. Two runs do not share a container.
  Subprojects tested at the same time in that JVM look like two runs to each other: one may stop a container that no suite
  of the other holds at that moment, and the next suite that asks gets a new one.

Fork the tests that use containers. The same holds for any runner that keeps a JVM between runs.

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
