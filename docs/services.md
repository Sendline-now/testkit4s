# MongoDB, ClickHouse and Valkey

[← back to the guides](README.md)

What each ready-made service starts, when it counts as ready, and what it hands to the suite.

* [The defaults](#the-defaults)
* [MongoDB](#mongodb)
* [ClickHouse](#clickhouse)
* [Valkey](#valkey)
* [Another image or a longer wait](#another-image-or-a-longer-wait)
* [A variant of a ready-made service](#a-variant-of-a-ready-made-service)

## The defaults

| service | image | ready when | value |
| --- | --- | --- | --- |
| `MongoContainer.default` | `mongo:8.2` | the log says `waiting for connections` | `Mongo(uri)` |
| `MongoContainer.singleNodeReplicaSet` | `mongo:8.2` | the replica set has a writable primary | `Mongo(uri)` |
| `ClickHouseContainer.default` | `clickhouse/clickhouse-server:26.8.67.13` | `GET /ping` answers 200 | `ClickHouse(host, nativePort, httpPort, user, password)` |
| `ValkeyContainer.default` | `valkey/valkey:8.1.10-alpine` | the log says `Ready to accept connections` | `Valkey(host, port)` |

Each default image is pinned to a version, so a run today and a run next month test against the same server.

## MongoDB

```scala
import testkit4s.testcontainers.MongoContainer

val standalone = MongoContainer.default
val replicaSet = MongoContainer.singleNodeReplicaSet
val named      = MongoContainer.default.asReplicaSet("orders")
val older      = MongoContainer.default.withImage("mongo:7.0")
```

`MongoContainer.default` is a standalone server. It is the quickest to start and is enough for reads and writes.

`MongoContainer.singleNodeReplicaSet` starts `mongod --replSet rs0`, runs `rs.initiate` in the container and waits
until the node is a writable primary. Transactions and change streams need a replica set, and they work from the
first test. If no primary is elected within the startup timeout, the suite fails and says so.

The value is `Mongo(uri)`, for example `mongodb://localhost:32768/?directConnection=true`. `directConnection=true`
is there for a reason: the replica set knows its member as `localhost:27017`, the address inside the container, and
a driver that discovers members would try that address from outside. With a direct connection the driver talks to
the mapped port and still runs transactions.

The standalone server and the replica set are two different services, so a run that uses both has two containers.

## ClickHouse

```scala
import testkit4s.testcontainers.ClickHouseContainer

val clickHouse = ClickHouseContainer.default
val httpUrl    = ClickHouseContainer.default.map(_.httpUrl)
```

The value is `ClickHouse(host, nativePort, httpPort, user, password)`. `nativePort` is the mapped port of the native
protocol (9000 in the container) and `httpPort` that of the HTTP interface (8123). `httpUrl` is
`http://<host>:<httpPort>`. For a server that already runs, `ClickHouse.fromUri` reads the value from an address;
[CI and running services](ci.md#reading-the-address) shows it.

The user is `default` with an empty password. The official image closes network access for `default` unless it is
told otherwise, so the container starts with `CLICKHOUSE_SKIP_USER_SETUP=1`. That is right for a test server and
wrong for anything else.

## Valkey

```scala
import testkit4s.testcontainers.{Valkey, ValkeyContainer}

val valkey  = ValkeyContainer.default
val running = Valkey.fromUri("redis://cache.internal:6379")
```

The value is `Valkey(host, port)`, and `uri` is `redis://<host>:<port>`, the form that Redis clients accept.
`Valkey.fromUri` reads such an address back, which is what [`orExternal`](ci.md) needs. Without a port in the
address it takes 6379.

## Another image or a longer wait

```scala
import scala.concurrent.duration.*

import testkit4s.testcontainers.{ClickHouseContainer, MongoContainer}

val mongo      = MongoContainer(image = "mongo:7.0", startupTimeout = 5.minutes)
val clickHouse = ClickHouseContainer.default.withImage("clickhouse/clickhouse-server:25.12")
```

Every ready-made service is a case class with `image` and `startupTimeout`. The startup timeout is two minutes, and
one minute for `Valkey`. It does not include pulling the image.

A service with another image or timeout is another service. `MongoContainer.default` and
`MongoContainer.default.withImage("mongo:7.0")` are two containers.

## A variant of a ready-made service

`spec` gives the `ContainerSpec` a service starts with. Change it and wrap it again when a ready-made service is
almost what you need:

```scala
import testkit4s.testcontainers.{ContainerService, Valkey, ValkeyContainer}

val cacheWithPassword =
  ContainerService("valkey with a password", ValkeyContainer.default.spec.withCommand("valkey-server", "--requirepass", "secret")) { container =>
    Valkey(container.host, container.port(ValkeyContainer.port))
  }
```

[Your own container](containers.md) explains `ContainerSpec` and `ContainerService`.
