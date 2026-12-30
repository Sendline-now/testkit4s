# Ready-made services

[← back to the guides](README.md)

What each ready-made service starts, when it counts as ready, and what it hands to the suite.

* [The defaults](#the-defaults)
* [MongoDB](#mongodb)
* [ClickHouse](#clickhouse)
* [Valkey](#valkey)
* [OpenSearch](#opensearch)
* [SurrealDB](#surrealdb)
* [Another image or a longer wait](#another-image-or-a-longer-wait)
* [A variant of a ready-made service](#a-variant-of-a-ready-made-service)

## The defaults

| service | image | ready when | value |
| --- | --- | --- | --- |
| `MongoContainer.default` | `mongo:8.2` | the log says `waiting for connections` | `Mongo(uri)` |
| `MongoContainer.singleNodeReplicaSet` | `mongo:8.2` | the replica set has a writable primary | `Mongo(uri)` |
| `ClickHouseContainer.default` | `clickhouse/clickhouse-server:26.8.79.8` | `GET /ping` answers 200 | `ClickHouse(host, nativePort, httpPort, user, password)` |
| `ValkeyContainer.default` | `valkey/valkey:8.1.13-alpine` | the log says `Ready to accept connections` | `Valkey(host, port, uri)` |
| `OpenSearchContainer.default` | `opensearchproject/opensearch:3.10.1` | the cluster is at least yellow | `OpenSearch(url)` |
| `SurrealContainer.default` | `surrealdb/surrealdb:v4.0.2` | `GET /health` answers 200 | `Surreal(host, port, user, password)` |

Each default image is pinned to a version, so a run today and a run next month test against the same server.

## MongoDB

```scala
import testkit4s.testcontainers.MongoContainer

val standalone = MongoContainer.default
val replicaSet = MongoContainer.singleNodeReplicaSet
val named      = MongoContainer.default.asReplicaSet("orders")
val older      = MongoContainer.default.withImage("mongo:7.0")
val failPoints = MongoContainer.default.withArguments("--setParameter", "enableTestCommands=1")
```

`MongoContainer.default` is a standalone server. It is the quickest to start and is enough for reads and writes.

`MongoContainer.singleNodeReplicaSet` starts `mongod --replSet rs0`, runs `rs.initiate` in the container and waits
until the node is a writable primary. Transactions and change streams need a replica set, and they work from the
first test. If no primary is elected within the startup timeout, the suite fails and says so.

`withArguments` adds arguments to `mongod`, after those of the replica set.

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
val secured    = ClickHouseContainer.default.withCredentials("reports", "s3cret")
```

The value is `ClickHouse(host, nativePort, httpPort, user, password)`. `nativePort` is the mapped port of the native
protocol (9000 in the container) and `httpPort` that of the HTTP interface (8123). `httpUrl` is
`http://<host>:<httpPort>`. For a server that already runs, `ClickHouse.fromUri` reads the value from an address;
[CI and running services](ci.md#reading-the-address) shows it.

The user is `default` with an empty password. The official image closes network access for `default` unless it is
told otherwise, so the container starts with `CLICKHOUSE_SKIP_USER_SETUP=1`. That is right for a test server and
wrong for anything else.

`withCredentials(user, password)` starts the server with `CLICKHOUSE_USER` and `CLICKHOUSE_PASSWORD` instead, and the
value carries both. Use it when the suite tests how its client signs in.

## Valkey

```scala
import testkit4s.testcontainers.{Valkey, ValkeyContainer}

val valkey  = ValkeyContainer.default
val redis   = ValkeyContainer.default.withImage("redis:8.2.3-alpine")
val running = Valkey.fromUri("rediss://:s3cret@cache.internal:6380")
```

The value is `Valkey(host, port, uri)`. For a container `uri` is `redis://<host>:<port>`, the form that Redis clients
accept. `Valkey.fromUri` reads the host and the port from an address and keeps the address itself as `uri`, with its
scheme, password and database, which is what [`orExternal`](ci.md) needs. Without a port in the address it takes 6379.

A Redis image starts the same way and logs the same line, so `withImage` is all it takes.

## OpenSearch

```scala
import testkit4s.testcontainers.OpenSearchContainer

val openSearch = OpenSearchContainer.default
```

One node with `discovery.type=single-node`, a heap of 768 MB, and the security plugin switched off, so the suite
talks plain HTTP without a login. The value is `OpenSearch(url)`, for example `http://localhost:32770`.

It is ready when `/_cluster/health` reports yellow or green. The startup timeout is three minutes, because the
first start on a cold machine is slow.

## SurrealDB

```scala
import testkit4s.testcontainers.{Surreal, SurrealContainer}

val surreal = SurrealContainer.default
val running = Surreal.fromUri("ws://root:root@db.internal:8000")
```

The server runs in memory with the user `root` and the password `root`. The value is
`Surreal(host, port, user, password)`; `httpUrl` is `http://<host>:<port>` and `wsUrl` is `ws://<host>:<port>/rpc`.
`Surreal.fromUri` reads a `ws://` or an `http://` address, with `root`, `root` and port 8000 for what the address
does not name.

## Another image or a longer wait

```scala
import scala.concurrent.duration.*

import testkit4s.testcontainers.{ClickHouseContainer, MongoContainer}

val mongo      = MongoContainer(image = "mongo:7.0", startupTimeout = 5.minutes)
val clickHouse = ClickHouseContainer.default.withImage("clickhouse/clickhouse-server:25.12")
```

Every ready-made service is a case class with `image` and `startupTimeout`. The startup timeout is two minutes for
`MongoDB` and `ClickHouse`, three for `OpenSearch`, and one for `Valkey` and `SurrealDB`. It does not include pulling
the image.

A service with another image, timeout or setting is another service. `MongoContainer.default` and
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
