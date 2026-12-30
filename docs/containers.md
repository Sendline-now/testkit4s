# Your own container

[← back to the guides](README.md)

Describing any image as a service: what to start, when it is ready, and what the suite gets.

* [A service from an image](#a-service-from-an-image)
* [ContainerSpec](#containerspec)
* [When the container is ready](#when-the-container-is-ready)
* [Preparing the value](#preparing-the-value)
* [What ContainerSpec has no word for](#what-containerspec-has-no-word-for)
* [Define a service once](#define-a-service-once)
* [A service that is not a container](#a-service-that-is-not-a-container)

## A service from an image

```scala
import testkit4s.Service
import testkit4s.testcontainers.{ContainerService, ContainerSpec, Readiness}

object TestServices:

  val ordersDb: Service[String] =
    ContainerService("orders-db", ContainerSpec(
      image = "postgres:18-alpine",
      ports = List(5432),
      env = Map("POSTGRES_PASSWORD" -> "orders"),
      readiness = Readiness.LogLine("database system is ready to accept connections", times = 2),
    )) { container =>
      s"jdbc:postgresql://${container.host}:${container.port(5432)}/postgres"
    }
```

`ContainerService(name, spec)(prepare)` is a `Service` like the ready-made ones: it starts once, is shared by every
suite that asks for it, and fails with a reason. The name appears in failure messages and in the container's
`testkit4s.service` label.

## ContainerSpec

| field | default | what it is |
| --- | --- | --- |
| `image` | | the image and its tag; pin the tag |
| `ports` | none | ports inside the container; Docker maps each to a free port outside |
| `env` | none | environment variables |
| `command` | the image's own | the command, one element per argument |
| `readiness` | `Readiness.Ports` | when the container counts as ready |
| `startupTimeout` | 2 minutes | how long to wait for that; pulling the image is not counted |

`withPorts`, `withEnv`, `withCommand`, `readyWhen` and `withStartupTimeout` return a changed copy.

## When the container is ready

| readiness | ready when |
| --- | --- |
| `Readiness.Ports` | every port in `ports` accepts connections |
| `Readiness.LogLine(pattern, times)` | `times` lines of the log have matched the regular expression |
| `Readiness.Http(port, path, status)` | `GET path` on that port answers with `status`, 200 by default |
| `Readiness.Command(shell)` | the shell command exits with 0 inside the container |

An open port is often not enough. A database may listen before it accepts queries, and `postgres` starts twice: once
to initialise and once for real, which is why the example waits for its line two times. Prefer a condition that the
service itself reports.

`LogLine` looks for the pattern inside each line, so `"Ready to accept connections"` is enough. A pattern with `.*`
on both sides, as Testcontainers itself needs it, matches the same lines.

A container that exits while it is waited for fails at once, with its exit code and its last lines. One that never
becomes ready fails when `startupTimeout` ends. [Failures](failures.md) has both messages.

## Preparing the value

The function gets a `StartedContainer`:

| member | what it gives |
| --- | --- |
| `host` | the host to connect to from the tests |
| `port(exposed)` | the port outside for a port inside |
| `exec(command*)` | runs a command in the container and returns `Exec(exitCode, stdout, stderr)` |
| `logs` | everything the container has logged |
| `id` | the container's id |

It runs once, after the container is ready and before any suite gets the value. Use it for setup that belongs to the
service and not to one suite, such as creating a database or a user:

```scala
import testkit4s.{Service, ServiceUnavailable}
import testkit4s.testcontainers.{ContainerService, ContainerSpec, Readiness}

val ordersDb: Service[String] =
  ContainerService("orders-db with a schema", ContainerSpec(
    image = "postgres:18-alpine",
    ports = List(5432),
    env = Map("POSTGRES_PASSWORD" -> "orders"),
    readiness = Readiness.LogLine("database system is ready to accept connections", times = 2),
  )) { container =>
    val created = container.exec("psql", "-U", "postgres", "-c", "CREATE DATABASE orders")
    if !created.succeeded
    then throw ServiceUnavailable("orders-db with a schema", s"CREATE DATABASE failed: ${created.stderr.trim}")
    s"jdbc:postgresql://${container.host}:${container.port(5432)}/orders"
  }
```

If the function throws, the container is stopped and the suite fails. A `ServiceUnavailable` reaches the suite as it
is. Any other exception becomes the cause of one, and its message becomes the reason.

## What ContainerSpec has no word for

`ContainerSpec` covers what most services need. For the rest, `ContainerService` takes a function on the
Testcontainers container. It runs after the spec is applied and before the container starts:

```scala
import org.testcontainers.images.builder.Transferable

import testkit4s.testcontainers.{ContainerService, ContainerSpec, Readiness}

val ordersDb =
  ContainerService(
    "orders-db with a table",
    ContainerSpec(
      image = "postgres:18-alpine",
      ports = List(5432),
      env = Map("POSTGRES_PASSWORD" -> "orders"),
      readiness = Readiness.LogLine("database system is ready to accept connections", times = 2),
    ),
    _.withCopyToContainer(Transferable.of("CREATE TABLE orders (id int PRIMARY KEY);"), "/docker-entrypoint-initdb.d/orders.sql"),
  )(container => s"jdbc:postgresql://${container.host}:${container.port(5432)}/postgres")
```

A file, a network with an alias, a tmpfs, a wait strategy of Testcontainers: whatever `GenericContainer` can be told
goes there. What the function sets wins over the spec. The container still fails at once when it exits, whatever it
waits for.

The function is not part of what makes two services the same, so a service with one gets a name of its own. This
is the one place where a suite depends on Testcontainers' own API, which changes with its major versions.

## Define a service once

Two services are the same container when their names and their `ContainerSpec`s are equal. The functions are not
compared. So define a service in one place, an object that the suites share, as `TestServices` above. Two
definitions with the same name and spec whose functions return different types would hand the second suite the first
one's value.

For another view of a service, use `map`: `TestServices.ordersDb.map(url => url.replace("jdbc:", ""))` shares the
container and is safe.

## A service that is not a container

`Service` does not know about Docker. Anything that starts and stops can be shared the same way:

```scala
import java.net.InetSocketAddress

import com.sun.net.httpserver.HttpServer

import testkit4s.{Running, Service}

val stub: Service[Int] =
  Service("payments stub") {
    val server = HttpServer.create(InetSocketAddress("localhost", 0), 0)
    server.start()
    Running(server.getAddress.getPort)(server.stop(0))
  }
```

Two services with one name are the same service. `Service(name, key)` takes a key that differs from the name.

A service that can die while the run goes on tells the registry so. `Running` is a trait with `value`, `stop()` and
`alive`, which is `true` unless you say otherwise:

```scala
import testkit4s.{Running, Service}

val worker: Service[Process] =
  Service("worker") {
    val process = ProcessBuilder("bin/worker").start()
    new Running[Process]:
      val value: Process          = process
      def stop(): Unit            = process.destroy()
      override def alive: Boolean = process.isAlive
  }
```

[Lifetimes and sharing](sharing.md#a-service-that-died) says what the registry does with the answer.
