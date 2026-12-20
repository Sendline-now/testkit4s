# Compatibility

[← back to the README](README.md)

What the artifacts promise, and which versions of Scala, Java, Docker and the test frameworks are supported.

* [What the artifacts promise](#what-the-artifacts-promise)
* [Scala versions](#scala-versions)
* [Java versions](#java-versions)
* [Docker and Testcontainers](#docker-and-testcontainers)
* [Runtimes and test frameworks](#runtimes-and-test-frameworks)
* [Server images](#server-images)
* [Release history](#release-history)

## What the artifacts promise

* `versionScheme := "semver-spec"` describes the contract of published artifacts.
* Binary compatibility is checked by [MiMa](https://github.com/lightbend/mima) on every CI build, against `0.1.0`
  and every release since.
* While the library is on `0.x`, a minor release may break binary or source compatibility. Every break is listed here
  with a migration section. From `1.0.0` onward, breaks wait for a major release.
* `testkit4s-kyo` sits outside that promise while Kyo is on a release candidate (`1.0.0-RC7`).
* Everything in an `internal` package may change in any release.
* The text of a failure message is for people. It may be reworded in any release; match on `ServiceUnavailable`,
  its `service` and its cause instead.

## Scala versions

Built with Scala `3.9.0`. A project on Scala 3.9 or newer can use the library. One on Scala 3.3 LTS cannot, because
TASTy is not forward compatible.

## Java versions

Every artifact is compiled to Java 17 class files.

| module | runs on |
| --- | --- |
| `testkit4s-core`, `testkit4s-testcontainers`, `testkit4s-cats`, `testkit4s-zio` | Java 17 and newer |
| `testkit4s-scalatest`, `testkit4s-munit`, `testkit4s-weaver`, `testkit4s-zio-test` | Java 17 and newer |
| `testkit4s-rapid` | Java 21 and newer, as `rapid` requires |
| `testkit4s-kyo` | Java 25 and newer, as Kyo requires |

CI runs the unit tests on Java 17, those of `testkit4s-rapid` on Java 21, and everything, with the integration tests,
on Java 25.

## Docker and Testcontainers

`testkit4s-testcontainers` is built on Testcontainers `2.0.5` and needs whatever Docker that version supports. The
integration tests run against Docker Engine on Linux: `29.10.2` locally and the engine of GitHub's `ubuntu-latest`
runners in CI.

## Runtimes and test frameworks

| module | built against |
| --- | --- |
| `testkit4s-cats` | `cats-effect` 3.7.1 |
| `testkit4s-zio` | `zio` 2.1.28 |
| `testkit4s-kyo` | `kyo` 1.0.0-RC7 |
| `testkit4s-rapid` | `rapid` 2.10.0 |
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
| `ClickHouseContainer` | `clickhouse/clickhouse-server:26.8.67.13` |
| `ValkeyContainer` | `valkey/valkey:8.1.10-alpine` |

## Release history

* `0.2.1` is binary compatible with `0.2.0` and `0.1.0`. It moves the `orExternal` hint right under the reason of a
  failure. See the [changelog](CHANGELOG.md#021).
* `0.2.0` is binary compatible with `0.1.0`. It adds lazy services and `ClickHouse.fromUri`, and it remembers a
  start that failed instead of trying it again for the next suite. See the [changelog](CHANGELOG.md#020).
* `0.1.0` is the first release. See the [changelog](CHANGELOG.md#010).
