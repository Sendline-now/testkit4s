# CI and running services

[← back to the guides](README.md)

Running the same suites where Docker is somewhere else, or where the databases already run.

* [Where Docker is found](#where-docker-is-found)
* [A service that is already running](#a-service-that-is-already-running)
* [Reading the address](#reading-the-address)
* [GitHub Actions](#github-actions)
* [Docker inside WSL](#docker-inside-wsl)
* [What stays behind](#what-stays-behind)

## Where Docker is found

`testkit4s-testcontainers` starts containers through Testcontainers, which finds Docker on its own: the local socket
on Linux and macOS, Docker Desktop on Windows, or the address in `DOCKER_HOST`. Its other settings, such as
`~/.testcontainers.properties` and a private registry's credentials, work as they do in any Testcontainers project.

When Docker cannot be reached, every suite that needs a container fails and says so. Nothing is skipped.

## A service that is already running

```scala
import testkit4s.testcontainers.{Mongo, MongoContainer, Valkey, ValkeyContainer}

object TestServices:

  val mongo  = MongoContainer.singleNodeReplicaSet.orExternal("ORDERS_MONGO_URI")(Mongo(_))
  val valkey = ValkeyContainer.default.orExternal("ORDERS_VALKEY_URI")(Valkey.fromUri)
```

`orExternal(variable)(read)` decides when the suite asks:

* With the variable set and not blank, the suite gets `read(value)`. No container starts and Docker is not needed.
  Spaces and line ends around the value are dropped first, as a secret pasted into a pipeline often ends with one.
* Without it, the container starts as usual.

The suites do not change. On a laptop they start containers, and in a pipeline that provides databases they use
those. A service that is already running is never stopped by `testkit4s`, and it is not listed in
`Services.running`.

An address that cannot be read fails the suite with the variable's name. It is not ignored in favour of a
container, because a pipeline that sets the variable means it.

## Reading the address

`read` turns the variable's value into what the suites expect:

| service | `read` | the value it takes |
| --- | --- | --- |
| `MongoContainer` | `Mongo(_)` | a connection string, as it is |
| `ValkeyContainer` | `Valkey.fromUri` | a `redis://` or `rediss://` address |
| `ClickHouseContainer` | `ClickHouse.fromUri` | `clickhouse://host:port`, `tcp://host:port` or `http://host:port` |
| `OpenSearchContainer` | `OpenSearch(_)` | the URL, as it is |
| `SurrealContainer` | `Surreal.fromUri` | `ws://host:port` or `http://host:port` |

[Ready-made services](services.md) says what each of them makes of the address.

```scala
import testkit4s.testcontainers.{ClickHouse, ClickHouseContainer}

val clickHouse = ClickHouseContainer.default.orExternal("REPORTS_CLICKHOUSE_URI")(ClickHouse.fromUri)
```

A ClickHouse address names one port, and the handle has two. `clickhouse://` and `tcp://` name the native port, and
`http://` names the HTTP port. The other one is ClickHouse's standard port, 8123 or 9000. The user and the password
are those of the address, as in `clickhouse://reader:secret@host:9000`, and `default` with no password otherwise.
When the variable holds only a port, build the address around it:

```scala
import testkit4s.testcontainers.{ClickHouse, ClickHouseContainer}

val clickHouse =
  ClickHouseContainer.default.orExternal("REPORTS_CLICKHOUSE_PORT")(port => ClickHouse.fromUri(s"clickhouse://localhost:$port"))
```

For a server where both ports differ from the standard ones, or for a value of your own, write the function and
build `ClickHouse(host, nativePort, httpPort, user, password)` yourself.

An exception from `read` becomes a `ServiceUnavailable` that names the variable.

The environment is read through `Environment.system`. A test of your own setup can pass another one:
`orExternal("ORDERS_MONGO_URI", Environment.of("ORDERS_MONGO_URI" -> "mongodb://db:27017"))(Mongo(_))`.

## GitHub Actions

`ubuntu-latest` runners have Docker, so the suites start their containers with no setup:

```yaml
- name: Integration tests
  run: sbt it/test
```

With service containers, pass their addresses and the suites start nothing:

```yaml
services:
  mongo:
    image: mongo:8.2
    ports: ["27017:27017"]
steps:
  - name: Integration tests
    run: sbt it/test
    env:
      ORDERS_MONGO_URI: mongodb://localhost:27017
```

## Docker inside WSL

On Windows with Docker Engine inside WSL and no Docker Desktop, Testcontainers on Windows does not find the engine.
Either run sbt inside WSL from a checkout on the Linux file system, or start the services in WSL and give the suites
their addresses with `orExternal`.

## What stays behind

Nothing, in a forked test run. Containers stop when the test JVM exits, and if that JVM is killed, Testcontainers'
cleanup container removes them soon after. Where that cleanup container is switched off with
`TESTCONTAINERS_RYUK_DISABLED=true`, a JVM that exits still stops its containers, and one that is killed leaves them.
Every container carries the label `testkit4s.service` with the service's name:

```bash
docker ps --filter label=testkit4s.service
```
