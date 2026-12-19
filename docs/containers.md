# Your own container

[← back to the guides](README.md)

Describing any image as a service: what to start, when it is ready, and what the suite gets.

* [A service from an image](#a-service-from-an-image)
* [ContainerSpec](#containerspec)
* [When the container is ready](#when-the-container-is-ready)
* [Preparing the value](#preparing-the-value)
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
      readiness = Readiness.LogLine(".*database system is ready to accept connections.*", times = 2),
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
| `Readiness.LogLine(pattern, times)` | the log has matched the regular expression `times` times |
| `Readiness.Http(port, path, status)` | `GET path` on that port answers with `status`, 200 by default |
| `Readiness.Command(shell)` | the shell command exits with 0 inside the container |

An open port is often not enough. A database may listen before it accepts queries, and `postgres` starts twice: once
to initialise and once for real, which is why the example waits for its line two times. Prefer a condition that the
service itself reports.

`LogLine` is matched against each piece of output as the container writes it, usually a line, and the whole piece
has to match. So a pattern needs `.*` on both sides: `".*Ready to accept connections.*"`. A dot also matches a line
end.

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
    readiness = Readiness.LogLine(".*database system is ready to accept connections.*", times = 2),
  )) { container =>
    val created = container.exec("psql", "-U", "postgres", "-c", "CREATE DATABASE orders")
    if !created.succeeded
    then throw ServiceUnavailable("orders-db with a schema", s"CREATE DATABASE failed: ${created.stderr.trim}")
    s"jdbc:postgresql://${container.host}:${container.port(5432)}/orders"
  }
```

If the function throws, the container is stopped and the suite fails with that exception.

## Define a service once

Two services are the same container when their names and their `ContainerSpec`s are equal. The function is not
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
  Service("payments stub", "payments stub") {
    val server = HttpServer.create(InetSocketAddress("localhost", 0), 0)
    server.start()
    Running(server.getAddress.getPort)(server.stop(0))
  }
```

The first argument is the name and the second is the key that makes two services the same.
