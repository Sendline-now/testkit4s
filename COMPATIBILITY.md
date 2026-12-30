# Compatibility

[← back to the README](README.md)

What the artifacts promise, and which versions of Scala, Java, Docker and the test frameworks are supported.

* [What the artifacts promise](#what-the-artifacts-promise)
* [Upgrading from 0.2.x to 1.0.0](#upgrading-from-02x-to-100)
* [Scala versions](#scala-versions)
* [Java versions](#java-versions)
* [Docker and Testcontainers](#docker-and-testcontainers)
* [Runtimes and test frameworks](#runtimes-and-test-frameworks)
* [Server images](#server-images)
* [Release history](#release-history)

## What the artifacts promise

* `versionScheme := "semver-spec"` describes the contract of published artifacts.
* Binary compatibility is checked by [MiMa](https://github.com/lightbend/mima) on every CI build, against `1.0.0`
  and every release since.
* A break of binary or source compatibility waits for a major release, and is listed here with a migration section.
* `testkit4s-kyo` sits outside that promise while Kyo is on a release candidate (`1.0.0-RC7`).
* The third parameter of `ContainerService` is a function on Testcontainers' own `GenericContainer`. What can be
  called there is Testcontainers' API and follows its versions.
* Everything in an `internal` package may change in any release.
* The text of a failure message is for people. It may be reworded in any release; match on `ServiceUnavailable`,
  its `service` and its cause instead.

## Upgrading from 0.2.x to 1.0.0

`1.0.0` is not binary compatible with `0.2.x`: recompile the suites. `Running` has a new member, and
`MongoContainer`, `ClickHouseContainer`, `Valkey` and `ContainerService` take more parameters. The new parameters
have defaults, so code that builds these values compiles as it is.

### Stops compiling

**A pattern over `Valkey`.** It has a third field, the address.

```scala
// 0.2.x
valkey match
  case Valkey(host, port) => connect(host, port)

// 1.0.0
valkey match
  case Valkey(host, port, _) => connect(host, port)
```

`Valkey(host, port)` still builds one, with `redis://host:port` as its `uri`.

### Compiles, and behaves differently

**`Valkey.fromUri` keeps the address.** `uri` used to be `redis://host:port` whatever was read. It is now what was
read, so a client gets the scheme, the password and the database of the address.

```scala
Valkey.fromUri("rediss://:secret@cache:6380/2").uri
// 0.2.x: redis://cache:6380
// 1.0.0: rediss://:secret@cache:6380/2
```

**`Readiness.LogLine` looks inside a line.** A pattern that had to match the whole line still does. A pattern
without `.*` around it never matched, and the container failed after its startup timeout. It matches now.

```scala
Readiness.LogLine(".*Ready to accept connections.*") // ready in both
Readiness.LogLine("Ready to accept connections")     // 0.2.x: never ready, 1.0.0: ready
```

**An interrupted start throws `InterruptedException`.** It used to arrive as a `ServiceUnavailable`, and the service
then failed for every later suite. Code that catches `ServiceUnavailable` around `Services.acquire` no longer sees
an interrupt there.

**A JVM that is kept between runs keeps one set of services.** Without `Test / fork` the containers of every run
stayed until sbt exited. Now the first request of a run stops what the run before it left, so a container cannot be
looked at after a later run has started.

**A service that died is started again.** The registry asks `Running.alive` each time a suite asks for the service.
For a container that is one call to Docker for each suite. A `Running` of your own is alive unless it overrides
`alive`.

**Every service stops when the JVM exits.** That includes a service on `Lifetime.Suite` that is still held. A request
that arrives during the exit fails with a `ServiceUnavailable`. It used to start a service.

**A value from the environment is trimmed** before the function of `orExternal` gets it.

### Messages that changed

| when | `0.2.x` | `1.0.0` |
| --- | --- | --- |
| no line matched in time | `Timed out waiting for log output matching '<pattern>'` | `no line of its log matched '<pattern>' within <time>` |
| Docker answers, Testcontainers cannot use it | `Docker is not reachable; ...` | `Testcontainers could not use Docker: <reason>` |
| a service is read after its suite ended | `is read before the suite started it; ...` | `is read after the suite ended and let go of it` |

## Scala versions

Built with Scala `3.9.0`. A project on Scala 3.9 or newer can use the library. One on Scala 3.3 LTS cannot, because
TASTy is not forward compatible.

## Java versions

Every artifact is compiled to Java 17 class files.

| module | runs on |
| --- | --- |
| `testkit4s-core`, `testkit4s-testcontainers`, `testkit4s-cats`, `testkit4s-zio` | Java 17 and newer |
| `testkit4s-scalatest`, `testkit4s-munit`, `testkit4s-weaver`, `testkit4s-zio-test` | Java 17 and newer |
| `testkit4s-rapid`, `testkit4s-ox` | Java 21 and newer, as `rapid` and `ox` require |
| `testkit4s-kyo` | Java 25 and newer, as Kyo requires |

CI runs the unit tests on Java 17, those of `testkit4s-rapid` and `testkit4s-ox` on Java 21, and everything, with the
integration tests, on Java 25.

## Docker and Testcontainers

`testkit4s-testcontainers` is built on Testcontainers `2.0.5` and needs whatever Docker that version supports. The
integration tests run against Docker Engine on Linux: `29.10.2` locally and the engine of GitHub's `ubuntu-latest`
runners in CI.

## Runtimes and test frameworks

| module | built against |
| --- | --- |
| `testkit4s-cats` | `cats-effect` 3.7.2 |
| `testkit4s-zio` | `zio` 2.1.28 |
| `testkit4s-kyo` | `kyo` 1.0.0-RC7 |
| `testkit4s-rapid` | `rapid` 2.10.0 |
| `testkit4s-ox` | `ox` 1.1.3 |
| `testkit4s-scalatest` | `scalatest` 3.2.20 |
| `testkit4s-munit` | `munit` 1.3.7 |
| `testkit4s-weaver` | `weaver` 0.13.2 |
| `testkit4s-zio-test` | `zio-test` 2.1.28 |

## Server images

The ready-made services default to the images below, and the integration tests run against exactly these. Another
tag of the same image usually works; pass it with `withImage`.

| service | default image |
| --- | --- |
| `MongoContainer` | `mongo:8.2` |
| `ClickHouseContainer` | `clickhouse/clickhouse-server:26.8.79.8` |
| `ValkeyContainer` | `valkey/valkey:8.1.13-alpine` |
| `OpenSearchContainer` | `opensearchproject/opensearch:3.10.1` |
| `SurrealContainer` | `surrealdb/surrealdb:v4.0.2` |

`ValkeyContainer` is also tested with `redis:8.2.3-alpine`.

## Release history

* `1.0.0` is not binary compatible with `0.2.x`. It adds `testkit4s-ox`, `OpenSearchContainer` and
  `SurrealContainer`, starts a service again when it died, and lets a start be interrupted. See
  [Upgrading from 0.2.x to 1.0.0](#upgrading-from-02x-to-100) and the [changelog](CHANGELOG.md#100).
* `0.2.1` is binary compatible with `0.2.0` and `0.1.0`. It moves the `orExternal` hint right under the reason of a
  failure. See the [changelog](CHANGELOG.md#021).
* `0.2.0` is binary compatible with `0.1.0`. It adds lazy services and `ClickHouse.fromUri`, and it remembers a
  start that failed instead of trying it again for the next suite. See the [changelog](CHANGELOG.md#020).
* `0.1.0` is the first release. See the [changelog](CHANGELOG.md#010).
