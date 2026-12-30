# testkit4s guides

[← back to the README](../README.md)

Start with [Getting started](getting-started.md). The other guides can be read in any order.

## Start here

| Guide | Read it when you want to |
| --- | --- |
| [Getting started](getting-started.md) | add the modules and write the first suite |
| [Ready-made services](services.md) | know what `MongoDB`, `ClickHouse`, `Valkey`, `OpenSearch` and `SurrealDB` start and hand over |
| [Your own container](containers.md) | describe any image, and say when it is ready |
| [Coming from testcontainers-scala](coming-from-testcontainers-scala.md) | move suites one at a time, or share a `testcontainers-scala` container |

## Sharing and failing

| Guide | Read it when you want to |
| --- | --- |
| [Lifetimes and sharing](sharing.md) | know when a container starts and stops, and which suites share it |
| [Failures](failures.md) | read a failure and know how each framework reports it |
| [CI and running services](ci.md) | run the same suites where the databases already run, or where Docker is elsewhere |

## Frameworks and runtimes

| Guide | Read it when you want to |
| --- | --- |
| [Test frameworks](frameworks.md) | use `scalatest`, `munit`, `weaver` or `zio-test`, with one service or several |
| [Runtimes](runtimes.md) | use a service from `cats-effect`, `ZIO`, `Kyo`, `rapid` or `ox` code |

## Other documents

* [COMPATIBILITY.md](../COMPATIBILITY.md) lists the supported versions and what the artifacts promise.
* [CHANGELOG.md](../CHANGELOG.md) lists the changes per release.
