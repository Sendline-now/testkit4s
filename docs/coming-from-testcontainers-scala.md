# Coming from testcontainers-scala

[← back to the README](../README.md) · [all guides](README.md)

`testcontainers-scala` and `testkit4s` both start containers through Testcontainers for Java. Images, ports, wait
conditions and the Docker setup stay as they are. What changes is who owns a container: in `testcontainers-scala` it
belongs to a suite or a test, in `testkit4s` to the whole test run.

That is also the part that needs care. A suite that always got an empty database now gets one that other suites have
written to. Read [What behaves differently](#what-behaves-differently) before moving a suite that counts rows or
creates tables.

Both libraries work in one build, so suites can move one at a time. A container that `testkit4s` has no ready service
for can stay a `testcontainers-scala` container and still be shared.

This page was checked against `testcontainers-scala` 0.44.1.

* [Side by side](#side-by-side)
* [Before you start](#before-you-start)
* [Both in one build](#both-in-one-build)
* [One suite at a time](#one-suite-at-a-time)
* [Keeping a testcontainers-scala module](#keeping-a-testcontainers-scala-module)
* [The calls](#the-calls)
* [What behaves differently](#what-behaves-differently)
* [munit](#munit)

## Side by side

`Orders` in these examples is a small class over the MongoDB driver. It takes a connection string and, in the second
column, the name of a database that only this suite uses.

### A container for a suite

`TestContainerForAll` has one definition and passes the container to `withContainers`. `ServiceSuite` has a handle
per service, which is read inside a test:

<table>
<tr><th width="50%">testcontainers-scala</th><th width="50%">testkit4s</th></tr>
<tr><td valign="top">

```scala testcontainers-scala
final class OrdersSpec
    extends AnyFunSuite, TestContainerForAll:

  override val containerDef: MongoDBContainer.Def =
    MongoDBContainer.Def(mongoImage)

  test("an order is kept") {
    withContainers { mongo =>
      val orders = Orders(mongo.replicaSetUrl)

      orders.add(7, "ann")
      assert(orders.customer(7) == "ann")
    }
  }
```

</td><td valign="top">

```scala testkit4s
final class OrdersSpec
    extends AnyFunSuite, ServiceSuite:

  private val mongo =
    service(MongoContainer.default)

  test("an order is kept") {
    val orders = Orders(mongo().uri, "orders_spec")

    orders.add(7, "ann")
    assert(orders.customer(7) == "ann")
  }
```

</td></tr>
</table>

The older `ForAllTestContainer`, with its `container` field, moves the same way.

### Several containers

There is no `and` and no `Containers` type. Each service is a line of its own. They start in the order of the lines:

<table>
<tr><th width="50%">testcontainers-scala</th><th width="50%">testkit4s</th></tr>
<tr><td valign="top">

```scala testcontainers-scala
final class CheckoutSpec
    extends AnyFunSuite, TestContainersForAll:

  override type Containers =
    MongoDBContainer and GenericContainer

  override def startContainers(): Containers =
    val mongo  = MongoDBContainer.Def(mongoImage).start()
    val valkey = valkeyDef.start()

    mongo and valkey

  test("checkout reaches both") {
    withContainers { case mongo and valkey =>
      assert(mongo.mappedPort(27017) > 0)
      assert(valkey.mappedPort(6379) > 0)
    }
  }
```

</td><td valign="top">

```scala testkit4s
final class CheckoutSpec
    extends AnyFunSuite, ServiceSuite:

  private val mongo  = service(MongoContainer.default)
  private val valkey = service(ValkeyContainer.default)

  test("checkout reaches both") {
    assert(mongo().uri.nonEmpty)
    assert(valkey().port > 0)
  }
```

</td></tr>
</table>

### Any other image

A `GenericContainer.Def` becomes a `ContainerSpec` with nearly the same fields. The function after it decides what
the suites get, so the port is read in one place and not in every test:

<table>
<tr><th width="50%">testcontainers-scala</th><th width="50%">testkit4s</th></tr>
<tr><td valign="top">

```scala testcontainers-scala
val ordersDb = GenericContainer.Def(
  "postgres:18-alpine",
  exposedPorts = Seq(5432),
  env = Map("POSTGRES_PASSWORD" -> "orders"),
  waitStrategy = Wait.forLogMessage(
    ".*ready to accept connections.*", 2
  ),
)

def address(db: GenericContainer): String =
  s"${db.host}:${db.mappedPort(5432)}"
```

</td><td valign="top">

```scala testkit4s
val ordersDb = ContainerService(
  "orders-db",
  ContainerSpec(
    "postgres:18-alpine",
    ports = List(5432),
    env = Map("POSTGRES_PASSWORD" -> "orders"),
    readiness = Readiness.LogLine(
      ".*ready to accept connections.*", times = 2
    ),
  ),
) { db => s"${db.host}:${db.port(5432)}" }
```

</td></tr>
</table>

Put it in an object that the suites share. [Your own container](containers.md) covers the options.

### A new container for a test

`testkit4s` has no trait like `TestContainerForEach`. A test that needs a server nobody has touched takes a lease on
an instance that no other suite asks for:

<table>
<tr><th width="50%">testcontainers-scala</th><th width="50%">testkit4s</th></tr>
<tr><td valign="top">

```scala testcontainers-scala
final class EmptySpec
    extends AnyFunSuite, TestContainerForEach:

  override val containerDef: MongoDBContainer.Def =
    MongoDBContainer.Def(mongoImage)

  test("there are no orders at first") {
    withContainers { mongo =>
      assert(Orders(mongo.replicaSetUrl).count == 0)
    }
  }
```

</td><td valign="top">

```scala testkit4s
val emptyMongo =
  MongoContainer.default.instance("one test")

final class EmptySpec extends AnyFunSuite:

  test("there are no orders at first") {
    val mongo =
      Services.acquire(emptyMongo, Lifetime.Suite)

    try assert(Orders(mongo.value.uri).count == 0)
    finally mongo.close()
  }
```

</td></tr>
</table>

Closing the lease stops the container, and the next test starts another. If most suites are written this way because
they only need empty data, a database per test on one shared server gives the same and starts nothing.

## Before you start

Stay with `testcontainers-scala` when:

* **Few suites use containers.** Sharing saves little when there are two of them. If a `lazy val` in an object
  already starts your container once per JVM, you have the main thing this page is about.
* **You need Docker Compose, or containers that talk to each other.** `ContainerSpec` has no networks, no Compose
  and no image built from a `Dockerfile`. A volume or a file copied into the container is one line of
  [Testcontainers' own settings](containers.md#what-containerspec-has-no-word-for).
* **You use `specs2` or the Selenium module.** `testkit4s` has modules for `scalatest`, `munit`, `weaver` and
  `zio-test`.
* **You build for Scala 2, or for Scala 3 before 3.9.** `testcontainers-scala` is published for 2.12, 2.13 and 3.
  `testkit4s` needs Scala 3.9 and Java 17.
* **Every test really needs a server of its own**, for example because it changes server settings or restarts it.

`testcontainers-scala` also has about forty modules, against five ready services here. That alone is no reason to
stay, because [its modules can be shared](#keeping-a-testcontainers-scala-module).

## Both in one build

```scala
libraryDependencies ++= Seq(
  "com.dimafeng" %% "testcontainers-scala-scalatest" % "0.44.1" % Test,
  "com.dimafeng" %% "testcontainers-scala-mongodb"   % "0.44.1" % Test,
  "now.sendline" %% "testkit4s-testcontainers"       % "1.0.0"  % Test,
  "now.sendline" %% "testkit4s-scalatest"            % "1.0.0"  % Test,
)

Test / fork := true
```

* **Move to `testcontainers-scala` 0.44 first.** It is the first line on Testcontainers for Java 2, which `testkit4s`
  uses too. With 0.43 or older the build would mix modules made for version 1 with a core of version 2. The project's
  own upgrade guide lists what changed.
* **Fork the tests.** A `testkit4s` container runs until its JVM exits. Without a fork that JVM is sbt, and the
  containers of a run stay until the next run or the end of the session.

One suite can use both while it moves:

```scala together
final class ReportsSpec extends AnyFunSuite, TestContainerForAll, ServiceSuite:

  override val containerDef: PostgreSQLContainer.Def = PostgreSQLContainer.Def(DockerImageName.parse("postgres:18-alpine"))

  private val mongo = service(MongoContainer.default)

  test("a report reads both") {
    withContainers { postgres =>
      assert(postgres.jdbcUrl.startsWith("jdbc:postgresql://"))
      assert(mongo().uri.startsWith("mongodb://"))
    }
  }
```

Write out the type of `containerDef`, as above. Many examples leave it out, and then the Scala 3.9 compiler takes the
type from the trait. The container in `withContainers` has none of its own methods, and the error is
`value jdbcUrl is not a member of`.

## One suite at a time

1. **Take the service that most suites start.** That is where sharing saves the most.
2. **Give each suite names of its own** while it is still on `testcontainers-scala`: a database, a schema, a table or
   a key prefix. This step is safe alone, and it is the one that prevents surprises later.
3. **Change the trait and the handle.** `TestContainerForAll` becomes `ServiceSuite`, `containerDef` becomes
   `service(...)`, and `withContainers { mongo => ... }` becomes `mongo()`.
4. **Move the setup.** Look at what `afterContainersStart` does. What the server needs once, such as creating a user,
   goes into the function of a `ContainerService`. What the suite needs, such as its tables, goes into `beforeAll`
   after `super.beforeAll()`, and has to work when it is not the first.
5. **Run the moved suites together, and in another order.** A suite that depends on an empty server passes alone and
   fails in company.
6. **Drop the module** when no suite uses its container any more.

Keep the image you had. `MongoContainer.default` starts `mongo:8.2`, and `withImage` changes it. Suites share a
container only if they name the same image, so set it in one place.

## Keeping a testcontainers-scala module

`Service` wraps anything that starts and stops. This turns any `ContainerDef` into a service that is started once and
shared by all suites:

```scala kept
object TestServices:

  val postgres: Service[PostgreSQLContainer] =
    shared("postgres", PostgreSQLContainer.Def(DockerImageName.parse("postgres:18-alpine")))

  private def shared(name: String, definition: ContainerDef): Service[definition.Container] =
    Service(name) {
      val container = definition.start()
      Running(container)(container.stop())
    }
```

The suite gets the container with the methods it had before:

```scala kept
final class InvoicesSpec extends AnyFunSuite, ServiceSuite:

  private val postgres = service(TestServices.postgres)

  test("invoices reach postgres") {
    assert(postgres().jdbcUrl.startsWith("jdbc:postgresql://"))
  }
```

* The name of a `Service` is its key. Two services with one name are one container, even if their definitions
  differ. Use a new name for each definition.
* The same wrapper takes a `DockerComposeContainer.Def`. For containers on a common network, start them all in one
  `Service` and stop them all in its `Running`.
* When such a container cannot start, the failure has the message of Testcontainers. The container's last lines are in
  the log, as before. A `ContainerSpec` puts them into the failure.

## The calls

| `testcontainers-scala` | `testkit4s` |
| --- | --- |
| `TestContainerForAll`, `TestContainersForAll`, `ForAllTestContainer` | `ServiceSuite` with `service(...)` |
| `TestContainerForEach`, `TestContainersForEach`, `ForEachTestContainer` | `Services.acquire(s, Lifetime.Suite)` in the test |
| `withContainers { c => ... }` | the handle: `mongo()` or `mongo.value` |
| `MultipleContainers(a, b)`, `a and b` | one `service(...)` for each |
| `afterContainersStart`, `afterStart` | the function of `ContainerService`, or `beforeAll` after `super.beforeAll()` |
| `beforeContainersStop`, `beforeStop` | `afterAll` before `super.afterAll()` |
| `GenericContainer.Def(image, exposedPorts, env, command)` | `ContainerSpec(image, ports, env, command)` |
| `Wait.forListeningPort()`, the default | `Readiness.Ports`, the default |
| `Wait.forLogMessage(regex, times)` | `Readiness.LogLine(regex, times)`, with the same pattern or without its `.*` |
| `Wait.forHttp(path).forPort(port).forStatusCode(status)` | `Readiness.Http(port, path, status)` |
| `Wait.forSuccessfulCommand(command)` | `Readiness.Command(command)` |
| `container.host`, `container.mappedPort(5432)` | `container.host`, `container.port(5432)` |
| `container.execInContainer(command*)` | `container.exec(command*)` |
| `container.containerId`, `container.logs` | `container.id`, `container.logs` |
| `MongoDBContainer.Def(image)`, `replicaSetUrl` | `MongoContainer.default.withImage(image)`, `uri` |
| `MongoDBContainer(image).configure(_.withReplicaSet())` | `MongoContainer.singleNodeReplicaSet` |
| `ClickHouseContainer.Def()` | `ClickHouseContainer.default` |
| `RedisContainer.Def()`, `redisUri` | `ValkeyContainer.default.withImage("redis:8.2.3-alpine")`, `uri` |
| labels, volumes, tmpfs, pull policy, `Wait.forHealthcheck()` | [the third argument of `ContainerService`](containers.md#what-containerspec-has-no-word-for) |

In `testkit4s` the last four container calls are on the `StartedContainer` that the function of a `ContainerService`
gets. A suite sees only what that function returns.

## What behaves differently

All of this compiles, and acts in another way than before.

* **The server is not empty.** The second suite finds what the first one wrote. A count of all documents is wrong, an
  insert with a fixed id fails, and `CREATE TABLE orders` in a suite's setup ends with
  `relation "orders" already exists`.
* **`Lifetime.Suite` does not mean a container of your own.** It means that the container may stop when nobody holds
  it. While another suite holds the same service, both use one. For your own, ask for an `instance`, as `emptyMongo`
  above.
* **A `beforeAll` has to call `super.beforeAll()`.** `ServiceSuite` starts its services there. In
  `testcontainers-scala` for `scalatest` the containers start outside `beforeAll`, so a missing call goes unnoticed.
* **A failed start is remembered.** `testcontainers-scala` tries the container again for every suite. `testkit4s`
  fails the later suites at once, with `it failed to start earlier in this run` and the first reason.
* **A container that exits is noticed sooner.** While Testcontainers waits for a log line, it waits to the end of the
  startup timeout, even if the container is gone. `testkit4s` stops waiting when the container exits.
* **The startup timeout is 2 minutes** for a `ContainerSpec`. The wait strategies of Testcontainers have 60 seconds.
* **When the second container cannot start, the first is let go.** In `TestContainersForAll` the first keeps running
  until Testcontainers cleans up after the JVM, unless `startContainers` handles the failure itself.
* **`MongoContainer.default` is a standalone server.** So is `MongoDBContainer` since 0.44, unless you call
  `withReplicaSet()`. In 0.43 it was a replica set by default. A suite with transactions or change streams needs
  `MongoContainer.singleNodeReplicaSet`.
* **The MongoDB address names no database.** `replicaSetUrl` ends with `/test`. Code that takes the database name from
  the connection string finds none in `uri`.
* **`ClickHouse` has another user.** The module creates the user `test` with the password `test`. The ready service
  has `default` without a password. Take both from the value: `clickHouse().user`, `clickHouse().password`.

In both libraries a container that cannot start aborts the suite, and reading a container while the suite is built
throws an exception that says so.

## munit

`ForAllContainerFixture` and `ServiceFixture` are used in the same way. Both have to be listed in `munitFixtures`:

<table>
<tr><th width="50%">testcontainers-scala</th><th width="50%">testkit4s</th></tr>
<tr><td valign="top">

```scala testcontainers-scala
final class OrdersSuite
    extends FunSuite, TestContainersFixtures:

  private val mongo = ForAllContainerFixture(
    MongoDBContainer(mongoImage)
  )

  override def munitFixtures = List(mongo)

  test("an order is kept") {
    val orders = Orders(mongo().replicaSetUrl)

    orders.add(7, "ann")
    assertEquals(orders.customer(7), "ann")
  }
```

</td><td valign="top">

```scala testkit4s
final class OrdersSuite extends FunSuite:

  private val mongo =
    ServiceFixture(MongoContainer.default)

  override def munitFixtures = List(mongo)

  test("an order is kept") {
    val orders = Orders(mongo().uri, "orders_suite")

    orders.add(7, "ann")
    assertEquals(orders.customer(7), "ann")
  }
```

</td></tr>
</table>

The `munit` traits `TestContainerForAll` and `TestContainersForAll` become a `ServiceFixture` per service.
`ForEachContainerFixture` and `ContainerFunFixture` become a lease inside the test, as in
[A new container for a test](#a-new-container-for-a-test). A `munit` suite and a `scalatest` suite in one JVM share
the container.
